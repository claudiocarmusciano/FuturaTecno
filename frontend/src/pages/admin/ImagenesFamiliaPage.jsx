import { useState, useEffect, useCallback } from 'react'
import axios from 'axios'
import { Link } from 'react-router-dom'
import { IconRefresh, IconSearchLine } from '../../components/icons'

/**
 * Admin → Imágenes → Por familia (2026-12-02). Los productos sin foto agrupados por marca + línea
 * comercial (FamiliaFoto.java): una foto por familia se aplica a todos y queda guardada para las
 * altas futuras. Se puede unir dos familias que el sistema separó y sacar un producto mal agrupado.
 */
export default function ImagenesFamiliaPage() {
  const [datos, setDatos] = useState(null)
  const [cargando, setCargando] = useState(true)
  const [error, setError] = useState('')
  const [mensaje, setMensaje] = useState('')
  const [busqueda, setBusqueda] = useState('')
  const [urls, setUrls] = useState({})          // id de grupo → URL escrita
  const [abiertos, setAbiertos] = useState({})  // id de grupo → lista de productos visible
  const [uniendo, setUniendo] = useState({})    // id de grupo → clave destino elegida
  const [ocupado, setOcupado] = useState(null)
  const [rotas, setRotas] = useState({})        // URL → la vista previa no cargó

  const cargar = useCallback(() => {
    setCargando(true)
    setError('')
    axios.get('/api/admin/familias-foto')
      .then(res => setDatos(res.data))
      .catch(e => setError('No se pudo cargar el listado: ' + (e.response?.data?.error || e.message)))
      .finally(() => setCargando(false))
  }, [])
  useEffect(() => { cargar() }, [cargar])

  const idGrupo = (g) => `${g.clave}|${g.color}`
  const normalizar = (t) => (t || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '')
  const palabras = normalizar(busqueda).split(/\s+/).filter(Boolean)
  const grupos = (datos?.grupos || []).filter(g => {
    if (!palabras.length) return true
    const texto = normalizar(`${g.nombre} ${g.color} ${g.categoria || ''} ${g.productos.map(p => p.modelo).join(' ')}`)
    return palabras.every(p => texto.includes(p))
  })

  const aplicar = async (g, url) => {
    if (!url?.trim()) return
    setOcupado(idGrupo(g))
    setMensaje('')
    try {
      const res = await axios.post('/api/admin/familias-foto/asignar', { clave: g.clave, color: g.color, url: url.trim() })
      setMensaje(`${g.nombre}${g.color ? ` (${g.color})` : ''}: ${res.data?.mensaje || 'foto aplicada.'}`)
      setUrls(u => ({ ...u, [idGrupo(g)]: '' }))
      cargar()
    } catch (e) {
      setMensaje('No se pudo aplicar la foto: ' + (e.response?.data?.error || e.message))
    } finally { setOcupado(null) }
  }

  const unir = async (g) => {
    const destino = uniendo[idGrupo(g)]
    if (!destino) return
    const otro = datos.grupos.find(x => x.clave === destino)
    if (!window.confirm(`¿Unir "${g.nombre}" con "${otro?.nombre || destino}"? Desde ahora comparten foto.`)) return
    setOcupado(idGrupo(g))
    try {
      await axios.post('/api/admin/familias-foto/unir', { origen: g.clave, destino })
      setMensaje(`"${g.nombre}" quedó unida a "${otro?.nombre || destino}".`)
      cargar()
    } catch (e) {
      setMensaje('No se pudieron unir: ' + (e.response?.data?.error || e.message))
    } finally { setOcupado(null) }
  }

  const excluir = async (p) => {
    if (!window.confirm(`¿Sacar "${p.modelo}" de su familia? No va a recibir la foto de la familia.`)) return
    try {
      await axios.post(`/api/admin/familias-foto/excluir/${p.id}`)
      cargar()
    } catch (e) {
      setMensaje('No se pudo sacar: ' + (e.response?.data?.error || e.message))
    }
  }

  const marcaDe = (clave) => clave.split('|')[1]

  return (
    <div>
      <h1>Imágenes por familia</h1>
      <p style={{ color: 'var(--color-text-muted)', marginTop: 0 }}>
        Los productos sin foto agrupados por marca y modelo, sin tener en cuenta procesador, disco, memoria, pantalla ni conectividad
        (en monitores y TV el tamaño sí cuenta). Cargás una foto y se aplica a todos los de la familia; queda guardada para los que entren después.
        Si el producto dice un color, la familia es por color. <Link to="/admin/imagenes">Volver a Imágenes</Link>
      </p>

      <div className="card">
        {cargando && !datos ? <p>Cargando…</p> : datos && (
          <p style={{ margin: '0 0 10px' }}>
            <strong>{datos.totalSinFoto}</strong> productos sin foto · <strong>{datos.grupos.length}</strong> familias
            {datos.sinFamilia > 0 && <> · {datos.sinFamilia} sin familia reconocible (cargalos de a uno en <Link to="/admin/imagenes">Imágenes</Link>)</>}
          </p>
        )}
        <div style={{ display: 'flex', gap: '10px', flexWrap: 'wrap' }}>
          <input type="search" value={busqueda} onChange={e => setBusqueda(e.target.value)} placeholder="Buscar familia, marca o modelo"
            style={{ flex: '1 1 260px' }} />
          <button type="button" className="btn btn-secondary" onClick={cargar} disabled={cargando}><IconRefresh /> Actualizar</button>
        </div>
        {error && <p style={{ color: 'var(--color-danger)', marginBottom: 0 }}>{error}</p>}
        {mensaje && <p style={{ marginBottom: 0 }}>{mensaje}</p>}
      </div>

      {datos && grupos.length === 0 && !cargando && <div className="card"><p style={{ margin: 0 }}>No hay familias sin foto{busqueda ? ' con esa búsqueda' : ''}.</p></div>}

      {grupos.map(g => {
        const id = idGrupo(g)
        const url = urls[id] || ''
        const mismasMarca = datos.grupos.filter(x => x.clave !== g.clave && marcaDe(x.clave) === marcaDe(g.clave))
          .filter((x, i, arr) => arr.findIndex(y => y.clave === x.clave) === i)
        const google = `https://www.google.com/search?tbm=isch&q=${encodeURIComponent(`${g.nombre.replace(' · ', ' ')} ${g.color || ''}`.trim())}`
        return (
          <div className="card" key={id}>
            <div style={{ display: 'flex', justifyContent: 'space-between', gap: '12px', flexWrap: 'wrap', alignItems: 'baseline' }}>
              <h2 style={{ fontSize: '17px', margin: 0 }}>
                {g.nombre}{g.color && <span style={{ fontWeight: 400, color: 'var(--color-text-muted)' }}> · color {g.color}</span>}
              </h2>
              <span style={{ fontSize: '13px', color: 'var(--color-text-muted)' }}>{g.categoria || 'Sin categoría'} · {g.cantidad} sin foto</span>
            </div>

            {(g.fotoGuardada || g.sugerencias.length > 0) && (
              <div style={{ margin: '12px 0 4px' }}>
                <div style={{ fontSize: '13px', color: 'var(--color-text-muted)', marginBottom: '6px' }}>
                  {g.fotoGuardada ? 'Foto guardada de la familia y fotos de productos parecidos:' : 'Fotos de productos de la misma familia que ya tienen:'}
                </div>
                <div style={{ display: 'flex', gap: '10px', flexWrap: 'wrap' }}>
                  {[g.fotoGuardada, ...g.sugerencias].filter(Boolean).filter((u, i, a) => a.indexOf(u) === i).map(u => (
                    <div key={u} style={{ border: '1px solid var(--color-border)', padding: '6px', width: '130px', textAlign: 'center' }}>
                      {rotas[u] ? <div style={{ height: '90px', fontSize: '12px', color: 'var(--color-danger)' }}>No carga</div>
                        : <img src={u} alt="" loading="lazy" onError={() => setRotas(r => ({ ...r, [u]: true }))}
                            style={{ width: '100%', height: '90px', objectFit: 'contain' }} />}
                      <button type="button" className="btn-accion" style={{ marginTop: '6px', width: '100%' }}
                        disabled={ocupado === id || rotas[u]} onClick={() => aplicar(g, u)}>Usar esta</button>
                    </div>
                  ))}
                </div>
              </div>
            )}

            <div style={{ display: 'flex', gap: '8px', flexWrap: 'wrap', alignItems: 'center', marginTop: '12px' }}>
              <input type="url" value={url} onChange={e => setUrls(x => ({ ...x, [id]: e.target.value }))}
                placeholder="Pegá la dirección de la foto (https://…)" style={{ flex: '1 1 280px' }} />
              <a className="btn btn-secondary" href={google} target="_blank" rel="noreferrer"><IconSearchLine /> Buscar en Google</a>
              <button type="button" className="btn btn-primary" disabled={!url.trim() || ocupado === id} onClick={() => aplicar(g, url)}>
                {ocupado === id ? 'Aplicando…' : `Aplicar a ${g.cantidad}`}
              </button>
            </div>
            {url.trim() && (
              <div style={{ marginTop: '8px' }}>
                {rotas[url] ? <span style={{ fontSize: '13px', color: 'var(--color-danger)' }}>Esa dirección no muestra una imagen.</span>
                  : <img src={url} alt="Vista previa" onError={() => setRotas(r => ({ ...r, [url]: true }))}
                      style={{ height: '110px', objectFit: 'contain', border: '1px solid var(--color-border)' }} />}
              </div>
            )}

            <div style={{ display: 'flex', gap: '8px', flexWrap: 'wrap', alignItems: 'center', marginTop: '12px', fontSize: '14px' }}>
              <button type="button" className="btn-accion" onClick={() => setAbiertos(a => ({ ...a, [id]: !a[id] }))}>
                {abiertos[id] ? 'Ocultar productos' : `Ver los ${g.cantidad} productos`}
              </button>
              {mismasMarca.length > 0 && <>
                <select value={uniendo[id] || ''} onChange={e => setUniendo(u => ({ ...u, [id]: e.target.value }))} aria-label="Unir con otra familia"
                  style={{ maxWidth: '280px' }}>
                  <option value="">Unir con otra familia…</option>
                  {mismasMarca.map(x => <option key={x.clave} value={x.clave}>{x.nombre}</option>)}
                </select>
                <button type="button" className="btn-accion" disabled={!uniendo[id] || ocupado === id} onClick={() => unir(g)}>Unir</button>
              </>}
            </div>
            {abiertos[id] && (
              <ul style={{ margin: '10px 0 0', paddingLeft: '18px', fontSize: '14px' }}>
                {g.productos.map(p => (
                  <li key={p.id} style={{ marginBottom: '4px' }}>
                    <Link to={`/admin/productos?editar=${p.id}`}>{p.modelo}</Link>{' '}
                    <button type="button" className="btn-accion danger" style={{ marginLeft: '6px' }} onClick={() => excluir(p)}>Sacar de la familia</button>
                  </li>
                ))}
              </ul>
            )}
          </div>
        )
      })}
    </div>
  )
}
