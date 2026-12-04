// Los precios del catálogo son SIN IVA. Lo bancarizado (transferencia y Mercado Pago) se factura
// y suma el IVA a los productos (no al envío); el efectivo y los dólares van sin IVA.
// Tiene que coincidir con iva.venta-porcentaje del backend (application.yml).
export const IVA_PERCENTAGE = 21

/** Precio con IVA, el que se paga por transferencia. */
export const withIva = (precioSinIva) =>
  Number(precioSinIva || 0) * (1 + IVA_PERCENTAGE / 100)

/**
 * Lo que se paga por transferencia. Elit, Invid y el stock del local tienen el precio con IVA incluido
 * (2026-12-04, V55): a esos no se les suma.
 */
export const transferPrice = (precio, ivaIncluido) => ivaIncluido ? Number(precio || 0) : withIva(precio)

/**
 * Productos por transferencia, con puntos: el IVA solo sobre la parte SIN IVA incluido (proporcional),
 * igual que PrecioService.totalACobrar del backend.
 */
export const transferTotal = (totalArs, ivaIncluidoArs = 0, descuentoArs = 0) => {
  const total = Number(totalArs || 0)
  const neto = Math.max(0, total - Number(descuentoArs || 0))
  const proporcionSinIva = total > 0 ? 1 - Math.min(Number(ivaIncluidoArs || 0), total) / total : 1
  return neto + neto * proporcionSinIva * IVA_PERCENTAGE / 100
}

/** Parte del carrito con IVA incluido. */
export const totalIvaIncluido = (items) =>
  (items || []).filter(i => i.ivaIncluido).reduce((s, i) => s + Number(i.precioArs || 0) * Number(i.cantidad || 0), 0)

// Checkout online con acreditación inmediata: 6,29% + IVA. Estos valores deben mantenerse
// alineados con application.yml. Los factores de cuotas son orientativos: MP define el valor
// definitivo según tarjeta, emisor y promociones al entrar al checkout.
export const MP_EFFECTIVE_FEE = 0.0629 * 1.21

/** Bruto a cobrar por Mercado Pago a partir del importe YA con IVA (y envío). */
export const mpImmediatePrice = (importeConIva) =>
  Number(importeConIva || 0) / (1 - MP_EFFECTIVE_FEE)

// Tiene que coincidir con contado-efectivo.descuento-porcentaje del backend (application.yml).
export const CASH_DISCOUNT_PERCENTAGE = 5

/** El descuento por contado aplica al valor de los productos (sin IVA), no al flete. */
export const cashPrice = (precioSinIva) =>
  Number(precioSinIva || 0) * (1 - CASH_DISCOUNT_PERCENTAGE / 100)
