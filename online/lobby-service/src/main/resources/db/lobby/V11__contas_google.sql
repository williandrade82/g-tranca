-- §18.1 (31/12/2026): entrar com o Google. Um jeito de entrar, separado da conta: a conta pode ser a criada pelo proprio
-- Google (id G_) ou uma de e-mail e senha (id E_) a que ele foi ligado. O identificador do Google nunca e gravado puro.
CREATE TABLE conta_google (
    chave       TEXT PRIMARY KEY,   -- derivada do identificador do Google (igual ao id G_ dessa pessoa)
    conta_id    TEXT NOT NULL,      -- a conta em que ele entra
    email       TEXT,               -- so quando o Google declara o e-mail verificado
    nome        TEXT NOT NULL,      -- nome da conta criada pelo Google (o do convidado do aparelho)
    criada_ms   BIGINT NOT NULL
);
CREATE INDEX conta_google_conta ON conta_google (conta_id);
