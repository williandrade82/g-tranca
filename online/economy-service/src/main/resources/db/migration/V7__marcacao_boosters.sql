-- §17.2/§18.5 (06/12/2026): marcacao de boosters do proximo jogo ONLINE, guardada na CONTA (nunca no aparelho),
-- analoga a marcacao local (:data, no aparelho). Ao contrario de `lancamento`/`config_loja` (append-only), so
-- interessa o estado ATUAL da marcacao: a linha e substituida no lugar (UPDATE), sem historico.

CREATE TABLE marcacao_boosters (
    conta_id      TEXT PRIMARY KEY REFERENCES conta (id),
    boosters      TEXT NOT NULL DEFAULT '',  -- ids do catalogo separados por virgula, no maximo 3 distintos (Loadout.MAX)
    atualizado_em TIMESTAMPTZ NOT NULL DEFAULT now()
);
