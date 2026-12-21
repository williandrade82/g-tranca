-- Teste fechado na Google Play (pedido de 21/12/2026): inscricoes de testadores pela pagina publica
-- www.funnyandplay.com.br/testadores. So nome completo e e-mail (o minimo para incluir a pessoa na lista de
-- testadores do Play Console). A situacao comeca em PENDENTE e so o console de gerenciamento a muda.
-- Nao tem relacao com as contas do jogo (conta_email etc.): quem se inscreve pode nem ter conta online.
CREATE TABLE previewtesters (
    id            BIGSERIAL PRIMARY KEY,
    nome_completo TEXT   NOT NULL,
    email         TEXT   NOT NULL UNIQUE,
    situacao      TEXT   NOT NULL DEFAULT 'PENDENTE'
        CHECK (situacao IN ('PENDENTE', 'CADASTRADO', 'VERIFICAR', 'EXCLUIDO')),
    inscrito_em   BIGINT NOT NULL,
    atualizado_em BIGINT NOT NULL
);
