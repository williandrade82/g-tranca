-- §18.12 (01/01/2027): missoes. O progresso sai do historico; aqui so o que ja foi recebido. Quem garante que nunca se paga
-- duas vezes e o livro-razao da economia.
ALTER TABLE jogo_online_assento ADD COLUMN canastras_limpas INT NOT NULL DEFAULT 0;

CREATE TABLE missao_recebida (
    conta_id    TEXT   NOT NULL,
    missao      TEXT   NOT NULL,
    periodo     TEXT   NOT NULL,
    recebida_ms BIGINT NOT NULL,
    PRIMARY KEY (conta_id, missao, periodo)
);
