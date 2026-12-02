-- Familias de foto (2026-12-02): una foto por marca + línea comercial (ver FamiliaFoto.java),
-- y por color cuando el artículo dice uno solo ('' = sin color o varios).
CREATE TABLE familias_foto (
    clave          VARCHAR(200)  NOT NULL,
    color          VARCHAR(60)   NOT NULL DEFAULT '',
    nombre         VARCHAR(300),
    imagen_url     VARCHAR(1000) NOT NULL,
    actualizado_at TIMESTAMP     NOT NULL DEFAULT now(),
    PRIMARY KEY (clave, color)
);

-- Familias que el sistema separó y el admin unió: todo lo de `origen` se trata como `destino`.
CREATE TABLE familias_foto_union (
    origen     VARCHAR(200) PRIMARY KEY,
    destino    VARCHAR(200) NOT NULL,
    creado_at  TIMESTAMP    NOT NULL DEFAULT now()
);

-- Un producto que quedó mal agrupado y el admin sacó de su familia.
ALTER TABLE productos ADD COLUMN familia_foto_excluida BOOLEAN NOT NULL DEFAULT false;
