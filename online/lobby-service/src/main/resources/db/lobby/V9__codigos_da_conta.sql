-- §18.1 (31/12/2026): confirmar o e-mail e recuperar a senha com um codigo. Conta antiga comeca sem confirmar.
ALTER TABLE conta_email ADD COLUMN email_confirmado_ms BIGINT;

-- Um codigo por conta e finalidade: pedir outro substitui o anterior. So o hash com chave (a chave fica fora do banco).
CREATE TABLE codigo_conta (
    conta_id    TEXT   NOT NULL,
    finalidade  TEXT   NOT NULL,
    codigo_hash TEXT   NOT NULL,
    expira_ms   BIGINT NOT NULL,
    tentativas  INT    NOT NULL DEFAULT 0,
    PRIMARY KEY (conta_id, finalidade)
);
