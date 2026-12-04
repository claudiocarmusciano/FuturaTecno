import { useState, useEffect, useRef } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import axios from 'axios'
import { useAuth } from '../../auth/AuthContext'
import { useCart } from '../../cart/CartContext'
import { NOMBRE_NEGOCIO } from '../../config'
import PaymentPrices from '../../components/PaymentPrices'
import { CASH_DISCOUNT_PERCENTAGE, IVA_PERCENTAGE, cashPrice, mpImmediatePrice, transferTotal, totalIvaIncluido } from '../../utils/paymentPricing'
import { etiquetaEnvio } from '../../utils/envio'
import { textoDemora } from '../../utils/demora'
import { MONTO_MINIMO_PEDIDO_USD, useCotizacion, minimoArs, formatPesos } from '../../utils/minimoCompra'
import { checkoutIniciado, pedidoConfirmado } from '../../utils/analitica'

const formatNumber = (n) =>
  Number(n).toLocaleString('es-AR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })


function CheckoutPage() {
  const { user, isAuth, listo, isAdmin } = useAuth()
  const { items, totalUsd, totalArs, vacio, vaciar } = useCart()
  const navigate = useNavigate()

  const [nombre, setNombre] = useState('')
  const [telefono, setTelefono] = useState('')
  const [notas, setNotas] = useState('')
  const [aceptaCompromiso, setAceptaCompromiso] = useState(false)
  const [medioPago, setMedioPago] = useState('MERCADO_PAGO')
  const [error, setError] = useState('')
  const [enviando, setEnviando] = useState(false)
  const [misPuntos, setMisPuntos] = useState(null)
  const [puntosUsar, setPuntosUsar] = useState(0)
  const [cotizacionActual, setCotizacionActual] = useState(null)
  const cotizacion = useCotizacion()
  const minimo = minimoArs(cotizacion)
  // Al cliente se le muestran pesos: los importes en USD (puntos, mínimo) se pasan con la cotización.
  const enPesos = (usd) => (cotizacion ? `$ ${formatPesos(Math.round(usd * cotizacion))}` : null)

  // Envío: la cotización es opcional. Si no se cotiza (o Andreani no responde), el pedido
  // sale igual y el costo se coordina al contactar al cliente.
  const [cp, setCp] = useState('')
  const [cotizando, setCotizando] = useState(false)
  const [envio, setEnvio] = useState(null)      // respuesta de /api/envio/cotizar
  const [modoEnvio, setModoEnvio] = useState('') // código elegido ('' = a coordinar)
  const faltaParaMinimo = Math.max(0, MONTO_MINIMO_PEDIDO_USD - Number(totalUsd || 0))
  // El admin no tiene mínimo: así puede probar el cobro real con un producto barato.
  const alcanzaMinimo = faltaParaMinimo === 0 || isAdmin

  useEffect(() => {
    if (user?.nombre) setNombre(user.nombre)
  }, [user])

  useEffect(() => {
    if (!isAuth) return
    axios.get('/api/puntos/mis-puntos').then(r => setMisPuntos(r.data)).catch(() => setMisPuntos(null))
    axios.get('/api/cotizacion').then(r => setCotizacionActual(Number(r.data.valor))).catch(() => setCotizacionActual(null))
  }, [isAuth])

  // Una sola vez por visita al checkout, con el carrito tal como llegó.
  const checkoutMedido = useRef(false)
  useEffect(() => {
    if (!listo || vacio || checkoutMedido.current) return
    checkoutMedido.current = true
    checkoutIniciado(items, totalUsd)
  }, [listo, vacio, items, totalUsd])

  if (!listo) return null

  if (vacio) {
    return (
      <div>
        <h1>Confirmar pedido</h1>
        <div className="card">
          <p style={{ color: 'var(--color-text-muted)' }}>El carrito está vacío.</p>
          <Link to="/catalogo">← Volver al catálogo</Link>
        </div>
      </div>
    )
  }

  if (!alcanzaMinimo) {
    return (
      <div>
        <h1>Confirmar pedido</h1>
        <div className="card" style={{ borderLeft: '4px solid var(--color-accion)' }}>
          <h2 style={{ marginTop: 0, fontSize: '18px' }}>Compra mínima{minimo ? `: $ ${formatPesos(minimo)}` : ''}</h2>
          <p style={{ color: 'var(--color-text-muted)' }}>
            Tu carrito suma $ {formatPesos(totalArs)}.{cotizacion && <> Agregá $ {formatPesos(Math.ceil(faltaParaMinimo * cotizacion))} en productos para poder continuar al checkout.</>}
            {' '}Los precios publicados tienen descuento y son válidos desde la compra mínima.
          </p>
          <Link to="/carrito" className="btn-primario" style={{ display: 'inline-block', textDecoration: 'none', marginTop: '8px' }}>
            ← Volver al carrito
          </Link>
        </div>
      </div>
    )
  }

  // El carrito se arma sin cuenta; la sesión se pide recién acá. Al volver del login
  // se vuelve a esta misma pantalla con el carrito intacto (vive en localStorage).
  if (!isAuth) {
    return (
      <div>
        <h1>Confirmar pedido</h1>
        <div className="card" style={{ textAlign: 'center', padding: '40px 20px' }}>
          <p style={{ fontSize: '17px', marginBottom: '6px' }}>Necesitás una cuenta para confirmar</p>
          <p style={{ color: 'var(--color-text-muted)', fontSize: '14px', marginBottom: '22px' }}>
            Es para que puedas seguir tu pedido y tener el historial. Tu carrito se mantiene.
          </p>
          <div style={{ display: 'flex', gap: '12px', justifyContent: 'center', flexWrap: 'wrap' }}>
            <Link
              to="/login"
              state={{ from: '/checkout' }}
              style={{ padding: '12px 26px', borderRadius: '2px', background: 'var(--color-accion)', color: 'var(--color-sobre-accion)', fontWeight: 700, textDecoration: 'none' }}
            >
              Ingresar
            </Link>
            <Link
              to="/registro"
              state={{ from: '/checkout' }}
              style={{ padding: '12px 26px', borderRadius: '2px', border: '1px solid var(--color-border)', color: 'var(--color-text)', fontWeight: 600, textDecoration: 'none' }}
            >
              Crear cuenta
            </Link>
          </div>
        </div>
      </div>
    )
  }

  const cotizarEnvio = async () => {
    setError('')
    setCotizando(true)
    setEnvio(null)
    setModoEnvio('')
    try {
      const { data } = await axios.post('/api/envio/cotizar', {
        cpDestino: cp,
        items: items.map(i => ({ varianteId: i.varianteId, cantidad: i.cantidad }))
      })
      setEnvio(data)
      if (data.disponible && data.opciones.length > 0) {
        setModoEnvio(data.opciones[0].codigo)
      }
    } catch (err) {
      setEnvio({ disponible: false, mensaje: err.response?.data?.error || 'No pudimos cotizar el envío.' })
    } finally {
      setCotizando(false)
    }
  }

  // Algo del stock del local (V54) = retiro en el local, sin envío: el backend lo fuerza igual.
  const hayLocal = items.some(i => i.enLocal)
  const opcionElegida = hayLocal ? null : (envio?.opciones?.find(o => o.codigo === modoEnvio) || null)
  const saldoPuntos = Number(misPuntos?.puntosDisponibles || 0)
  const baseProductosPago = medioPago === 'EFECTIVO' ? cashPrice(totalArs) : totalArs
  const maximoPuntosUsables = Math.max(0, Math.min(saldoPuntos, Math.floor(baseProductosPago / Number(cotizacionActual || 1))))
  const puntosAplicados = Math.min(Math.max(0, Number(puntosUsar) || 0), maximoPuntosUsables)
  const descuentoPuntosArs = cotizacionActual ? puntosAplicados * cotizacionActual : 0
  // Misma cuenta que PrecioService.totalACobrar: productos − puntos, + IVA si es bancarizado, + envío.
  const envioArs = Number(opcionElegida?.totalArs || 0)
  const totalSinIvaConEnvio = Math.max(0, totalArs - descuentoPuntosArs) + envioArs
  // Elit, Invid y el local ya traen el IVA: solo se suma sobre el resto (proporcional, como el backend).
  const ivaIncluidoArs = totalIvaIncluido(items)
  const todoIvaIncluido = items.length > 0 && ivaIncluidoArs >= totalArs
  const textoIva = todoIvaIncluido ? 'Precios con IVA incluido (se factura).'
    : ivaIncluidoArs > 0 ? `Suma ${IVA_PERCENTAGE}% de IVA a los productos que no lo traen incluido (se factura).`
    : `Incluye ${IVA_PERCENTAGE}% de IVA sobre los productos (se factura).`
  const totalTransferenciaConEnvio = transferTotal(totalArs, ivaIncluidoArs, descuentoPuntosArs) + envioArs
  const totalEfectivoConEnvio = Math.max(0, cashPrice(totalArs) - descuentoPuntosArs) + envioArs
  const totalMercadoPago = mpImmediatePrice(totalTransferenciaConEnvio)

  const confirmar = async (e) => {
    e.preventDefault()
    setError('')
    if (!alcanzaMinimo) {
      setError(minimo ? `El pedido mínimo es de $ ${formatPesos(minimo)} en productos.` : 'Tu pedido no llega a la compra mínima.')
      return
    }
    setEnviando(true)
    try {
      const { data: pedido } = await axios.post('/api/pedidos', {
        items: items.map(i => ({ varianteId: i.varianteId, cantidad: i.cantidad })),
        nombreContacto: nombre,
        telefonoContacto: telefono,
        notas,
        aceptaCompromiso,
        medioPago,
        puntosUsar: puntosAplicados,
        // Solo el CP y la modalidad: el costo lo recotiza el backend al confirmar.
        cpDestino: !hayLocal && modoEnvio ? cp : null,
        modoEnvio: hayLocal ? 'retiro-local' : (modoEnvio || null)
      })
      vaciar()
      pedidoConfirmado(pedido, medioPago)
      if (medioPago === 'TRANSFERENCIA' || medioPago === 'EFECTIVO') {
        navigate(`/pedido/${pedido.numero}`, { replace: true })
        return
      }
      try {
        const { data: checkout } = await axios.post(`/api/pedidos/${pedido.numero}/pago/mercadopago`)
        window.location.assign(checkout.checkoutUrl)
      } catch (pagoError) {
        navigate(`/pedido/${pedido.numero}`, {
          replace: true,
          state: { pagoError: pagoError.response?.data?.error || 'El pedido se creó, pero no pudimos abrir Mercado Pago. Podés reintentar desde acá.' }
        })
      }
    } catch (err) {
      setError(err.response?.data?.error || 'No se pudo confirmar el pedido. Probá de nuevo.')
      setEnviando(false)
    }
  }

  return (
    <div>
      <h1>Confirmar pedido</h1>

      <div className="card">
        <h2 style={{ fontSize: '17px', marginTop: 0 }}>Resumen</h2>
        {items.some(textoDemora) && (
          <p role="note" style={{ background: 'rgba(240, 192, 90, .12)', border: '1px solid rgba(240, 192, 90, .45)', borderRadius: '2px', padding: '10px 12px', fontSize: '14px', margin: '0 0 10px' }}>
            Algunos productos de tu pedido tienen una demora de entrega mayor a la habitual: la indicamos en cada uno.
          </p>
        )}
        {items.map(i => (
          <div key={i.varianteId} style={{ display: 'flex', justifyContent: 'space-between', gap: '12px', padding: '9px 0', borderBottom: '1px solid var(--color-border)' }}>
            <span>
              {i.cantidad}× {i.nombre}
              {i.especificaciones && <span style={{ color: 'var(--color-text-muted)', fontSize: '13px' }}> · {i.especificaciones}</span>}
              {textoDemora(i) && <span style={{ color: 'var(--color-warning)', fontSize: '13px', fontWeight: 600 }}> · Entrega en {textoDemora(i)}</span>}
            </span>
            <span style={{ whiteSpace: 'nowrap', fontWeight: 600 }}>$ {formatPesos(i.precioArs * i.cantidad)}</span>
          </div>
        ))}
        <div style={{ marginTop: '14px', fontSize: '19px', fontWeight: 700 }}>Total</div>
        {opcionElegida && <div style={{ textAlign: 'right', fontSize: '13px', color: 'var(--color-text-muted)', marginTop: '6px' }}>{Number(opcionElegida.totalArs) === 0 ? 'Incluye envío gratis en Olavarría.' : `Incluye envío estimado: $ ${formatNumber(opcionElegida.totalArs)}`}</div>}
        <div style={{ textAlign: 'right' }}><PaymentPrices transferPriceOverride={totalTransferenciaConEnvio} cashPriceOverride={totalEfectivoConEnvio}
          usdPrice={cotizacion ? totalSinIvaConEnvio / cotizacion : null} /></div>
      </div>

      <div className="card" style={{ borderLeft: '4px solid var(--color-accion)' }}>
        <h2 style={{ fontSize: '17px', marginTop: 0 }}>Tus puntos</h2>
        {misPuntos === null ? (
          <p style={{ margin: 0, color: 'var(--color-text-muted)', fontSize: '14px' }}>Cargando tu saldo…</p>
        ) : saldoPuntos === 0 ? (
          <p style={{ margin: 0, color: 'var(--color-text-muted)', fontSize: '14px' }}>Todavía no tenés puntos disponibles. Por cada {enPesos(100) || 'cierto monto'} en productos de una compra cobrada sumás 1 punto.</p>
        ) : (
          <>
            <p style={{ margin: '0 0 12px', fontSize: '14px' }}><strong>{saldoPuntos} punto{saldoPuntos === 1 ? '' : 's'} disponibles</strong>{enPesos(saldoPuntos) ? <> = {enPesos(saldoPuntos)} de descuento aprox.</> : null}</p>
            <label style={{ display: 'flex', alignItems: 'center', gap: '10px', flexWrap: 'wrap', fontSize: '14px' }}>
              Usar
              <input type="number" min="0" max={maximoPuntosUsables} value={puntosUsar}
                onChange={e => setPuntosUsar(e.target.value)}
                style={{ width: '90px', padding: '8px', border: '1px solid var(--color-border)', borderRadius: '2px', fontSize: '15px' }} />
              puntos
              <button type="button" onClick={() => setPuntosUsar(maximoPuntosUsables)}
                style={{ padding: '7px 10px', borderRadius: '2px', border: '1px solid var(--color-accion)', background: 'transparent', color: 'var(--color-accion)', cursor: 'pointer', fontWeight: 700 }}>Usar máximo</button>
            </label>
            <p style={{ margin: '9px 0 0', color: 'var(--color-text-muted)', fontSize: '12px' }}>
              {puntosAplicados > 0 ? `Descuento estimado: $ ${formatNumber(descuentoPuntosArs)}. ` : ''}Los puntos se aplican sólo a productos, no al envío. La compra mínima se valida antes del descuento.
            </p>
          </>
        )}
      </div>

      <div className="card">
        <h2 style={{ fontSize: '17px', marginTop: 0 }}>{hayLocal ? 'Retiro' : 'Envío'}</h2>
        {hayLocal ? (
          <div style={{ display: 'flex', alignItems: 'center', gap: '10px', padding: '10px 12px', borderRadius: '2px', border: '1px solid var(--color-accion)' }}>
            <span style={{ flex: 1 }}>
              {etiquetaEnvio('retiro-local')}
              <span style={{ display: 'block', fontSize: '13px', color: 'var(--color-text-muted)' }}>
                Tu pedido incluye productos en stock en el local: se retira ahí. Te avisamos cuando esté listo.
              </span>
            </span>
            <strong>Gratis</strong>
          </div>
        ) : <>
        <p style={{ margin: '0 0 12px', fontSize: '14px', color: 'var(--color-text-muted)' }}>
          Dentro de Olavarría (CP 7400) el envío es gratis. Para el resto del país, ingresá tu
          código postal para cotizar por Andreani. También podés coordinarlo al contactarnos.
        </p>

        <div style={{ display: 'flex', gap: '10px', flexWrap: 'wrap', alignItems: 'flex-start' }}>
          <input
            value={cp}
            onChange={e => setCp(e.target.value)}
            placeholder="Código postal"
            inputMode="numeric"
            maxLength={8}
            style={{ flex: '1 1 160px', padding: '10px', border: '1px solid var(--color-border)', borderRadius: '2px', fontSize: '15px' }}
          />
          <button
            type="button"
            onClick={cotizarEnvio}
            disabled={cotizando || cp.trim().length < 4}
            style={{
              padding: '10px 20px', borderRadius: '2px', border: '1px solid var(--color-border)',
              background: 'transparent', color: 'var(--color-text)', fontWeight: 600, fontSize: '15px',
              cursor: (cotizando || cp.trim().length < 4) ? 'default' : 'pointer',
              opacity: (cotizando || cp.trim().length < 4) ? 0.6 : 1
            }}
          >
            {cotizando ? 'Cotizando...' : 'Cotizar envío'}
          </button>
        </div>

        {envio && !envio.disponible && (
          <p style={{ margin: '12px 0 0', fontSize: '14px', color: 'var(--color-text-muted)' }}>
            {envio.mensaje}
          </p>
        )}

        {envio?.disponible && (
          <div style={{ marginTop: '14px' }}>
            {envio.opciones.map(o => (
              <label
                key={o.codigo}
                style={{
                  display: 'flex', alignItems: 'center', gap: '10px', padding: '10px 12px',
                  marginBottom: '8px', cursor: 'pointer', borderRadius: '2px',
                  border: `1px solid ${modoEnvio === o.codigo ? 'var(--color-accion)' : 'var(--color-border)'}`
                }}
              >
                <input
                  type="radio"
                  name="modoEnvio"
                  checked={modoEnvio === o.codigo}
                  onChange={() => setModoEnvio(o.codigo)}
                  style={{ width: '16px', height: '16px', flexShrink: 0, cursor: 'pointer' }}
                />
                <span style={{ flex: 1 }}>{etiquetaEnvio(o.codigo)}</span>
                <strong style={{ whiteSpace: 'nowrap' }}>{Number(o.totalArs) === 0 ? 'Gratis' : `$ ${formatNumber(o.totalArs)}`}</strong>
              </label>
            ))}

            <label
              style={{
                display: 'flex', alignItems: 'center', gap: '10px', padding: '10px 12px',
                cursor: 'pointer', borderRadius: '2px',
                border: `1px solid ${modoEnvio === '' ? 'var(--color-accion)' : 'var(--color-border)'}`
              }}
            >
              <input
                type="radio"
                name="modoEnvio"
                checked={modoEnvio === ''}
                onChange={() => setModoEnvio('')}
                style={{ width: '16px', height: '16px', flexShrink: 0, cursor: 'pointer' }}
              />
              <span style={{ flex: 1 }}>Prefiero coordinarlo con ustedes</span>
            </label>

            <p style={{ margin: '10px 0 0', fontSize: '12px', color: 'var(--color-text-muted)' }}>
              {opcionElegida?.codigo === 'entrega-local-olavarria'
                ? 'La entrega dentro de Olavarría (CP 7400) no tiene costo.'
                : 'Los costos son estimados de Andreani y se confirman al cerrar el pedido.'}
            </p>
          </div>
        )}
        </>}
      </div>

      {/* Advertencia de vigencia: se acordó avisarlo al confirmar (y va también en el email). */}
      <div className="card" style={{ borderLeft: '4px solid var(--color-accion)' }}>
        <strong>Tu pedido vale hasta mañana a las 6:30 de la mañana.</strong>
        <p style={{ margin: '6px 0 0', fontSize: '14px', color: 'var(--color-text-muted)' }}>
          Si no llegamos a cerrarlo antes de ese horario, el pedido vence y hay que hacerlo
          de nuevo.
        </p>
      </div>

      <div className="card" style={{ borderLeft: '4px solid var(--color-accion)' }}>
        <h2 style={{ fontSize: '17px', margin: '0 0 6px' }}>Forma de pago</h2>
        <label style={{ display: 'flex', gap: '10px', padding: '10px 0', cursor: 'pointer' }}>
          <input type="radio" name="medioPago" checked={medioPago === 'TRANSFERENCIA'} onChange={() => setMedioPago('TRANSFERENCIA')} />
          <span><strong>Transferencia bancaria — $ {formatNumber(totalTransferenciaConEnvio)}</strong><br /><small style={{ color: 'var(--color-text-muted)' }}>{textoIva} Al confirmar te mostramos el pedido para coordinar el pago.</small></span>
        </label>
        <label style={{ display: 'flex', gap: '10px', padding: '10px 0', borderTop: '1px solid var(--color-border)', cursor: 'pointer' }}>
          <input type="radio" name="medioPago" checked={medioPago === 'EFECTIVO'} onChange={() => setMedioPago('EFECTIVO')} />
          <span><strong>Contado efectivo — $ {formatNumber(totalEfectivoConEnvio)}</strong><br /><small style={{ color: 'var(--color-text-muted)' }}>Sin IVA y con {CASH_DISCOUNT_PERCENTAGE}% de descuento sobre los productos. Coordinamos el pago por WhatsApp.</small></span>
        </label>
        <label style={{ display: 'flex', gap: '10px', padding: '10px 0', borderTop: '1px solid var(--color-border)', cursor: 'pointer' }}>
          <input type="radio" name="medioPago" checked={medioPago === 'MERCADO_PAGO'} onChange={() => setMedioPago('MERCADO_PAGO')} />
          <span><strong>Mercado Pago — $ {formatNumber(totalMercadoPago)}</strong><br /><small style={{ color: 'var(--color-text-muted)' }}>{textoIva} Podés pagar en 1, 3, 6 o 12 cuotas fijas.</small></span>
        </label>
      </div>

      <form onSubmit={confirmar} className="card">
        <h2 style={{ fontSize: '17px', marginTop: 0 }}>Tus datos</h2>

        <label style={{ display: 'block', fontSize: '14px', marginBottom: '4px' }}>Nombre</label>
        <input
          value={nombre}
          onChange={e => setNombre(e.target.value)}
          required
          style={{ width: '100%', padding: '10px', marginBottom: '14px', border: '1px solid var(--color-border)', borderRadius: '2px', fontSize: '15px' }}
        />

        <label style={{ display: 'block', fontSize: '14px', marginBottom: '4px' }}>Teléfono</label>
        <input
          value={telefono}
          onChange={e => setTelefono(e.target.value)}
          required
          placeholder="2284 12-3456"
          style={{ width: '100%', padding: '10px', marginBottom: '14px', border: '1px solid var(--color-border)', borderRadius: '2px', fontSize: '15px' }}
        />

        <label style={{ display: 'block', fontSize: '14px', marginBottom: '4px' }}>Notas (opcional)</label>
        <textarea
          value={notas}
          onChange={e => setNotas(e.target.value)}
          rows={3}
          placeholder="Algo que quieras aclarar sobre el pedido"
          style={{ width: '100%', padding: '10px', marginBottom: '16px', border: '1px solid var(--color-border)', borderRadius: '2px', fontSize: '15px', fontFamily: 'inherit' }}
        />

        <label style={{ display: 'flex', alignItems: 'flex-start', gap: '10px', marginBottom: '18px', cursor: 'pointer', fontSize: '14px' }}>
          <input
            type="checkbox"
            checked={aceptaCompromiso}
            onChange={e => setAceptaCompromiso(e.target.checked)}
            required
            style={{ marginTop: '3px', width: '16px', height: '16px', flexShrink: 0, cursor: 'pointer' }}
          />
          <span>
            Entiendo que <strong>confirmar este pedido implica un compromiso de compra</strong>.{' '}
            Voy a pagar el total por {medioPago === 'TRANSFERENCIA' ? 'transferencia' : medioPago === 'EFECTIVO' ? 'contado efectivo' : 'Mercado Pago'} para que {NOMBRE_NEGOCIO} pueda procesar la compra.
          </span>
        </label>

        {error && <p style={{ color: 'var(--color-danger, #c0392b)', fontSize: '14px' }}>{error}</p>}

        <div style={{ display: 'flex', gap: '12px', flexWrap: 'wrap' }}>
          <Link to="/carrito" style={{ padding: '12px 22px', borderRadius: '2px', border: '1px solid var(--color-border)', color: 'var(--color-text)', textDecoration: 'none', fontWeight: 600 }}>
            ← Volver al carrito
          </Link>
          <button
            type="submit"
            disabled={enviando || !aceptaCompromiso}
            style={{
              padding: '12px 26px', borderRadius: '2px', border: 'none',
              cursor: (enviando || !aceptaCompromiso) ? 'default' : 'pointer', opacity: (enviando || !aceptaCompromiso) ? 0.6 : 1,
              background: 'var(--color-accion)', color: 'var(--color-sobre-accion)', fontWeight: 700, fontSize: '16px'
            }}
          >
            {enviando ? 'Confirmando...' : medioPago === 'TRANSFERENCIA' ? 'Confirmar pedido por transferencia' : medioPago === 'EFECTIVO' ? 'Confirmar pedido en efectivo' : 'Confirmar y pagar con Mercado Pago'}
          </button>
        </div>
        <p style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginTop: '10px', marginBottom: 0 }}>
          El importe y los datos del pedido se verifican nuevamente en el servidor antes de abrir el pago.
        </p>
      </form>
    </div>
  )
}

export default CheckoutPage
