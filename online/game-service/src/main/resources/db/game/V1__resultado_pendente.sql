-- §18.10: resumos de jogos terminados que o lobby ainda nao confirmou. A linha e apagada na confirmacao.
CREATE TABLE resultado_pendente (
    jogo_id   TEXT   PRIMARY KEY,
    dados     TEXT   NOT NULL,
    criado_ms BIGINT NOT NULL
);
