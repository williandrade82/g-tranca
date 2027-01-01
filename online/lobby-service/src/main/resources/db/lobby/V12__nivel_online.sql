-- §18.11 (01/01/2027): pontos de experiencia. Por jogo, no lugar da conta (saem com o detalhe, em 12 meses); o total fica.
-- Os jogos anteriores a esta regra nao pontuam.
ALTER TABLE jogo_online_assento ADD COLUMN pontos INT NOT NULL DEFAULT 0;
ALTER TABLE jogo_online_total ADD COLUMN pontos BIGINT NOT NULL DEFAULT 0;
