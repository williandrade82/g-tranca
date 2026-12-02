-- S18.9 (fase 4, 18/11/2026): amigos e presenca. So conta por e-mail (E_) tem codigo e amigos (decisao de
-- produto, nao do banco: a tabela aceita qualquer id de conta).

-- Codigo de 6 caracteres (mesmo alfabeto do id da mesa, S18.2), gerado na 1a leitura (lazy), nao na criacao da
-- conta: assim toda conta E_ ja existente antes desta funcionalidade tambem ganha um codigo, sem migracao.
CREATE TABLE codigo_amigo (
    conta_id TEXT PRIMARY KEY,
    codigo   TEXT NOT NULL UNIQUE
);

-- Pedido pendente: de uma conta para outra. Recusar APAGA a linha (sem aviso a quem enviou, permite pedir de
-- novo depois); aceitar tambem apaga a linha e grava em amizade.
CREATE TABLE pedido_amizade (
    id         TEXT PRIMARY KEY,
    de_conta   TEXT NOT NULL,
    para_conta TEXT NOT NULL,
    criado_em  BIGINT NOT NULL,
    UNIQUE (de_conta, para_conta)
);

-- Amizade aceita: par canonico (conta_a < conta_b, ordem lexicografica) para nao duplicar a mesma dupla em duas
-- linhas. Remover amigo e unilateral e sem aviso (S18.9): apaga a linha toda; qualquer um pode pedir de novo.
CREATE TABLE amizade (
    conta_a   TEXT NOT NULL,
    conta_b   TEXT NOT NULL,
    criada_em BIGINT NOT NULL,
    PRIMARY KEY (conta_a, conta_b)
);
