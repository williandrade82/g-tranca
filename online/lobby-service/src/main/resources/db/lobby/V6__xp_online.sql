-- Fase 5 (docs/plano-xp.md, 01/12/2026): nivel de desempenho no SERVIDOR, calculado so a partir de Jogos ONLINE
-- (verificados pelo game-service) - um dado DIFERENTE e SEPARADO do nivel local do aparelho (:data,
-- XpRepository.kt); os dois NUNCA se somam (decisao "Fronteira de confianca"). Mesma media movel exponencial do
-- app local (alfa = 0,2), documentada em XpRegistry.kt.

CREATE TABLE xp_online (
    conta_id      TEXT PRIMARY KEY,
    nivel_medio   DOUBLE PRECISION,
    nivel_dificil DOUBLE PRECISION
);

-- Idempotencia do relato (conta, jogo): o game-service pode reenviar o mesmo Jogo numa nova tentativa de rede;
-- so a 1a vez conta na media movel.
CREATE TABLE xp_online_jogo (
    conta_id      TEXT NOT NULL,
    jogo_id       TEXT NOT NULL,
    registrado_em BIGINT NOT NULL,
    PRIMARY KEY (conta_id, jogo_id)
);
