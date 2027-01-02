-- Sec18.14: dias em que o e-mail "ha denuncias esperando" ja saiu (no maximo um por dia).
CREATE TABLE aviso_denuncia (
    dia        TEXT   PRIMARY KEY,
    enviado_ms BIGINT NOT NULL
);
