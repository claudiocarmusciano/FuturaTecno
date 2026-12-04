import { useState, useEffect } from 'react'
import { useParams, useNavigate, useLocation, Link } from 'react-router-dom'
import axios from 'axios'
import { WHATSAPP_NUMBER, NOMBRE_NEGOCIO, TITULO_SITIO } from '../../config'
import { useCart } from '../../cart/CartContext'
import PaymentPrices from '../../components/PaymentPrices'
import AvisoMinimo from '../../components/AvisoMinimo'
import EditarComoAdmin from '../../components/EditarComoAdmin'
import CostoAdmin, { useCostosAdmin } from '../../components/CostoAdmin'
import './CatalogPage.css'
import { IconCart, IconChat, IconCheck, IconTruck } from '../../components/icons'
import { textoDemora } from '../../utils/demora'
import { productoVisto } from '../../utils/analitica'

const nombreProducto = (p) =>
  [p.categoria, p.marca, p.modelo].filter(Boolean).join(' ')

const formatFecha = (iso) =>
  iso ? new Date(iso).toLocaleDateString('es-AR', { day: '2-digit', month: '2-digit', year: 'numeric' }) : null

// Fecha larga con día de la semana, ej: "miércoles 25 de junio". Se interpreta como fecha local.
const formatFechaLarga = (isoDate) => {
  if (!isoDate) return null
  const [y, m, d] = isoDate.split('-').map(Number)
  return new Date(y, m - 1, d).toLocaleDateString('es-AR', { weekday: 'long', day: 'numeric', month: 'long' })
}

function ProductDetailPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const location = useLocation()
  const [producto, setProducto] = useState(null)
  const [cargando, setCargando] = useState(true)
  const [error, setError] = useState('')
  const [eta, setEta] = useState(null)
  const [imagenActiva, setImagenActiva] = useState(0)
  const { agregar } = useCart()
  const [agregado, setAgregado] = useState(null)   // id de la variante recién agregada (feedback)
  const costosAdmin = useCostosAdmin(producto ? [producto.id] : [])

  useEffect(() => {
    setCargando(true)
    setImagenActiva(0)
    axios.get(`/api/productos/${id}`)
      .then(res => {
        setProducto(res.data)
        productoVisto({
          id: res.data.id,
          nombre: [res.data.marca, res.data.modelo].filter(Boolean).join(' '),
          precioUsd: res.data.variantes?.[0]?.precioUsd
        })
      })
      .catch(err => {
        console.error(err)
        setError('No se encontró el producto.')
      })
      .finally(() => setCargando(false))
  }, [id])

  // Título de la pestaña al navegar dentro de la tienda (al entrar directo ya lo pone el backend).
  useEffect(() => {
    if (!producto) return
    const marca = producto.marca || ''
    const nombre = producto.modelo?.toLowerCase().startsWith(marca.toLowerCase())
      ? producto.modelo : [marca, producto.modelo].filter(Boolean).join(' ')
    document.title = `${nombre} | Tecnópolis Olavarría`
    // Al salir vuelve el título general (no el anterior: al entrar directo, el anterior es el del producto).
    return () => { document.title = TITULO_SITIO }
  }, [producto])

  useEffect(() => {
    axios.get('/api/eta').then(res => setEta(res.data)).catch(err => console.error('ETA:', err))
  }, [])

  // Vuelve al catálogo conservando los filtros: si venimos de él, hace "atrás" en el historial
  // (restaura la URL con ?cat=&marca=... y la posición de scroll). Si se entró directo al
  // detalle (link compartido), va al catálogo normal.
  const volverAlCatalogo = (e) => {
    e.preventDefault()
    if (location.key !== 'default') navigate(-1)
    else navigate('/catalogo')
  }
  const volver = (
    <a href="/catalogo" onClick={volverAlCatalogo} style={{ color: 'var(--color-accent)', textDecoration: 'none', fontSize: '14px', fontWeight: 600 }}>← Volver al catálogo</a>
  )

  if (cargando) return (<div>{volver}<div className="card" style={{ marginTop: '16px' }}><p>Cargando...</p></div></div>)
  if (error || !producto) return (<div>{volver}<div className="card" style={{ marginTop: '16px', color: 'var(--color-danger)' }}>{error || 'Producto no disponible.'}</div></div>)

  const nombre = nombreProducto(producto)
  const mensaje = `Hola ${NOMBRE_NEGOCIO}, me interesa el ${nombre} que vi en el catálogo. ¿Está disponible?`
  const waLink = `https://wa.me/${WHATSAPP_NUMBER}?text=${encodeURIComponent(mensaje)}`

  return (
    <div>
      {volver}

      <div className="card detalle-grid" style={{ marginTop: '16px' }}>
        {/* Imagen */}
        <div>
          {(() => {
            const imagenes = producto.imagenes?.length ? producto.imagenes : (producto.imagenUrl ? [producto.imagenUrl] : [])
            const actual = imagenes[imagenActiva] ?? imagenes[0]
            return actual ? (
              <>
                <div className="product-detail-image-frame">
                  <img src={actual} alt={nombre} className="catalog-product-image" onError={(e) => { e.currentTarget.style.display = 'none' }} />
                </div>
                {imagenes.length > 1 && (
                  <div style={{ display: 'flex', gap: '8px', marginTop: '10px' }}>
                    {imagenes.map((url, i) => (
                      <button
                        key={url + i}
                        type="button"
                        className="boton-tarjeta"
                        aria-label={`Ver foto ${i + 1}`}
                        onClick={() => setImagenActiva(i)}
                        style={{
                          width: '56px', height: '56px', padding: 0, background: '#fff', cursor: 'pointer',
                          border: `2px solid ${i === imagenActiva ? 'var(--color-accent)' : 'var(--color-border)'}`,
                          borderRadius: '8px', overflow: 'hidden'
                        }}
                      >
                        <img src={url} alt="" style={{ width: '100%', height: '100%', objectFit: 'contain' }} />
                      </button>
                    ))}
                  </div>
                )}
              </>
            ) : (
              <div className="product-detail-image-frame" style={{
                background: 'var(--color-surface-2)',
                display: 'flex', alignItems: 'center', justifyContent: 'center', color: 'var(--color-text-muted)'
              }}>Sin imagen</div>
            )
          })()}
        </div>

        {/* Info */}
        <div>
          {(producto.seccion || producto.categoriaPadre) && (
            <p style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginBottom: '6px' }}>
              {[producto.seccion, producto.categoriaPadre].filter(Boolean).join(' › ')}
            </p>
          )}
          {producto.categoria && (
            <span className="chip-categoria" style={{ marginBottom: '12px' }}>{producto.categoria}</span>
          )}
          <h1 style={{ margin: '8px 0 4px', fontSize: '30px' }}>{producto.marca} {producto.modelo}</h1>
          <EditarComoAdmin productoId={producto.id} style={{ margin: '6px 0 10px' }} />
          <CostoAdmin costo={costosAdmin[producto.id]} />
          {producto.sku && <p style={{ margin: '0 0 20px', fontSize: '12px', color: 'var(--color-text-muted)' }}>Cód. {producto.sku}</p>}

          {producto.variantes.map(v => (
            <div key={v.id} style={{ borderTop: '1px solid var(--color-border)', padding: '16px 0' }}>
              {v.especificaciones && (
                <p style={{ fontSize: '14px', color: 'var(--color-text-muted)', marginBottom: '8px' }}>{v.especificaciones}</p>
              )}
              <PaymentPrices precio={v.precioArs} usdPrice={v.precioUsd} ivaIncluido={producto.ivaIncluido} />
              <AvisoMinimo style={{ marginTop: '12px' }} />
              {/* El carrito es por variante: el precio vive en la variante, no en el producto. */}
              <button
                type="button"
                onClick={() => { agregar(producto, v); setAgregado(v.id) }}
                style={{
                  marginTop: '12px', display: 'inline-flex', alignItems: 'center', gap: '8px',
                  background: agregado === v.id ? 'var(--color-accent-light)' : 'var(--color-accion)',
                  color: agregado === v.id ? 'var(--color-accion)' : 'var(--color-sobre-accion)', border: agregado === v.id ? '1px solid var(--color-accion)' : 'none',
                  padding: '11px 22px', borderRadius: '2px', fontSize: '15px', fontWeight: 600, cursor: 'pointer'
                }}
              >
                {agregado === v.id ? <><IconCheck /> Agregado al carrito</> : <><IconCart /> Agregar al carrito</>}
              </button>
              {agregado === v.id && (
                <Link to="/carrito" style={{ marginLeft: '14px', fontSize: '14px', color: 'var(--color-accent)', fontWeight: 600 }}>
                  Ver carrito →
                </Link>
              )}
            </div>
          ))}

          <p style={{ fontSize: '13px', color: 'var(--color-price)', margin: producto.ultimaActualizacion ? '12px 0 2px' : '12px 0 16px' }}>Stock sujeto a disponibilidad: se confirma al procesar el pedido. Las fotos son de referencia.</p>
          {producto.ultimaActualizacion && (
            <p style={{ fontSize: '12px', color: 'var(--color-text-muted)', margin: '0 0 16px' }}>
              Última actualización: {formatFecha(producto.ultimaActualizacion)}
            </p>
          )}

          {/* Estimación de entrega (ETA); lo del stock del local se retira en el local (V54) */}
          {producto.enLocal ? (
            <div style={{
              background: 'var(--color-accent-light)', border: '1px solid var(--color-accion)', borderRadius: '2px',
              padding: '14px 16px', marginBottom: '20px', fontSize: '14px', color: 'var(--color-text)'
            }}>
              <strong>En stock en el local · retiralo hoy</strong>
              <div style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginTop: '4px' }}>
                Retiro en San Martín 2821, Olavarría. Este producto no se envía.
              </div>
            </div>
          ) : textoDemora(producto) ? (
            <div style={{
              background: 'rgba(240, 192, 90, .12)', border: '1px solid rgba(240, 192, 90, .45)', borderRadius: '2px',
              padding: '14px 16px', marginBottom: '20px', fontSize: '14px', color: 'var(--color-text)'
            }}>
              <IconTruck /> <strong>Entrega estimada: {textoDemora(producto)}</strong>
              <div style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginTop: '4px' }}>
                Este producto tiene una demora de entrega de {textoDemora(producto)}.
              </div>
            </div>
          ) : eta?.fechaEntrega && (
            <div style={{
              background: 'var(--color-accent-light)', border: '1px solid var(--color-border)', borderRadius: '2px',
              padding: '14px 16px', marginBottom: '20px', fontSize: '14px', color: 'var(--color-text-muted)'
            }}>
              <IconTruck /> <strong>Entrega estimada:</strong> {formatFechaLarga(eta.fechaEntrega)}
              <div style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginTop: '4px' }}>
                Comprando hoy{eta.antesDeCorte ? '' : ` (después de las ${eta.horaCorte}:00 hs)`} · {eta.diasHabiles} días hábiles · no incluye fines de semana ni feriados.
              </div>
            </div>
          )}

          {/* Botón WhatsApp */}
          <a
            href={waLink}
            target="_blank"
            rel="noreferrer"
            style={{
              display: 'inline-flex', alignItems: 'center', gap: '10px',
              background: '#25D366', color: 'white', textDecoration: 'none',
              padding: '12px 24px', borderRadius: '2px', fontSize: '16px', fontWeight: 600,
              boxShadow: '0 2px 6px rgba(37,211,102,0.4)'
            }}
          >
            <IconChat size="20px" /> Consultar por WhatsApp
          </a>
          <p style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginTop: '10px' }}>
            Te abrimos un chat con el producto ya identificado.
          </p>
        </div>
      </div>
    </div>
  )
}

export default ProductDetailPage
