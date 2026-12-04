import { useState, useEffect, useCallback } from 'react'
import axios from 'axios'
import { IconRefresh } from '../../components/icons'

/**
 * Admin → Stock del local (V54, 2026-12-04). Lo que hay en el local físico: lo carga y edita solo el
 * admin, ninguna lista de proveedor ni Depurar lo toca. Precio = costo USD + margen. Si se basa en un
 * producto de un mayorista, lo reemplaza en la tienda mientras haya stock. Retiro solo en el local.
 */
const VACIO = { marca: '', modelo: '', categoriaId: '', imagenUrl: '', especificaciones: '', costoUsd: '', margenPorcentaje: '', stock: '1', reemplazaProductoId: null, reemplaza: '' }

const usd = (n) => n == null ? '—' : `US$ ${Number(n).toLocaleString('es-AR', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
const ars = (n) => n == null ? '—' : `$ ${Number(n).toLocaleString('es-AR', { maximumFractionDigits: 0 })}`

export default function StockLocalPage() {
  const [datos, setDatos] = useState(null)
  const [cargando, setCargando] = useState(true)
  const [mensaje, setMensaje] = useState('')
  const [error, setError] = useState('')
  const [arbol, setArbol] = useState([])
  const [form, setForm] = useState(null)        // null = cerrado; con id = edición
  const [guardando, setGuardando] = useState(false)
  const [busquedaBase, setBusquedaBase] = useState('')
  const [resultadosBase, setResultadosBase] = useState([])
  const [filtro, setFiltro] = useState('')

  const cargar = useCallback(() => {
    setCargando(true)
    axios.get('/api/admin/stock-local')
      .then(res => setDatos(res.data))
      .catch(e => setError('No se pudo cargar: ' + (e.response?.data?.error || e.message)))
      .finally(() => setCargando(false))
  }, [])
  useEffect(() => { cargar() }, [cargar])
  useEffect(() => { axios.get('/api/categorias').then(res => setArbol(res.data)).catch(() => {}) }, [])

  const hojas = arbol.flatMap(r => (r.hijos || []).length
    ? [{ grupo: r.nombre, opciones: r.hijos.map(h => ({ id: h.id, nombre: h.nombre })) }]
    : [{ grupo: null, opciones: [{ id: r.id, nombre: r.nombre }] }])

  const buscarBase = async (e) => {
    e?.preventDefault()
    if (!busquedaBase.trim()) return
    try {
      const res = await axios.get('/api/admin/stock-local/buscar-base', { params: { q: busquedaBase } })
      setResultadosBase(res.data)
      if (!res.data.length) setMensaje('No encontré productos de proveedores con esa búsqueda.')
    } catch (e) { setMensaje('No se pudo buscar: ' + (e.response?.data?.error || e.message)) }
  }

  const usarBase = (b) => {
    setForm({
      ...VACIO, marca: b.marca || '', modelo: b.modelo || '', categoriaId: b.categoriaId || '', imagenUrl: b.imagenUrl || '',
      especificaciones: b.especificaciones || '', costoUsd: b.costoUsd ?? '', reemplazaProductoId: b.id,
      reemplaza: `${b.marca} ${b.modelo}${b.proveedor ? ` (${b.proveedor})` : ''}`
    })
    setResultadosBase([])
    setBusquedaBase('')
  }

  const editar = (p) => setForm({
    id: p.id, marca: p.marca || '', modelo: p.modelo || '', categoriaId: p.categoriaId || '', imagenUrl: p.imagenUrl || '',
    especificaciones: p.especificaciones || '', costoUsd: p.costoUsd ?? '', margenPorcentaje: p.margenPorcentaje ?? '',
    stock: String(p.stock ?? 0), reemplazaProductoId: p.reemplazaProductoId || null, reemplaza: p.reemplaza || ''
  })

  const margenEfectivo = form?.margenPorcentaje !== '' && form?.margenPorcentaje != null ? Number(form.margenPorcentaje) : Number(datos?.margenProveedor ?? 0)
  const precioEstimado = form && Number(form.costoUsd) > 0 ? Number(form.costoUsd) * (1 + margenEfectivo / 100) : null

  const guardar = async (e) => {
    e.preventDefault()
    setGuardando(true)
    setMensaje('')
    const cuerpo = {
      marca: form.marca, modelo: form.modelo, categoriaId: form.categoriaId ? Number(form.categoriaId) : null,
      imagenUrl: form.imagenUrl ?? '', especificaciones: form.especificaciones ?? '',
      costoUsd: form.costoUsd === '' ? null : Number(form.costoUsd),
      margenPorcentaje: form.margenPorcentaje === '' ? null : Number(form.margenPorcentaje),
      stock: form.stock === '' ? null : Number(form.stock)
    }
    try {
      if (form.id) await axios.put(`/api/admin/stock-local/${form.id}`, cuerpo)
      else await axios.post('/api/admin/stock-local', { ...cuerpo, reemplazaProductoId: form.reemplazaProductoId })
      setMensaje(form.id ? 'Cambios guardados.' : `"${form.marca} ${form.modelo}" agregado al stock del local.`)
      setForm(null)
      cargar()
    } catch (e) {
      setMensaje('No se pudo guardar: ' + (e.response?.data?.error || e.message))
    } finally { setGuardando(false) }
  }

  const mover = async (p, delta) => {
    try {
      const res = await axios.post(`/api/admin/stock-local/${p.id}/stock`, { delta })
      setDatos(d => ({ ...d, productos: d.productos.map(x => x.id === p.id ? { ...x, stock: res.data.stock } : x) }))
    } catch (e) { setMensaje('No se pudo cambiar el stock: ' + (e.response?.data?.error || e.message)) }
  }

  const dejarDeReemplazar = async (p) => {
    if (!window.confirm(`¿Volver a mostrar también "${p.reemplaza}" en la tienda?`)) return
    try { await axios.post(`/api/admin/stock-local/${p.id}/dejar-de-reemplazar`); cargar() }
    catch (e) { setMensaje('No se pudo: ' + (e.response?.data?.error || e.message)) }
  }

  const baja = async (p) => {
    if (!window.confirm(`¿Dar de baja "${p.marca} ${p.modelo}" del stock del local?`)) return
    try { await axios.delete(`/api/admin/stock-local/${p.id}`); setMensaje('Producto dado de baja.'); cargar() }
    catch (e) { setMensaje('No se pudo dar de baja: ' + (e.response?.data?.error || e.message)) }
  }

  const campo = (k) => ({ value: form[k] ?? '', onChange: e => setForm(f => ({ ...f, [k]: e.target.value })) })
  const palabras = filtro.toLowerCase().split(/\s+/).filter(Boolean)
  const productos = (datos?.productos || []).filter(p => palabras.every(w => `${p.marca} ${p.modelo}`.toLowerCase().includes(w)))
  const conStock = (datos?.productos || []).filter(p => p.stock > 0).length

  return (
    <div>
      <h1>Stock del local</h1>
      <p style={{ color: 'var(--color-text-muted)', marginTop: 0 }}>
        Lo que tenés en el local. Solo lo editás vos: las listas de proveedores y Depurar catálogo no lo tocan.
        Precio = costo en dólares + margen (si lo dejás vacío, usa el {datos?.margenProveedor ?? '…'}% del local).
        Se vende con retiro en el local, y cada pedido descuenta el stock. Si lo basás en un producto de un proveedor, ese deja de mostrarse mientras tengas stock.
      </p>

      <div className="card">
        <h2 style={{ fontSize: '17px', marginTop: 0 }}>Agregar producto</h2>
        <form onSubmit={buscarBase} style={{ display: 'flex', gap: '8px', flexWrap: 'wrap' }}>
          <input type="search" value={busquedaBase} onChange={e => setBusquedaBase(e.target.value)}
            placeholder="Buscar en los productos de proveedores para copiar datos y foto"
            style={{ flex: '1 1 300px', borderRadius: '12px', fontSize: '17px', padding: '10px 14px' }} />
          <button type="submit" className="btn btn-secondary">Buscar</button>
          <button type="button" className="btn btn-primary" onClick={() => { setForm({ ...VACIO }); setResultadosBase([]) }}>Cargar desde cero</button>
        </form>
        {resultadosBase.length > 0 && (
          <div style={{ overflowX: "auto", marginTop: "10px" }}>
            <table className="table">
              <thead><tr><th></th><th>Producto</th><th>Proveedor</th><th>Costo</th><th></th></tr></thead>
              <tbody>
                {resultadosBase.map(b => (
                  <tr key={b.id}>
                    <td>{b.imagenUrl && <img src={b.imagenUrl} alt="" style={{ width: '44px', height: '44px', objectFit: 'contain' }} />}</td>
                    <td>{b.marca} {b.modelo}</td>
                    <td>{b.proveedor}</td>
                    <td>{usd(b.costoUsd)}</td>
                    <td><button type="button" className="btn-accion" onClick={() => usarBase(b)}>Usar como base</button></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {mensaje && <p style={{ marginBottom: 0 }}>{mensaje}</p>}
        {error && <p style={{ color: 'var(--color-danger)', marginBottom: 0 }}>{error}</p>}
      </div>

      {form && (
        <form className="card" onSubmit={guardar}>
          <h2 style={{ fontSize: '17px', marginTop: 0 }}>{form.id ? 'Editar producto del local' : 'Nuevo producto del local'}</h2>
          {form.reemplaza && <p style={{ marginTop: 0, fontSize: '14px' }}>Reemplaza en la tienda a: <strong>{form.reemplaza}</strong></p>}
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: '12px' }}>
            <label>Marca<input required {...campo('marca')} /></label>
            <label>Modelo<input required {...campo('modelo')} /></label>
            <label>Categoría
              <select {...campo('categoriaId')}>
                <option value="">Sin categoría</option>
                {hojas.map((g, i) => g.grupo
                  ? <optgroup key={`g${i}`} label={g.grupo}>{g.opciones.map(o => <option key={o.id} value={o.id}>{o.nombre}</option>)}</optgroup>
                  : g.opciones.map(o => <option key={o.id} value={o.id}>{o.nombre}</option>))}
              </select>
            </label>
            <label>Costo (US$)<input required type="number" min="0.01" step="0.01" {...campo('costoUsd')} /></label>
            <label>Margen (%)<input type="number" min="0" max="500" step="0.1" placeholder={`${datos?.margenProveedor ?? 15} (del local)`} {...campo('margenPorcentaje')} /></label>
            <label>Stock (unidades)<input required type="number" min="0" step="1" {...campo('stock')} /></label>
          </div>
          <label style={{ display: 'block', marginTop: '12px' }}>Foto (dirección https://…)<input type="url" {...campo('imagenUrl')} /></label>
          {form.imagenUrl && <img src={form.imagenUrl} alt="Vista previa" style={{ height: '90px', objectFit: 'contain', marginTop: '6px', border: '1px solid var(--color-border)' }} />}
          <label style={{ display: 'block', marginTop: '12px' }}>Descripción / ficha<textarea rows={3} {...campo('especificaciones')} /></label>
          <p style={{ fontSize: '14px' }}>
            Precio de venta: <strong>{precioEstimado ? usd(precioEstimado) : '—'}</strong>
            {precioEstimado && datos?.cotizacion ? <> · {ars(precioEstimado * Number(datos.cotizacion))} sin IVA</> : null}
          </p>
          <div style={{ display: 'flex', gap: '8px' }}>
            <button type="submit" className="btn btn-primary" disabled={guardando}>{guardando ? 'Guardando…' : 'Guardar'}</button>
            <button type="button" className="btn btn-secondary" onClick={() => setForm(null)}>Cancelar</button>
          </div>
        </form>
      )}

      <div className="card">
        <div style={{ display: 'flex', gap: '10px', flexWrap: 'wrap', alignItems: 'center', marginBottom: '10px' }}>
          <strong>{datos ? `${datos.productos.length} productos · ${conStock} con stock` : 'Cargando…'}</strong>
          <input type="search" value={filtro} onChange={e => setFiltro(e.target.value)} placeholder="Filtrar" style={{ flex: '1 1 200px' }} />
          <button type="button" className="btn btn-secondary" onClick={cargar} disabled={cargando}><IconRefresh /> Actualizar</button>
        </div>
        {datos && productos.length === 0 && <p style={{ margin: 0 }}>Todavía no cargaste productos del local.</p>}
        {productos.length > 0 && (
          <div style={{ overflowX: "auto" }}>
            <table className="table">
              <thead><tr><th></th><th>Producto</th><th>Costo</th><th>Margen</th><th>Precio</th><th>Stock</th><th></th></tr></thead>
              <tbody>
                {productos.map(p => (
                  <tr key={p.id} style={p.stock > 0 ? undefined : { opacity: 0.6 }}>
                    <td>{p.imagenUrl && <img src={p.imagenUrl} alt="" style={{ width: '44px', height: '44px', objectFit: 'contain' }} />}</td>
                    <td>
                      {p.marca} {p.modelo}
                      <div style={{ fontSize: '12px', color: 'var(--color-text-muted)' }}>
                        {p.categoria || 'Sin categoría'}
                        {p.reemplaza && <> · reemplaza a {p.reemplaza} <button type="button" className="btn-accion" style={{ fontSize: '12px' }} onClick={() => dejarDeReemplazar(p)}>dejar de reemplazar</button></>}
                      </div>
                    </td>
                    <td>{usd(p.costoUsd)}</td>
                    <td>{p.margenPorcentaje != null ? `${Number(p.margenPorcentaje)}%` : `${datos.margenProveedor}% (local)`}</td>
                    <td>{usd(p.precioUsd)}<div style={{ fontSize: '12px', color: 'var(--color-text-muted)' }}>{ars(p.precioArs)}</div></td>
                    <td style={{ whiteSpace: 'nowrap' }}>
                      <button type="button" className="btn-accion" aria-label="Restar uno" onClick={() => mover(p, -1)} disabled={!p.stock}>−</button>
                      <strong style={{ margin: '0 8px' }}>{p.stock ?? 0}</strong>
                      <button type="button" className="btn-accion" aria-label="Sumar uno" onClick={() => mover(p, 1)}>+</button>
                      {!p.stock && <div style={{ fontSize: '12px', color: 'var(--color-danger)' }}>Sin stock: no se muestra</div>}
                    </td>
                    <td style={{ whiteSpace: 'nowrap' }}>
                      <button type="button" className="btn-accion" onClick={() => { editar(p); window.scrollTo({ top: 0, behavior: 'smooth' }) }}>Editar</button>{' '}
                      <button type="button" className="btn-accion danger" onClick={() => baja(p)}>Dar de baja</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  )
}
