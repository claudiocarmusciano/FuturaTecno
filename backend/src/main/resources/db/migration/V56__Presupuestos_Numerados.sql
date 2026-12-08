-- 2026-12-08, pedido del usuario: todo presupuesto de "Armá tu PC" que se imprime queda guardado y
-- numerado (el número es el id), también el de un invitado (usuario_id null). impreso_at = última impresión.
ALTER TABLE presupuestos_pc ALTER COLUMN usuario_id DROP NOT NULL;
ALTER TABLE presupuestos_pc ADD COLUMN impreso_at TIMESTAMP;
