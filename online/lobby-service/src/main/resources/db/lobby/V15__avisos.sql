-- §18.13: avisos no celular. O aparelho pertence a conta (nao a sessao); um codigo nunca fica em duas contas.
CREATE TABLE lobby.aparelho_aviso (
    codigo       TEXT   PRIMARY KEY,
    conta_id     TEXT   NOT NULL,
    visto_ms     BIGINT NOT NULL,
    lembrete_dia TEXT
);
CREATE INDEX aparelho_aviso_conta ON lobby.aparelho_aviso (conta_id);

-- So quem mudou alguma escolha; sem linha, tudo ligado.
CREATE TABLE lobby.aviso_escolha (
    conta_id TEXT    PRIMARY KEY,
    convites BOOLEAN NOT NULL,
    pedidos  BOOLEAN NOT NULL,
    lembrete BOOLEAN NOT NULL
);
