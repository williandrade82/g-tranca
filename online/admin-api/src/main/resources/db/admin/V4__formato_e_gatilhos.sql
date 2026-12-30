-- Sec18.7 (29/12/2026): formato do modelo (Markdown ou HTML) e envios ligados a um gatilho.

-- Os modelos que ja existem sao texto simples ou Markdown: os dois saem certos como MARKDOWN.
ALTER TABLE email_modelo ADD COLUMN formato TEXT NOT NULL DEFAULT 'MARKDOWN' CHECK (formato IN ('MARKDOWN', 'HTML'));
ALTER TABLE email_envio ADD COLUMN formato TEXT NOT NULL DEFAULT 'MARKDOWN' CHECK (formato IN ('MARKDOWN', 'HTML'));

-- Envio com gatilho: sem grupo (vai so para quem causou o evento) e ATIVO ate ser cancelado.
-- hora nula = no gatilho; 'HH:mm' (horario de Brasilia) = no dia seguinte ao evento, nessa hora.
ALTER TABLE email_envio ADD COLUMN gatilho TEXT;
ALTER TABLE email_envio ADD COLUMN hora TEXT;
ALTER TABLE email_envio ALTER COLUMN grupo DROP NOT NULL;
ALTER TABLE email_envio ADD CONSTRAINT email_envio_destino CHECK ((gatilho IS NULL) <> (grupo IS NULL));
ALTER TABLE email_envio DROP CONSTRAINT email_envio_situacao_check;
ALTER TABLE email_envio ADD CONSTRAINT email_envio_situacao_check CHECK (
    CASE WHEN gatilho IS NULL THEN situacao IN ('AGENDADO', 'ENVIANDO', 'CONCLUIDO', 'CANCELADO') ELSE situacao IN ('ATIVO', 'CANCELADO') END
);

-- Cada gatilho aceita um modelo so.
CREATE UNIQUE INDEX email_envio_gatilho_ativo ON email_envio (gatilho) WHERE situacao = 'ATIVO';

-- No envio em grupo, um e-mail por endereco; no gatilho, um por evento (o mesmo evento lido duas vezes nao repete).
ALTER TABLE email_destinatario ADD COLUMN evento_id BIGINT;
ALTER TABLE email_destinatario DROP CONSTRAINT email_destinatario_envio_id_email_key;
CREATE UNIQUE INDEX email_destinatario_endereco ON email_destinatario (envio_id, email) WHERE evento_id IS NULL;
CREATE UNIQUE INDEX email_destinatario_evento ON email_destinatario (envio_id, evento_id) WHERE evento_id IS NOT NULL;
