-- Auditoria do cancelamento de comandas. As colunas são opcionais para preservar
-- comandas canceladas antes desta migração, que não têm autor nem motivo registrados.
ALTER TABLE comandavision.comandas
    ADD COLUMN cancelada_por UUID,
    ADD COLUMN cancelada_por_nome VARCHAR(200),
    ADD COLUMN motivo_cancelamento VARCHAR(500),
    ADD COLUMN cancelada_em TIMESTAMP WITH TIME ZONE;

-- Ou o cancelamento não tem auditoria (histórico antigo ou comanda não cancelada),
-- ou tem autor, motivo de 3 a 500 caracteres e data, e só em comanda CANCELADA.
ALTER TABLE comandavision.comandas
    ADD CONSTRAINT ck_comandas_auditoria_cancelamento
    CHECK (
        (cancelada_por IS NULL
            AND cancelada_por_nome IS NULL
            AND motivo_cancelamento IS NULL
            AND cancelada_em IS NULL)
        OR
        (status = 'CANCELADA'
            AND cancelada_por IS NOT NULL
            AND motivo_cancelamento IS NOT NULL
            AND char_length(btrim(motivo_cancelamento)) BETWEEN 3 AND 500
            AND cancelada_em IS NOT NULL)
    );

-- Uma comanda cancelada não volta a outro status, e a auditoria gravada não muda
-- depois. Vale também para atualizações feitas fora da API.
CREATE OR REPLACE FUNCTION comandavision.proteger_cancelamento_comanda()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    -- Legado ja cancelado permanece valido; toda nova transicao exige auditoria.
    -- Impede que uma instancia antiga da API cancele sem motivo durante rollout.
    IF OLD.status IS DISTINCT FROM 'CANCELADA' AND NEW.status = 'CANCELADA'
            AND (NEW.cancelada_por IS NULL OR NEW.motivo_cancelamento IS NULL
                 OR NEW.cancelada_em IS NULL) THEN
        RAISE EXCEPTION 'Novo cancelamento da comanda % exige autor, motivo e data', OLD.id
            USING ERRCODE = 'check_violation';
    END IF;

    IF OLD.status = 'CANCELADA' AND NEW.status IS DISTINCT FROM OLD.status THEN
        RAISE EXCEPTION 'A comanda % está cancelada e não pode mudar de status', OLD.id
            USING ERRCODE = 'check_violation';
    END IF;

    IF OLD.cancelada_em IS NOT NULL AND (
            NEW.cancelada_por IS DISTINCT FROM OLD.cancelada_por
            OR NEW.cancelada_por_nome IS DISTINCT FROM OLD.cancelada_por_nome
            OR NEW.motivo_cancelamento IS DISTINCT FROM OLD.motivo_cancelamento
            OR NEW.cancelada_em IS DISTINCT FROM OLD.cancelada_em) THEN
        RAISE EXCEPTION 'A auditoria do cancelamento da comanda % não pode ser alterada', OLD.id
            USING ERRCODE = 'check_violation';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER tg_comandas_proteger_cancelamento
    BEFORE UPDATE ON comandavision.comandas
    FOR EACH ROW
    EXECUTE FUNCTION comandavision.proteger_cancelamento_comanda();
