import React from 'react'
import ReactDOM from 'react-dom/client'
import App from './App.jsx'
import authStorage, { clearPrivateData } from './api/authStorage'
import { isAdminPath } from './utils/routes'
import './index.css'

// A browser left open during a deployment may still reference yesterday's chunks.
class PageBoundary extends React.Component {
  state = { failed: false }
  static getDerivedStateFromError() { return { failed: true } }
  render() {
    if (this.state.failed) return <main className="p-8 text-center text-brand-navy">
      <p role="alert">Không mở được trang này. Kiểm tra kết nối rồi tải lại trang.</p>
      <button className="mt-4 rounded-lg bg-brand-navy px-4 py-3 text-white" onClick={() => window.location.reload()}>Tải lại trang</button>
    </main>
    return <React.Suspense fallback={<div role="status" className="p-8 text-center text-brand-navy">Đang mở PetCare…</div>}>
      {this.props.children}
    </React.Suspense>
  }
}

const root = ReactDOM.createRoot(document.getElementById('root'))
// Never freeze private forms or modal portals into a history entry. On return,
// reinitialise from current storage and run the usual server session check.
let needsRestore = false
window.addEventListener('pagehide', event => {
  if (!event.persisted || (!authStorage.getItem('accessToken') && !isAdminPath(location.pathname))) return
  needsRestore = true
  root.unmount()
})
window.addEventListener('pageshow', event => {
  if (!event.persisted || !needsRestore) return
  if (!authStorage.getItem('accessToken')) clearPrivateData()
  window.location.reload()
})
window.addEventListener('storage', event => {
  if (event.storageArea !== localStorage || sessionStorage.getItem('accessToken')) return
  if (event.key === null || (event.key === 'accessToken' && !event.newValue)) {
    clearPrivateData()
    if (isAdminPath(location.pathname)) window.location.replace('/login')
  }
})

root.render(
  <React.StrictMode>
    <PageBoundary><App /></PageBoundary>
  </React.StrictMode>,
)
