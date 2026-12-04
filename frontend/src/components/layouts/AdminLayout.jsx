import { useState } from 'react'
import { Outlet, Link, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../../auth/AuthContext'
import { IconMenu } from '../icons'
import './AdminLayout.css'

function AdminLayout() {
  const location = useLocation()
  const navigate = useNavigate()
  const { user, logout } = useAuth()
  const [menuAbierto, setMenuAbierto] = useState(false)

  const isActive = (path) => location.pathname === path ? 'active' : ''

  const handleLogout = () => {
    logout()
    navigate('/login')
  }

  const cerrarMenu = () => setMenuAbierto(false)

  return (
    <div className="app-container">
      {/* Barra superior (solo mobile) */}
      <div className="admin-topbar">
        <Link to="/admin" onClick={cerrarMenu}><img src="/marca/tecnopolis-olavarria-logo-sobre-negro.svg" alt="Tecnópolis Olavarría" /></Link>
        <button className="hamburger" onClick={() => setMenuAbierto(true)} aria-label="Abrir menú"><IconMenu /></button>
      </div>

      {menuAbierto && <div className="sidebar-backdrop" onClick={cerrarMenu} />}

      <aside className={`sidebar${menuAbierto ? ' abierto' : ''}`}>
        <Link to="/admin" onClick={cerrarMenu}><img src="/marca/tecnopolis-olavarria-logo-sobre-negro.svg" alt="Tecnópolis Olavarría" className="logo-admin" /></Link>
        <h3>Panel Admin</h3>
        <nav onClick={cerrarMenu}>
          <Link to="/admin" className={`nav-link ${isActive('/admin')}`}>Dashboard</Link>
          <Link to="/admin/pedidos" className={`nav-link ${isActive('/admin/pedidos')}`}>Pedidos</Link>
          <Link to="/admin/proveedores" className={`nav-link ${isActive('/admin/proveedores')}`}>Proveedores</Link>
          <Link to="/admin/importar-elit" className={`nav-link ${isActive('/admin/importar-elit')}`}>Importar de Elit</Link>
          <Link to="/admin/importar-invid" className={`nav-link ${isActive('/admin/importar-invid')}`}>Importar de Invid</Link>
          <Link to="/admin/cargar-json" className={`nav-link ${isActive('/admin/cargar-json')}`}>Cargar por JSON</Link>
          <Link to="/admin/productos" className={`nav-link ${isActive('/admin/productos')}`}>Productos</Link>
          <Link to="/admin/stock-local" className={`nav-link ${isActive("/admin/stock-local")}`}>Stock del local</Link>
          <Link to="/admin/categorias" className={`nav-link ${isActive('/admin/categorias')}`}>Categorías</Link>
          <Link to="/admin/depurar" className={`nav-link ${isActive('/admin/depurar')}`}>Depurar catálogo</Link>
          <Link to="/admin/imagenes" className={`nav-link ${isActive('/admin/imagenes')}`}>Imágenes</Link>
          <Link to="/admin/promociones" className={`nav-link ${isActive('/admin/promociones')}`}>Carrousel</Link>
          <Link to="/admin/usuarios" className={`nav-link ${isActive('/admin/usuarios')}`}>Usuarios</Link>
          <Link to="/admin/presupuestos" className={`nav-link ${isActive('/admin/presupuestos')}`}>Presupuestos</Link>
          <Link to="/catalogo" className="nav-link">Ver Catálogo</Link>
        </nav>

        <div style={{ marginTop: '30px', paddingTop: '16px', borderTop: '1px solid #2c2f38' }}>
          <p style={{ color: '#9a9d92', fontSize: '12px', marginBottom: '10px', wordBreak: 'break-all' }}>{user?.email}</p>
          <button onClick={handleLogout} className="btn btn-secondary" style={{ width: '100%', fontSize: '13px', padding: '9px' }}>
            Cerrar sesión
          </button>
        </div>
      </aside>
      <main className="main-content">
        <Outlet />
      </main>
    </div>
  )
}

export default AdminLayout
