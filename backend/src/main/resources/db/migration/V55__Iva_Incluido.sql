-- 2026-12-04, pedido del usuario: Elit, Invid y el stock del local tienen el costo CON IVA (alícuotas de
-- 10,5% y 21% según el artículo), así que su precio se publica "IVA incluido" y al cobrar por transferencia
-- o Mercado Pago no se les suma el IVA. El resto del catálogo sigue sin IVA.
ALTER TABLE pedido_items ADD COLUMN iva_incluido BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE pedidos ADD COLUMN total_iva_incluido_ars NUMERIC(14, 2) NOT NULL DEFAULT 0;
