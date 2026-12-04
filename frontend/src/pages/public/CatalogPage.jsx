import { useState, useEffect, useMemo, useRef } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import axios from 'axios'
import { indexarArbol } from '../../utils/categorias'
import { useCart } from '../../cart/CartContext'
import PaymentPrices from '../../components/PaymentPrices'
import { textoMinimo } from '../../utils/minimoCompra'
import EditarComoAdmin from '../../components/EditarComoAdmin'
import CostoAdmin, { useCostosAdmin } from '../../components/CostoAdmin'
import { IconArrowUpRight, IconBanknote, IconCart, IconCheck, IconGrid, IconMenu, IconSearchLine, IconX } from '../../components/icons'
import './CatalogPage.css'
import { textoDemora } from '../../utils/demora'
import FiltrosAtributos from '../../components/FiltrosAtributos'
import { WHATSAPP_NUMBER } from '../../config'

const formatFecha = (iso) =>
  iso ? new Date(iso).toLocaleDateString('es-AR', { day: '2-digit', month: '2-digit', year: 'numeric' }) : null

const formatFechaLarga = (isoDate) => {
  if (!isoDate) return null
  const [y, m, d] = isoDate.split('-').map(Number)
  return new Date(y, m - 1, d).toLocaleDateString('es-AR', { weekday: 'long', day: 'numeric', month: 'long' })
}

// Orden por defecto del catálogo: del más barato al más caro. "relevancia" (el orden en que
// los devuelve la API) queda como opción, pero ya no es lo primero que ve el visitante.
const ORDEN_POR_DEFECTO = 'precio-asc'
// Sin mínimo por defecto: el catálogo arranca mostrando TODO. Antes arrancaba en US$50 y eso
// dejaba 924 de 4.363 productos invisibles para quien no tocara el filtro — cables, adaptadores,
// fundas y accesorios que sí están a la venta. El campo sigue ahí para que el visitante acote
// cuando quiera.
const PRECIO_MINIMO_PREDETERMINADO_USD = ''
const PISO_PORTADA_USD = 50

// Cuántas tarjetas se pintan por página. 24 es divisible por 2, 3 y 4, así que la última fila
// queda completa en cualquiera de los anchos de la grilla (auto-fill de 260px).
// La paginación y los filtros los resuelve el servidor (GET /api/productos/buscar).
const POR_PAGINA = 24

// Claves de los filtros por características que puede traer la URL (las define el servidor).
const CLAVES_ATRIBUTO = ['generacion', 'version', 'capacidad', 'ram', 'red', 'color', 'pulgadas', 'hz', 'resolucion', 'pantalla', 'serie', 'chip', 'vram', 'ddr', 'formato', 'modulos', 'mhz', 'rgb', 'procesador', 'almacenamiento', 'gpu', 'panel', 'socket', 'video', 'cooler', 'chipset', 'tipo', 'interfaz', 'potencia', 'certificacion']
const atributosDe = (searchParams) => {
  const out = {}
  for (const k of CLAVES_ATRIBUTO) {
    const v = searchParams.get(k)
    if (v) out[k] = v.split(',').filter(Boolean)
  }
  return out
}
// Espera antes de consultar mientras se escribe (búsqueda y precios): sin esto, cada tecla es un request.
const ESPERA_TECLEO_MS = 300

// Valor que se estabiliza recién cuando deja de cambiar por `ms` milisegundos.
function useDemorado(valor, ms) {
  const [demorado, setDemorado] = useState(valor)
  useEffect(() => {
    const t = setTimeout(() => setDemorado(valor), ms)
    return () => clearTimeout(t)
  }, [valor, ms])
  return demorado
}

const botonPagina = (activo, deshabilitado) => ({
  padding: '8px 14px', borderRadius: '2px', fontSize: '14px', fontWeight: 600,
  border: `1px solid ${activo ? 'var(--color-accion)' : 'var(--color-border)'}`,
  background: activo ? 'var(--color-accion)' : 'transparent',
  color: activo ? 'var(--color-sobre-accion)' : 'var(--color-text)',
  cursor: deshabilitado ? 'default' : 'pointer',
  opacity: deshabilitado ? 0.35 : 1
})

/**
 * Números a mostrar: siempre la primera y la última, más una ventana alrededor de la actual.
 * Con 603 productos son 26 páginas — listarlas todas sería una tira inusable en mobile.
 */
const paginasVisibles = (actual, total) => {
  if (total <= 7) return Array.from({ length: total }, (_, i) => i + 1)
  const nums = new Set([1, total, actual, actual - 1, actual + 1])
  const ordenadas = [...nums].filter(n => n >= 1 && n <= total).sort((a, b) => a - b)
  const out = []
  ordenadas.forEach((n, i) => {
    if (i > 0 && n - ordenadas[i - 1] > 1) out.push('…')
    out.push(n)
  })
  return out
}

// Nodo del árbol de categorías, tipo acordeón: si tiene subcategorías, tocar la fila entera
// pliega/despliega (no filtra); si es una hoja (subcategoría, o categoría sin hijos), tocarla filtra.
function NodoCategoria({ nodo, nivel, seleccionado, onSeleccionar, expandidos, toggleExpandir }) {
  const tieneHijos = nodo.hijos && nodo.hijos.length > 0
  const expandido = expandidos.has(nodo.id)
  const activo = seleccionado === nodo.id

  return (
    <div style={nivel === 0 ? { borderBottom: '1px solid var(--color-border)' } : {}}>
      <button
        onClick={() => tieneHijos ? toggleExpandir(nodo.id) : onSeleccionar(nodo.id)}
        style={{
          display: 'flex', alignItems: 'center', justifyContent: 'space-between', width: '100%',
          background: 'none', border: 'none', cursor: 'pointer', textAlign: 'left',
          padding: nivel === 0 ? '11px 4px' : '9px 4px 9px', paddingLeft: `${4 + nivel * 16}px`,
          fontSize: nivel === 0 ? '14px' : '13px', fontWeight: activo ? 700 : (nivel === 0 ? 600 : 500),
          color: activo ? 'var(--color-accent)' : 'var(--color-text)'
        }}
      >
        <span>{nodo.nombre}</span>
        {tieneHijos && (
          <span style={{ color: 'var(--color-text-muted)', fontSize: '11px' }}>{expandido ? '▾' : '▸'}</span>
        )}
      </button>
      {tieneHijos && expandido && (
        <div style={{ paddingBottom: '4px' }}>
          {nodo.hijos.map(h => (
            <NodoCategoria
              key={h.id} nodo={h} nivel={nivel + 1}
              seleccionado={seleccionado} onSeleccionar={onSeleccionar}
              expandidos={expandidos} toggleExpandir={toggleExpandir}
            />
          ))}
        </div>
      )}
    </div>
  )
}

// Estilo de cada opción dentro del panel desplegable de marcas.
const opcionMarca = (activo) => ({
  display: 'block', width: '100%', textAlign: 'left', padding: '8px 10px',
  background: activo ? 'var(--color-accion)' : 'none', border: 'none', borderRadius: '2px',
  cursor: 'pointer', fontSize: '14px', color: activo ? 'var(--color-sobre-accion)' : 'var(--color-text)',
  fontWeight: activo ? 600 : 500
})

// Filtro de marca como menú desplegable: se abre al tocar el botón, muestra la marca elegida,
// y al seleccionar una opción (o clickear afuera) se vuelve a plegar. Mismo comportamiento en desktop y mobile.
function MarcaDropdown({ marca, marcas, onChange }) {
  const [abierto, setAbierto] = useState(false)
  const ref = useRef(null)

  useEffect(() => {
    if (!abierto) return
    const onDoc = (e) => { if (ref.current && !ref.current.contains(e.target)) setAbierto(false) }
    document.addEventListener('mousedown', onDoc)
    return () => document.removeEventListener('mousedown', onDoc)
  }, [abierto])

  const elegir = (m) => { onChange(m); setAbierto(false) }

  return (
    <div ref={ref} style={{ position: 'relative', maxWidth: '260px' }}>
      <button
        type="button"
        onClick={() => setAbierto(a => !a)}
        style={{
          display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '10px', width: '100%',
          padding: '9px 12px', fontSize: '14px', border: '1px solid var(--color-border)', borderRadius: '2px',
          background: 'var(--color-surface-2)', color: 'var(--color-text)', cursor: 'pointer'
        }}
      >
        <span style={{ whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>{marca || 'Todas las marcas'}</span>
        <span style={{ color: 'var(--color-text-muted)', fontSize: '11px' }}>{abierto ? '▾' : '▸'}</span>
      </button>
      {abierto && (
        <div style={{
          position: 'absolute', top: 'calc(100% + 4px)', left: 0, right: 0, zIndex: 20,
          background: 'var(--color-surface-2)', border: '1px solid var(--color-border)', borderRadius: '2px',
          boxShadow: 'var(--shadow)', maxHeight: '280px', overflowY: 'auto', padding: '4px'
        }}>
          <button type="button" onClick={() => elegir('')} style={opcionMarca(marca === '')}>Todas</button>
          {marcas.map(m => (
            <button key={m} type="button" onClick={() => elegir(m)} style={opcionMarca(marca === m)}>{m}</button>
          ))}
        </div>
      )}
    </div>
  )
}

function CatalogPage() {
  // Última respuesta del servidor: la página visible + las facetas del catálogo completo.
  const [resultado, setResultado] = useState(null)
  const [cargando, setCargando] = useState(true)       // primera carga: todavía no hay nada que mostrar
  const [actualizando, setActualizando] = useState(false)   // cambió un filtro: se atenúa lo que ya está
  const [error, setError] = useState('')

  // Los filtros viven en la URL (?cat=&marca=&q=&orden=&min=&max=) para que se conserven
  // al volver desde el detalle de un producto (o con el botón "atrás" del navegador).
  const [searchParams, setSearchParams] = useSearchParams()

  const [arbol, setArbol] = useState([])
  const [categoriaId, setCategoriaId] = useState(() => {
    const c = searchParams.get('cat')
    return c ? Number(c) : ''
  })
  const [expandidos, setExpandidos] = useState(new Set())
  const [menuAbierto, setMenuAbierto] = useState(false)   // drawer de categorías en mobile

  const [busqueda, setBusqueda] = useState(() => searchParams.get('q') || '')
  const [marca, setMarca] = useState(() => searchParams.get('marca') || '')
  const [orden, setOrden] = useState(() => searchParams.get('orden') || ORDEN_POR_DEFECTO)   // 'relevancia', 'precio-asc', 'precio-desc'
  // El catálogo muestra todos los precios salvo que el visitante acote con estos campos.
  const [precioMin, setPrecioMin] = useState(() => searchParams.get('min') || PRECIO_MINIMO_PREDETERMINADO_USD)
  const [precioMax, setPrecioMax] = useState(() => searchParams.get('max') || '')
  const [eta, setEta] = useState(null)
  const [cotizacion, setCotizacion] = useState(null)
  const { agregar } = useCart()
  const [agregado, setAgregado] = useState(null)   // id del producto recién agregado (feedback)
  const [pagina, setPagina] = useState(() => Math.max(1, Number(searchParams.get('pag')) || 1))
  // Filtros por características: { capacidad: ['256GB', '512GB'], color: ['Black'] }
  const [atributos, setAtributos] = useState(() => atributosDe(searchParams))
  const toggleAtributo = (clave, valor) => setAtributos(prev => {
    const actuales = prev[clave] || []
    const nuevos = actuales.includes(valor) ? actuales.filter(v => v !== valor) : [...actuales, valor]
    const next = { ...prev }
    if (nuevos.length) next[clave] = nuevos; else delete next[clave]
    return next
  })

  // Refleja los filtros actuales en la URL (replace: no ensucia el historial en cada tecla).
  useEffect(() => {
    const params = {}
    if (categoriaId) params.cat = String(categoriaId)
    if (marca) params.marca = marca
    if (busqueda) params.q = busqueda
    if (orden && orden !== ORDEN_POR_DEFECTO) params.orden = orden
    if (precioMin) params.min = precioMin
    if (precioMax) params.max = precioMax
    if (pagina > 1) params.pag = String(pagina)   // al volver del detalle, se vuelve a la misma página
    for (const [k, v] of Object.entries(atributos)) params[k] = v.join(',')
    setSearchParams(params, { replace: true })
  }, [categoriaId, marca, busqueda, orden, precioMin, precioMax, pagina, atributos, setSearchParams])

  const busquedaDemorada = useDemorado(busqueda.trim(), ESPERA_TECLEO_MS)
  const minDemorado = useDemorado(precioMin, ESPERA_TECLEO_MS)
  const maxDemorado = useDemorado(precioMax, ESPERA_TECLEO_MS)

  // Cualquier cambio de filtro devuelve a la página 1: si estabas en la 12 y filtrás algo que
  // deja 3 resultados, quedarías mirando una página vacía. Se compara contra los filtros previos
  // (y no con un "primer render") para respetar la página que vino en la URL también cuando
  // React corre los efectos dos veces en desarrollo.
  const claveFiltros = JSON.stringify([categoriaId, marca, busquedaDemorada, orden, minDemorado, maxDemorado, atributos])
  const filtrosPrevios = useRef(claveFiltros)
  useEffect(() => {
    if (filtrosPrevios.current === claveFiltros) return
    filtrosPrevios.current = claveFiltros
    setPagina(1)
  }, [claveFiltros])

  useEffect(() => {
    const params = { page: pagina, size: POR_PAGINA, orden }
    if (categoriaId) params.cat = categoriaId
    if (marca) params.marca = marca
    if (busquedaDemorada) params.q = busquedaDemorada
    // El filtro de precio se escribe en PESOS (al cliente no se le muestran dólares), pero el
    // backend filtra en USD: se convierte con la cotización del día. Sin cotización, no se filtra.
    const tasa = Number(cotizacion?.valor)
    if (tasa && minDemorado !== '' && Number.isFinite(Number(minDemorado))) params.min = (Number(minDemorado) / tasa).toFixed(2)
    // Al entrar sin filtros, el catálogo arranca en US$ 50 (pedido del usuario, 2026-10-25): si no,
    // lo primero que se ve son cables de un dólar. Buscando, o dentro de una categoría o marca, se ve todo.
    else if (minDemorado === '' && !busquedaDemorada && !categoriaId && !marca) params.min = PISO_PORTADA_USD
    if (tasa && maxDemorado !== '' && Number.isFinite(Number(maxDemorado))) params.max = (Number(maxDemorado) / tasa).toFixed(2)
    for (const [k, v] of Object.entries(atributos)) params[k] = v.join(',')

    // Si el usuario cambia de filtro antes de que llegue la respuesta anterior, esa se descarta:
    // sin esto, una respuesta lenta podía pisar a una más nueva y mostrar resultados de otro filtro.
    const control = new AbortController()
    setActualizando(true)
    axios.get('/api/productos/buscar', { params, signal: control.signal })
      .then(res => { setResultado(res.data); setError('') })
      .catch(err => {
        if (axios.isCancel(err)) return
        console.error('Error al cargar catálogo:', err)
        setError('No se pudo cargar el catálogo. Probá recargar la página en unos segundos.')
      })
      .finally(() => {
        if (control.signal.aborted) return
        setCargando(false)
        setActualizando(false)
      })
    return () => control.abort()
  }, [pagina, categoriaId, marca, busquedaDemorada, orden, minDemorado, maxDemorado, atributos, cotizacion])

  useEffect(() => {
    axios.get('/api/categorias').then(res => setArbol(res.data)).catch(err => console.error('Categorías:', err))
    axios.get('/api/eta').then(res => setEta(res.data)).catch(err => console.error('ETA:', err))
    axios.get('/api/cotizacion').then(res => setCotizacion(res.data)).catch(err => console.error('Cotización:', err))
  }, [])

  // Solo se muestran en el menú las categorías (y subcategorías) que tienen al menos
  // un producto cargado, en cualquier nivel de profundidad.
  const arbolConProductos = useMemo(() => {
    const idsConProductos = new Set(resultado?.categoriaIds || [])
    const podar = (nodos) => nodos
      .map(n => {
        const hijos = n.hijos?.length ? podar(n.hijos) : []
        const esHojaConProductos = !n.hijos?.length && idsConProductos.has(n.id)
        return (hijos.length > 0 || esHojaConProductos) ? { ...n, hijos } : null
      })
      .filter(Boolean)
    return podar(arbol)
  }, [arbol, resultado?.categoriaIds])

  const { padreDe } = useMemo(() => indexarArbol(arbolConProductos), [arbolConProductos])

  // Al restaurar una categoría desde la URL (o al seleccionarla), expande su rama para que
  // la selección quede visible en el árbol lateral. Solo agrega; nunca colapsa lo que abrió el usuario.
  useEffect(() => {
    if (!categoriaId) return
    const ancestros = []
    let cur = padreDe[categoriaId]
    while (cur) { ancestros.push(cur); cur = padreDe[cur] }
    if (ancestros.length) setExpandidos(prev => new Set([...prev, ...ancestros]))
  }, [categoriaId, padreDe])

  const toggleExpandir = (id) => setExpandidos(prev => {
    const next = new Set(prev)
    if (next.has(id)) next.delete(id); else next.add(id)
    return next
  })
  const seleccionarCategoria = (id) => {
    setCategoriaId(prev => prev === id ? '' : id)
    setAtributos({})   // los filtros por características son de cada categoría
    setMenuAbierto(false)   // en mobile, elegir una subcategoría cierra el drawer solo
  }

  const marcas = resultado?.marcas || []
  // Rango del catálogo, pasado a pesos para mostrarlo (el backend lo informa en USD).
  const tasaRango = Number(cotizacion?.valor)
  const rangoPrecios = resultado?.precioMinUsd != null && tasaRango
    ? { min: Math.floor(Number(resultado.precioMinUsd) * tasaRango), max: Math.ceil(Number(resultado.precioMaxUsd) * tasaRango) }
    : null
  const totalCatalogo = resultado?.totalCatalogo ?? 0
  const totalFiltrados = resultado?.total ?? 0
  const visibles = resultado?.items || []
  const costosAdmin = useCostosAdmin(visibles.map(p => p.id))
  // La página que el servidor efectivamente devolvió (ajusta una fuera de rango a la última).
  const paginaActual = resultado?.pagina ?? pagina
  const totalPaginas = resultado?.totalPaginas ?? 1
  const desde = (paginaActual - 1) * POR_PAGINA

  const irAPagina = (n) => {
    setPagina(Math.min(Math.max(1, n), totalPaginas))
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  const limpiarTodo = () => {
    setCategoriaId(''); setMarca(''); setBusqueda(''); setOrden(ORDEN_POR_DEFECTO); setPrecioMin(PRECIO_MINIMO_PREDETERMINADO_USD); setPrecioMax(''); setAtributos({})
  }
  const hayFiltros = Object.keys(atributos).length > 0 || categoriaId || marca || busqueda || orden !== ORDEN_POR_DEFECTO || precioMin !== PRECIO_MINIMO_PREDETERMINADO_USD || precioMax

  if (cargando) return (<div><h1>Catálogo</h1><div className="card"><p>Cargando productos...</p></div></div>)
  if (error && !resultado) return (<div><h1>Catálogo</h1><div className="card" style={{ color: 'var(--color-danger)' }}>{error}</div></div>)
  if (totalCatalogo === 0) return (<div><h1>Catálogo</h1><div className="card"><p>Todavía no hay productos cargados.</p></div></div>)

  const inputFiltro = {
    padding: '9px 12px', fontSize: '14px', border: '1px solid var(--color-border)',
    borderRadius: '2px', color: 'var(--color-text)', background: 'var(--color-surface-2)'
  }

  return (
    <div className="catalog-page">
      <header className="catalog-hero">
        <h1>Productos</h1>
        <p>Primeras marcas y atención personalizada para comprar con tranquilidad.</p>
      </header>

      <div className="catalog-avisos">
        {eta?.fechaEntrega && (
          <p className="catalog-aviso">
            <IconArrowUpRight />
            <span>Comprando hoy, tu pedido llega aprox. el <strong>{formatFechaLarga(eta.fechaEntrega)}</strong> ({eta.diasHabiles} días hábiles).</span>
          </p>
        )}
        <p className="catalog-aviso" role="note">
          <IconBanknote />
          <span>{textoMinimo(cotizacion?.valor)}</span>
        </p>
      </div>

      {/* Botón hamburguesa: solo visible en mobile (ver CSS) */}
      <button className="catalogo-menu-toggle" onClick={() => setMenuAbierto(true)} aria-label="Abrir categorías">
        <IconMenu /> Categorías
      </button>

      {menuAbierto && <div className="catalogo-sidebar-backdrop" onClick={() => setMenuAbierto(false)} />}

      <div className="catalogo-layout">
        {/* Sidebar de categorías (drawer deslizable en mobile, panel fijo en desktop) */}
        <aside className={`catalogo-sidebar${menuAbierto ? ' abierto' : ''}`}>
          <div className="catalogo-sidebar-header">
            <span><IconGrid /> Categorías</span>
            <button className="catalogo-sidebar-cerrar" onClick={() => setMenuAbierto(false)} aria-label="Cerrar"><IconX /></button>
          </div>
          <div style={{ marginTop: '10px' }}>
            <button
              onClick={() => { setCategoriaId(''); setAtributos({}); setMenuAbierto(false) }}
              style={{
                background: 'none', border: 'none', cursor: 'pointer', textAlign: 'left', padding: '5px 0',
                fontSize: '14px', fontWeight: categoriaId === '' ? 700 : 600,
                color: categoriaId === '' ? 'var(--color-accent)' : 'var(--color-text)'
              }}
            >
              Todas
            </button>
            {arbolConProductos.map(seccion => (
              <NodoCategoria
                key={seccion.id} nodo={seccion} nivel={0}
                seleccionado={categoriaId} onSeleccionar={seleccionarCategoria}
                expandidos={expandidos} toggleExpandir={toggleExpandir}
              />
            ))}
          </div>
        </aside>

        <div>
          {/* Barra de filtros */}
          <div className="card catalog-filter-panel" style={{ marginBottom: '18px' }}>
            {/* La lupa va superpuesta: dentro del placeholder solo entra texto, no un SVG. */}
            <div style={{ position: 'relative', marginBottom: '16px' }}>
              <IconSearchLine size="16px" style={{ position: 'absolute', left: '12px', top: '50%', transform: 'translateY(-50%)', color: 'var(--color-text-muted)', pointerEvents: 'none' }} />
              <input
                type="text"
                value={busqueda}
                onChange={(e) => setBusqueda(e.target.value)}
                placeholder="Buscar por marca, modelo o características..."
                aria-label="Buscar productos"
                style={{ ...inputFiltro, width: '100%', paddingLeft: '36px' }}
              />
            </div>

            {marcas.length > 1 && (
              <div style={{ marginBottom: '14px' }}>
                <div style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginBottom: '6px', fontWeight: 600 }}>Marca</div>
                <MarcaDropdown marca={marca} marcas={marcas} onChange={setMarca} />
              </div>
            )}

            <FiltrosAtributos filtros={resultado?.filtros} onToggle={toggleAtributo} onLimpiar={() => setAtributos({})} />

            {/* Orden + rango de precio */}
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: '14px', alignItems: 'flex-end', borderTop: '1px solid var(--color-border)', paddingTop: '14px' }}>
              <div>
                <div style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginBottom: '6px', fontWeight: 600 }}>Ordenar por</div>
                <select value={orden} onChange={e => setOrden(e.target.value)} style={inputFiltro}>
                  <option value="relevancia">Relevancia</option>
                  <option value="precio-asc">Precio: menor a mayor</option>
                  <option value="precio-desc">Precio: mayor a menor</option>
                </select>
              </div>
              <div>
                <div style={{ fontSize: '12px', color: 'var(--color-text-muted)', marginBottom: '6px', fontWeight: 600 }}>
                  Precio en pesos
                </div>
                <div style={{ display: 'flex', gap: '8px', alignItems: 'center' }}>
                  <input type="number" value={precioMin} onChange={e => setPrecioMin(e.target.value)} placeholder={rangoPrecios ? `${rangoPrecios.min}` : 'Mín'} style={{ ...inputFiltro, width: '120px' }} />
                  <span style={{ color: 'var(--color-text-muted)' }}>—</span>
                  <input type="number" value={precioMax} onChange={e => setPrecioMax(e.target.value)} placeholder={rangoPrecios ? `${rangoPrecios.max}` : 'Máx'} style={{ ...inputFiltro, width: '120px' }} />
                </div>
              </div>
              {hayFiltros && (
                <button onClick={limpiarTodo} className="btn btn-secondary" style={{ padding: '9px 14px', fontSize: '13px' }}>
                  Limpiar filtros
                </button>
              )}
            </div>
          </div>

          <p style={{ color: 'var(--color-text-muted)', marginBottom: '4px', fontSize: '14px' }}>
            {totalFiltrados === 0
              ? <>Sin resultados de {totalCatalogo} producto(s)</>
              : <>Mostrando <strong>{desde + 1}–{desde + visibles.length}</strong> de {totalFiltrados}
                  {totalFiltrados !== totalCatalogo && <> (filtrados de {totalCatalogo})</>}</>}
          </p>
          <p style={{ color: 'var(--color-text-muted)', fontSize: '12px', marginBottom: '22px' }}>
            Las fotos son de referencia: si un detalle te importa, <a href={`https://wa.me/${WHATSAPP_NUMBER}`} target="_blank" rel="noreferrer" style={{ color: 'var(--color-accent)' }}>consultanos</a>.
          </p>

          {error && <div className="card" style={{ color: 'var(--color-danger)' }}>{error}</div>}
          {totalFiltrados === 0 ? (
            <div className="card"><p>No hay productos que coincidan con los filtros.</p></div>
          ) : (
            <div className="catalog-product-grid" aria-busy={actualizando} style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(min(260px, 100%), 1fr))', gap: '20px', opacity: actualizando ? 0.55 : 1, transition: 'opacity .15s' }}>
              {visibles.map(p => (
                // El botón del admin va FUERA del Link: un enlace dentro de otro no es HTML válido.
                <div key={p.id} className="producto-card-wrap">
                <EditarComoAdmin productoId={p.id} />
                <Link to={`/producto/${p.id}`} className="producto-card">
                  {/* Tile blanco a propósito: las fotos de los mayoristas vienen recortadas sobre
                      blanco o en PNG transparente, y sobre el fondo oscuro un producto negro
                      desaparecería. */}
                  {p.imagenUrl ? (
                    <div className="catalog-product-image-frame">
                      <img
                        src={p.imagenUrl}
                        alt={`${p.marca} ${p.modelo}`}
                        className="catalog-product-image"
                        loading="lazy"
                        onError={(e) => { e.currentTarget.style.visibility = 'hidden' }}
                      />
                    </div>
                  ) : (
                    <div className="catalog-product-image-frame" style={{ background: 'var(--color-surface-2)', color: 'var(--color-text-muted)', fontSize: '13px' }}>Sin imagen</div>
                  )}
                  {p.categoria && <span className="chip-categoria" style={{ marginBottom: '8px' }}>{p.categoria}</span>}
                  <h3 className="card-nombre" style={{ margin: '8px 0 4px', fontSize: '16px' }}>{p.marca} {p.modelo}</h3>
                  {p.sku && <p className="card-sku" style={{ margin: '0 0 12px', fontSize: '11px', color: 'var(--color-text-muted)' }}>Cód. {p.sku}</p>}
                  <CostoAdmin costo={costosAdmin[p.id]} />

                  {p.variantes.map(v => (
                    <div key={v.id} className="card-variante" style={{ borderTop: '1px solid var(--color-border)', paddingTop: '10px', marginTop: '10px' }}>
                      {v.especificaciones && (
                        <p className="card-specs" style={{ fontSize: '13px', color: 'var(--color-text-muted)', marginBottom: '6px' }}>{v.especificaciones}</p>
                      )}
                      <PaymentPrices precio={v.precioArs} usdPrice={v.precioUsd} ivaIncluido={p.ivaIncluido} compact />
                    </div>
                  ))}

                  <div className="card-pie" style={{ marginTop: 'auto', paddingTop: '12px' }}>
                    {p.enLocal
                      ? <p style={{ fontSize: '11px', color: 'var(--color-price)', fontWeight: 700 }}>● En stock en el local · retiralo hoy</p>
                      : textoDemora(p)
                      ? <p style={{ fontSize: '11px', color: 'var(--color-warning)', fontWeight: 600 }}>● Entrega en {textoDemora(p)}</p>
                      : <p style={{ fontSize: '11px', color: 'var(--color-price)' }}>● Stock sujeto a disponibilidad</p>}
                    {p.ultimaActualizacion && (
                      <p className="card-actualizado" style={{ fontSize: '11px', color: 'var(--color-text-muted)', marginTop: '2px' }}>
                        Actualizado: {formatFecha(p.ultimaActualizacion)}
                      </p>
                    )}

                    {/* Con una sola variante se agrega desde acá; con varias hay que elegir cuál,
                        así que la card lleva al detalle en vez de meter una al azar.
                        preventDefault: el botón vive dentro del <Link> de la card. */}
                    {p.variantes.length === 1 ? (
                      <button
                        type="button"
                        onClick={(e) => {
                          e.preventDefault()
                          e.stopPropagation()
                          agregar(p, p.variantes[0])
                          setAgregado(p.id)
                        }}
                        style={{
                          width: '100%', marginTop: '12px', padding: '10px', borderRadius: '2px',
                          border: agregado === p.id ? '1px solid var(--color-accion)' : 'none',
                          background: agregado === p.id ? 'var(--color-accion-tint)' : 'var(--color-accion)',
                          color: agregado === p.id ? 'var(--color-accion)' : 'var(--color-sobre-accion)',
                          fontSize: '14px', fontWeight: 600, cursor: 'pointer'
                        }}
                      >
                        {agregado === p.id ? <><IconCheck /> <span className="card-btn-largo">En el carrito</span><span className="card-btn-corto">Listo</span></> : <><IconCart /> <span className="card-btn-largo">Agregar al carrito</span><span className="card-btn-corto">Agregar</span></>}
                      </button>
                    ) : (
                      <div
                        style={{
                          width: '100%', marginTop: '12px', padding: '10px', borderRadius: '2px',
                          border: '1px solid var(--color-border)', background: 'transparent',
                          color: 'var(--color-accent)', fontSize: '14px', fontWeight: 600, textAlign: 'center'
                        }}
                      >
                        Ver {p.variantes.length} opciones →
                      </div>
                    )}
                  </div>
                </Link>
                </div>
              ))}
            </div>
          )}

          {totalPaginas > 1 && (
            <nav
              aria-label="Paginación del catálogo"
              style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '8px', flexWrap: 'wrap', marginTop: '28px' }}
            >
              <button
                type="button"
                onClick={() => irAPagina(paginaActual - 1)}
                disabled={paginaActual === 1}
                style={botonPagina(false, paginaActual === 1)}
              >
                ← Anterior
              </button>

              {paginasVisibles(paginaActual, totalPaginas).map((n, i) => (
                n === '…' ? (
                  <span key={`sep-${i}`} style={{ color: 'var(--color-text-muted)', padding: '0 4px' }}>…</span>
                ) : (
                  <button
                    key={n}
                    type="button"
                    onClick={() => irAPagina(n)}
                    aria-current={n === paginaActual ? 'page' : undefined}
                    style={botonPagina(n === paginaActual, false)}
                  >
                    {n}
                  </button>
                )
              ))}

              <button
                type="button"
                onClick={() => irAPagina(paginaActual + 1)}
                disabled={paginaActual === totalPaginas}
                style={botonPagina(false, paginaActual === totalPaginas)}
              >
                Siguiente →
              </button>
            </nav>
          )}
        </div>
      </div>
    </div>
  )
}

export default CatalogPage
