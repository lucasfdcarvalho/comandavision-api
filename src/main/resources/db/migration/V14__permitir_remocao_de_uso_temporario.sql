-- Never clear a V13 marker: removed historical items cannot be reconstructed.
ALTER TABLE comandavision.produtos ADD COLUMN vinculos_atuais BIGINT NOT NULL DEFAULT 0 CHECK (vinculos_atuais >= 0);
UPDATE comandavision.produtos p SET vinculos_atuais=(SELECT count(*) FROM comandavision.itens_comanda i WHERE i.produto_id=p.id);
-- Older orders are conservatively historical, including reopened/ambiguous orders.
ALTER TABLE comandavision.comandas ADD COLUMN catalogo_historico BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE comandavision.comandas ALTER COLUMN catalogo_historico SET DEFAULT FALSE;

DROP TRIGGER marcar_produto_utilizado ON comandavision.itens_comanda;
CREATE OR REPLACE FUNCTION comandavision.marcar_produto_utilizado() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,comandavision AS $$
DECLARE protegido BOOLEAN; cid BIGINT;
BEGIN
    -- Same lock order as the service: order first, then products. A deadlock aborts,
    -- never grants deletion. Product counter writes serialize with conditional DELETE.
    FOR cid IN SELECT DISTINCT x FROM unnest(ARRAY[
        CASE WHEN TG_OP <> 'INSERT' THEN OLD.comanda_id END,
        CASE WHEN TG_OP <> 'DELETE' THEN NEW.comanda_id END]) x WHERE x IS NOT NULL ORDER BY x
    LOOP
        PERFORM 1 FROM comandavision.comandas WHERE id=cid FOR UPDATE;
    END LOOP;
    IF TG_OP <> 'INSERT' THEN
        SELECT catalogo_historico OR status <> 'ABERTA' INTO protegido FROM comandavision.comandas WHERE id=OLD.comanda_id;
        UPDATE comandavision.produtos SET vinculos_atuais=vinculos_atuais-1,
            historico_protegido=historico_protegido OR coalesce(protegido,TRUE) WHERE id=OLD.produto_id;
    END IF;
    IF TG_OP <> 'DELETE' THEN
        SELECT catalogo_historico OR status <> 'ABERTA' INTO protegido FROM comandavision.comandas WHERE id=NEW.comanda_id;
        UPDATE comandavision.produtos SET vinculos_atuais=vinculos_atuais+1,
            historico_protegido=historico_protegido OR coalesce(protegido,TRUE) WHERE id=NEW.produto_id;
    END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END; $$;
CREATE TRIGGER marcar_produto_utilizado BEFORE INSERT OR UPDATE OR DELETE ON comandavision.itens_comanda
FOR EACH ROW EXECUTE FUNCTION comandavision.marcar_produto_utilizado();

CREATE FUNCTION comandavision.proteger_catalogo_comanda() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,comandavision AS $$
BEGIN
    IF TG_OP='UPDATE' THEN NEW.catalogo_historico := NEW.catalogo_historico OR OLD.catalogo_historico OR OLD.status <> 'ABERTA'; END IF;
    NEW.catalogo_historico := NEW.catalogo_historico OR NEW.status <> 'ABERTA';
    IF NEW.catalogo_historico THEN
        UPDATE comandavision.produtos SET historico_protegido=TRUE WHERE id IN
            (SELECT produto_id FROM comandavision.itens_comanda WHERE comanda_id=NEW.id);
    END IF;
    RETURN NEW;
END; $$;
CREATE TRIGGER proteger_catalogo_comanda BEFORE INSERT OR UPDATE ON comandavision.comandas
FOR EACH ROW EXECUTE FUNCTION comandavision.proteger_catalogo_comanda();

CREATE FUNCTION comandavision.proteger_catalogo_pagamento() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,comandavision AS $$
BEGIN
    -- Any payment, even pending/cancelled/refunded, is durable financial history.
    IF TG_OP <> 'INSERT' THEN UPDATE comandavision.comandas SET catalogo_historico=TRUE WHERE id=OLD.comanda_id; END IF;
    IF TG_OP <> 'DELETE' THEN UPDATE comandavision.comandas SET catalogo_historico=TRUE WHERE id=NEW.comanda_id; END IF;
    IF TG_OP='DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END; $$;
CREATE TRIGGER proteger_catalogo_pagamento BEFORE INSERT OR UPDATE OR DELETE ON comandavision.pagamentos
FOR EACH ROW EXECUTE FUNCTION comandavision.proteger_catalogo_pagamento();

CREATE OR REPLACE FUNCTION comandavision.proteger_historico_produto() RETURNS trigger
LANGUAGE plpgsql SET search_path=pg_catalog,comandavision AS $$
BEGIN
    IF TG_OP='DELETE' THEN
        IF OLD.historico_protegido OR OLD.vinculos_atuais <> 0 THEN
            RAISE EXCEPTION 'Produto possui vinculo ou historico protegido' USING ERRCODE='23503';
        END IF;
        RETURN OLD;
    END IF;
    IF OLD.historico_protegido AND NOT NEW.historico_protegido THEN
        RAISE EXCEPTION 'Historico do produto nao pode ser removido' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END; $$;
