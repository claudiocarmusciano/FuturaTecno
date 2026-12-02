import { useState } from 'react'
import { useNavigate, useLocation, Link } from 'react-router-dom'
import { useAuth } from '../../auth/AuthContext'
import GoogleLoginButton from '../../components/GoogleLoginButton'
import PasswordInput from '../../components/PasswordInput'

function LoginPage() {
  const { login, loginConGoogle } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [cargando, setCargando] = useState(false)
  // Vuelta desde una sesión vencida (AuthContext): aviso y, al ingresar, regreso a esa pantalla.
  const params = new URLSearchParams(location.search)
  const sesionVencida = params.get('vencida') === '1'
  const volverParam = params.get('volver')
  const volver = volverParam && volverParam.startsWith('/') && !volverParam.startsWith('//') ? volverParam : null
  const destino = (data) => location.state?.from || volver || (data.rol === 'ADMIN' ? '/admin' : '/')

  const handleSubmit = async (e) => {
    e.preventDefault()
    setError('')
    setCargando(true)
    try {
      const data = await login(email, password)
      // Si venía de una pantalla que exige sesión (ej. el checkout), vuelve ahí.
      // Si no, admin al panel y usuario común al catálogo.
      navigate(destino(data))
    } catch (err) {
      setError(err.response?.data?.error || 'No se pudo iniciar sesión.')
    } finally {
      setCargando(false)
    }
  }

  const handleGoogle = async (credential) => {
    setError('')
    setCargando(true)
    try {
      const data = await loginConGoogle(credential)
      // Si venía de una pantalla que exige sesión (ej. el checkout), vuelve ahí.
      // Si no, admin al panel y usuario común al catálogo.
      navigate(destino(data))
    } catch (err) {
      setError(err.response?.data?.error || 'No se pudo iniciar sesión con Google.')
    } finally {
      setCargando(false)
    }
  }

  return (
    <div style={{ maxWidth: '400px', margin: '60px auto', padding: '0 20px' }}>
      <div className="card">
        <div style={{ textAlign: 'center', marginBottom: '26px' }}>
          <span style={{ display: 'inline-block', background: 'var(--color-sobre-accion)', borderRadius: '2px', padding: '11px 16px' }}>
            <img src="/marca/tecnopolis-olavarria-logo-sobre-blanco.svg" alt="Tecnópolis Olavarría" style={{ height: '52px', width: 'auto', display: 'block' }} />
          </span>
        </div>
        <h1 style={{ fontSize: '22px', marginBottom: '4px', textAlign: 'center' }}>Iniciar sesión</h1>
        <p style={{ color: 'var(--color-text-muted)', fontSize: '13px', marginBottom: '24px', textAlign: 'center' }}>Ingresá a tu cuenta</p>

        {sesionVencida && !error && (
          <div style={{ background: 'var(--color-bg-subtle, #eef6fb)', border: '1px solid var(--color-border)', borderLeft: '4px solid var(--color-accion)', padding: '11px 14px', borderRadius: '2px', marginBottom: '16px', fontSize: '14px' }}>
            Tu sesión venció (dura 7 días). Volvé a ingresar y seguís donde estabas.
          </div>
        )}
        {error && (
          <div style={{ background: 'var(--color-danger-bg)', color: 'var(--color-danger)', border: '1px solid rgba(255,107,94,0.3)', padding: '11px 14px', borderRadius: '2px', marginBottom: '16px', fontSize: '14px' }}>
            {error}
          </div>
        )}

        <form onSubmit={handleSubmit}>
          <div className="form-group">
            <label>Email</label>
            <input type="email" value={email} onChange={e => setEmail(e.target.value)} required autoComplete="email" />
          </div>
          <div className="form-group">
            <label>Contraseña</label>
            <PasswordInput value={password} onChange={e => setPassword(e.target.value)} autoComplete="current-password" />
            <p style={{ textAlign: 'right', margin: '8px 0 0', fontSize: '13px' }}>
              <Link to="/recuperar" style={{ color: 'var(--color-text-muted)' }}>¿Olvidaste tu contraseña?</Link>
            </p>
          </div>
          <button type="submit" className="btn btn-primary" disabled={cargando} style={{ width: '100%' }}>
            {cargando ? 'Ingresando...' : 'Ingresar'}
          </button>
        </form>

        <GoogleLoginButton onCredential={handleGoogle} onError={setError} text="signin_with" divider />

        <p style={{ fontSize: '14px', marginTop: '16px', textAlign: 'center' }}>
          ¿No tenés cuenta? <Link to="/registro" style={{ color: 'var(--color-accent)', fontWeight: 600 }}>Registrate</Link>
        </p>
        <p style={{ fontSize: '13px', marginTop: '8px', textAlign: 'center' }}>
          <Link to="/" style={{ color: 'var(--color-text-muted)' }}>← Volver a la tienda</Link>
        </p>
      </div>
    </div>
  )
}

export default LoginPage
