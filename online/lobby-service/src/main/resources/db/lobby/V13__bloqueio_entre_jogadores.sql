-- §18.9 (01/01/2027): bloqueio entre jogadores. Nada a ver com bloqueio_conta, que e do operador (§18.7).
CREATE TABLE jogador_bloqueado (
    de_conta  TEXT NOT NULL,
    conta     TEXT NOT NULL,
    criado_em BIGINT NOT NULL,
    PRIMARY KEY (de_conta, conta)
);

-- Contas que escolheram nao aparecer em "Jogou com voce ha pouco". Sem linha = aparece.
CREATE TABLE recente_oculto (
    conta_id TEXT PRIMARY KEY
);
