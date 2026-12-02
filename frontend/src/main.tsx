import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import './index.css'
import './theme/theme.css'
import 'katex/dist/katex.min.css'
import App from './App.tsx'
import { ThemeProvider } from './theme/ThemeContext'
import { AuthProvider } from './auth/AuthContext'
import { PlatformAuthProvider } from './auth/PlatformAuthContext'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <ThemeProvider>
      <AuthProvider>
        <PlatformAuthProvider>
          <BrowserRouter>
            <App />
          </BrowserRouter>
        </PlatformAuthProvider>
      </AuthProvider>
    </ThemeProvider>
  </StrictMode>,
)
