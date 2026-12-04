-- Stock del local físico (2026-12-04, pedido del usuario).
-- Un proveedor "propio": lo edita solo el admin, Depurar catálogo no lo toca y las cargas no lo pisan.
ALTER TABLE proveedores ADD COLUMN propio BOOLEAN NOT NULL DEFAULT false;

INSERT INTO proveedores (nombre, margen_porcentaje, flete_porcentaje, activo, created_at, updated_at, codigo, propio)
VALUES ('Tecnópolis Local', 15, 0, true, now(), now(), 'LOC', true)
ON CONFLICT (nombre) DO UPDATE SET propio = true;

-- El producto del local reemplaza en la tienda a este producto de un proveedor mientras tenga stock.
ALTER TABLE productos ADD COLUMN reemplaza_producto_id BIGINT REFERENCES productos(id);

-- Unidades del local que el pedido descontó: se devuelven si vence o se cancela.
ALTER TABLE pedido_items ADD COLUMN stock_local_reservado INTEGER NOT NULL DEFAULT 0;
