-- §18.10 (31/12/2026): historico dos jogos online. Sem cartas nem jogadas. O detalhe sai depois de 12 meses; os totais ficam.
CREATE TABLE jogo_online (
    id            TEXT   PRIMARY KEY,
    mesa_id       TEXT   NOT NULL,
    inicio_ms     BIGINT NOT NULL,
    fim_ms        BIGINT NOT NULL,
    modo          TEXT   NOT NULL,
    alvo          INT    NOT NULL,
    regras        TEXT   NOT NULL,
    motivo        TEXT   NOT NULL,
    lado_vencedor INT,
    placar_0      INT    NOT NULL,
    placar_1      INT    NOT NULL,
    partidas      INT    NOT NULL
);
CREATE INDEX jogo_online_fim ON jogo_online (fim_ms);

-- conta_id e nome nulos com robo nulo = convidado. O robo que assumiu o lugar de alguem nao aparece.
CREATE TABLE jogo_online_assento (
    jogo_id    TEXT    NOT NULL REFERENCES jogo_online (id) ON DELETE CASCADE,
    assento    INT     NOT NULL,
    lado       INT     NOT NULL,
    conta_id   TEXT,
    nome       TEXT,
    robo       TEXT,
    robo_nivel TEXT,
    resultado  TEXT,
    abandonou  BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (jogo_id, assento)
);
CREATE INDEX jogo_online_assento_conta ON jogo_online_assento (conta_id) WHERE conta_id IS NOT NULL;

CREATE TABLE jogo_online_total (
    conta_id  TEXT PRIMARY KEY,
    vitorias  INT NOT NULL DEFAULT 0,
    derrotas  INT NOT NULL DEFAULT 0,
    abandonos INT NOT NULL DEFAULT 0
);
