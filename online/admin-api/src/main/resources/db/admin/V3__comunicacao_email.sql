-- Sec18.7 "Comunicacao por e-mail" (pedido de 29/12/2026): configuracao do SMTP, modelos, envios agendados,
-- destinatarios, descadastro e consumo do limite.

-- Uma linha so. A senha vai cifrada (AES-GCM, chave fora do banco: ver SecretBox).
CREATE TABLE email_config (
    id              INT PRIMARY KEY CHECK (id = 1),
    servidor        TEXT NOT NULL,
    porta           INT NOT NULL,
    seguranca       TEXT NOT NULL CHECK (seguranca IN ('STARTTLS', 'SSL_TLS', 'NENHUMA')),
    usuario         TEXT NOT NULL,
    senha_cifrada   TEXT,
    remetente_nome  TEXT NOT NULL,
    remetente_email TEXT NOT NULL,
    responder_para  TEXT NOT NULL,
    limite_24h      INT NOT NULL CHECK (limite_24h >= 1),
    intervalo_s     INT NOT NULL CHECK (intervalo_s >= 0),
    url_publica     TEXT NOT NULL,
    ativo           BOOLEAN NOT NULL,
    atualizado_ms   BIGINT NOT NULL,
    pausado_ate_ms  BIGINT NOT NULL DEFAULT 0,
    ultimo_erro     TEXT,
    ultimo_erro_ms  BIGINT
);

CREATE TABLE email_modelo (
    id            BIGSERIAL PRIMARY KEY,
    nome          TEXT NOT NULL UNIQUE,
    assunto       TEXT NOT NULL,
    corpo         TEXT NOT NULL,
    criado_ms     BIGINT NOT NULL,
    atualizado_ms BIGINT NOT NULL
);

-- assunto/corpo so sao copiados do modelo quando o envio comeca (dali em diante o texto nao muda).
CREATE TABLE email_envio (
    id            BIGSERIAL PRIMARY KEY,
    operacao_id   TEXT NOT NULL UNIQUE,
    modelo_id     BIGINT REFERENCES email_modelo (id) ON DELETE SET NULL,
    modelo_nome   TEXT NOT NULL,
    grupo         TEXT NOT NULL,
    agendado_ms   BIGINT NOT NULL,
    situacao      TEXT NOT NULL CHECK (situacao IN ('AGENDADO', 'ENVIANDO', 'CONCLUIDO', 'CANCELADO')),
    assunto       TEXT,
    corpo         TEXT,
    criado_por    TEXT NOT NULL,
    criado_ms     BIGINT NOT NULL,
    iniciado_ms   BIGINT,
    concluido_ms  BIGINT
);

CREATE INDEX email_envio_situacao ON email_envio (situacao, agendado_ms);

-- email/nome sao trocados por "apagado-<id>" 30 dias depois do fim do envio (politica de privacidade).
CREATE TABLE email_destinatario (
    id            BIGSERIAL PRIMARY KEY,
    envio_id      BIGINT NOT NULL REFERENCES email_envio (id) ON DELETE CASCADE,
    email         TEXT NOT NULL,
    nome          TEXT NOT NULL,
    situacao      TEXT NOT NULL CHECK (situacao IN ('PENDENTE', 'ENVIANDO', 'ENVIADO', 'FALHOU', 'DESCADASTRADO')),
    tentativas    INT NOT NULL DEFAULT 0,
    proxima_ms    BIGINT NOT NULL DEFAULT 0,   -- recusa passageira: nao tentar antes disto
    erro          TEXT,
    atualizado_ms BIGINT NOT NULL,
    UNIQUE (envio_id, email)
);

CREATE INDEX email_destinatario_situacao ON email_destinatario (envio_id, situacao);

-- Um link de descadastro por endereco (nao por envio). saiu_ms preenchido = nunca mais recebe envio.
-- Guarda so o SHA-256 do e-mail: a escolha de sair continua valendo sem manter o endereco de quem excluiu a conta.
CREATE TABLE email_contato (
    email_hash TEXT PRIMARY KEY,
    token      TEXT NOT NULL UNIQUE,
    criado_ms  BIGINT NOT NULL,
    saiu_ms    BIGINT
);

-- Uma linha por e-mail entregue ao servidor SMTP (inclusive testes e recusados): base do limite de 24 horas.
CREATE TABLE email_consumo (
    id        BIGSERIAL PRIMARY KEY,
    quando_ms BIGINT NOT NULL
);

CREATE INDEX email_consumo_quando ON email_consumo (quando_ms);
