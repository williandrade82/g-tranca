-- §18.14: denuncias de jogadores. Nome e foto sao a copia do momento. de_id nulo = quem denunciou excluiu a conta.
CREATE TABLE lobby.denuncia (
    id              BIGINT  GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    criada_ms       BIGINT  NOT NULL,
    de_id           TEXT,
    de_nome         TEXT    NOT NULL,
    jogador_id      TEXT    NOT NULL,
    jogador_nome    TEXT    NOT NULL,
    foto            TEXT,
    motivo          TEXT    NOT NULL,
    texto           TEXT    NOT NULL,
    decidida_ms     BIGINT,
    nome_apagado    BOOLEAN NOT NULL DEFAULT FALSE,
    foto_apagada    BOOLEAN NOT NULL DEFAULT FALSE,
    conta_bloqueada BOOLEAN NOT NULL DEFAULT FALSE
);
-- Uma esperando por par.
CREATE UNIQUE INDEX denuncia_esperando ON lobby.denuncia (de_id, jogador_id) WHERE decidida_ms IS NULL;
CREATE INDEX denuncia_jogador ON lobby.denuncia (jogador_id);

-- O nome e a foto que a equipe apagou: o mesmo jogador nao os poe de volta. So o resumo (SHA-256).
CREATE TABLE lobby.conteudo_apagado (
    jogador_id TEXT   NOT NULL,
    tipo       TEXT   NOT NULL CHECK (tipo IN ('NOME', 'FOTO')),
    resumo     TEXT   NOT NULL,
    apagado_ms BIGINT NOT NULL,
    PRIMARY KEY (jogador_id, tipo, resumo)
);

CREATE TABLE lobby.termos_aceite (
    jogador_id TEXT   NOT NULL,
    versao     INT    NOT NULL,
    aceito_ms  BIGINT NOT NULL,
    PRIMARY KEY (jogador_id, versao)
);
