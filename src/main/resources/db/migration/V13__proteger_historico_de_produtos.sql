
-- Todos os produtos legados ficam protegidos: itens removidos nao permitem reconstruir seu uso.
ALTER TABLE comandavision.produtos ADD COLUMN historico_protegido BOOLEAN NOT NULL DEFAULT TRUE;
-- Somente novos registros comecam elegiveis para exclusao.
ALTER TABLE comandavision.produtos ALTER COLUMN historico_protegido SET DEFAULT FALSE;

CREATE FUNCTION comandavision.marcar_produto_utilizado() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, comandavision AS $$
BEGIN
    -- UPDATE toma trava de linha, serializando uso versus DELETE condicional.
    UPDATE comandavision.produtos SET historico_protegido = TRUE WHERE id = NEW.produto_id;
    RETURN NEW;
END;
$$;
CREATE TRIGGER marcar_produto_utilizado
BEFORE INSERT OR UPDATE OF produto_id ON comandavision.itens_comanda
FOR EACH ROW EXECUTE FUNCTION comandavision.marcar_produto_utilizado();

CREATE FUNCTION comandavision.proteger_historico_produto() RETURNS trigger
LANGUAGE plpgsql SET search_path = pg_catalog, comandavision AS $$
BEGIN
    IF OLD.historico_protegido THEN
        IF TG_OP = 'DELETE' THEN
            RAISE EXCEPTION 'Produto possui historico protegido' USING ERRCODE = '23503';
        ELSIF NOT NEW.historico_protegido THEN
            RAISE EXCEPTION 'Historico do produto nao pode ser removido' USING ERRCODE = '23514';
        END IF;
    END IF;
    IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER proteger_historico_produto
BEFORE UPDATE OR DELETE ON comandavision.produtos
FOR EACH ROW EXECUTE FUNCTION comandavision.proteger_historico_produto();
