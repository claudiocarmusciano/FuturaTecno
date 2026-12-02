import { createContext, useContext, useState, useEffect, useCallback } from 'react'
import axios from 'axios'

const AuthContext = createContext(null)

// Aplica (o quita) el token al header de axios para todas las requests.
const aplicarToken = (token) => {
  if (token) {
    axios.defaults.headers.common['Authorization'] = `Bearer ${token}`
  } else {
    delete axios.defaults.headers.common['Authorization']
  }
}

// La sesión (JWT) dura 7 días. Lee el vencimiento del propio token; si no se puede leer, se
// considera vencido para no dejar al usuario con una sesión que el servidor ya rechaza.
const tokenVencido = (token) => {
  try {
    const payload = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')))
    return !payload.exp || payload.exp * 1000 <= Date.now()
  } catch { return true }
}

const tokenGuardado = () => {
  try { return JSON.parse(localStorage.getItem('auth') || 'null')?.token || null } catch { return null }
}

// Sesión vencida: borra la sesión y manda al login con aviso, recordando a qué pantalla volver.
// Va por window.location porque se dispara fuera del router (desde axios).
let redirigiendo = false
const cerrarPorVencimiento = () => {
  if (redirigiendo) return
  redirigiendo = true
  localStorage.removeItem('auth')
  aplicarToken(null)
  const { pathname, search } = window.location
  if (pathname === '/login') { redirigiendo = false; return }
  const volver = encodeURIComponent(pathname + search)
  window.location.assign(`/login?vencida=1&volver=${volver}`)
}

// Si el servidor rechaza una consulta (401/403) y el token guardado ya venció, la causa es la
// sesión vencida: se avisa y se pide ingresar de nuevo en vez de mostrar "Forbidden".
axios.interceptors.response.use(r => r, (err) => {
  const status = err.response?.status
  const token = tokenGuardado()
  if ((status === 401 || status === 403) && token && tokenVencido(token)) cerrarPorVencimiento()
  return Promise.reject(err)
})

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null)
  const [listo, setListo] = useState(false)

  // Al cargar la app, recupera la sesión de localStorage.
  useEffect(() => {
    const guardado = localStorage.getItem('auth')
    if (guardado) {
      try {
        const data = JSON.parse(guardado)
        if (tokenVencido(data.token)) {
          // Volvió con la sesión ya vencida: si estaba en una pantalla que la necesita, al login con aviso.
          const p = window.location.pathname
          if (p.startsWith('/admin') || p.startsWith('/mis-') || p.startsWith('/checkout') || p.startsWith('/pedido/')) {
            cerrarPorVencimiento()
            return
          }
          localStorage.removeItem('auth')
        } else {
          aplicarToken(data.token)
          setUser(data)
        }
      } catch { localStorage.removeItem('auth') }
    }
    setListo(true)
  }, [])

  // Pestaña abierta varios días: revisa cada minuto y, si venció, avisa antes del primer error.
  useEffect(() => {
    if (!user?.token) return
    const id = setInterval(() => { if (tokenVencido(user.token)) cerrarPorVencimiento() }, 60000)
    return () => clearInterval(id)
  }, [user])

  const guardarSesion = useCallback((data) => {
    localStorage.setItem('auth', JSON.stringify(data))
    aplicarToken(data.token)
    setUser(data)
  }, [])

  const login = async (email, password) => {
    const res = await axios.post('/api/auth/login', { email, password })
    guardarSesion(res.data)
    return res.data
  }

  const register = async (email, password, nombre, apellido, celular, fechaNacimiento) => {
    const res = await axios.post('/api/auth/register', { email, password, nombre, apellido, celular, fechaNacimiento })
    guardarSesion(res.data)
    return res.data
  }

  // Login con Google: recibe el ID token (credential) que emite Google Identity Services.
  const loginConGoogle = async (credential) => {
    const res = await axios.post('/api/auth/google', { credential })
    guardarSesion(res.data)
    return res.data
  }

  const logout = () => {
    localStorage.removeItem('auth')
    aplicarToken(null)
    setUser(null)
  }

  const value = {
    user,
    listo,
    isAdmin: user?.rol === 'ADMIN',
    isAuth: !!user,
    login,
    register,
    guardarSesion,
    loginConGoogle,
    logout
  }

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export const useAuth = () => useContext(AuthContext)
