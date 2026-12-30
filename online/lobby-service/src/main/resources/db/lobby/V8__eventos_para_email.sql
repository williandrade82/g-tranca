-- Sec18.7 "Gatilhos de envio" (29/12/2026): fila do que aconteceu com contas e testadores, para o admin-api decidir se
-- manda um e-mail. O admin-api le, grava do lado dele e confirma; a confirmacao APAGA a linha (o endereco nao fica aqui).
CREATE TABLE evento_email (
    id        BIGSERIAL PRIMARY KEY,
    tipo      TEXT   NOT NULL,
    email     TEXT   NOT NULL,
    nome      TEXT   NOT NULL,
    quando_ms BIGINT NOT NULL
);
