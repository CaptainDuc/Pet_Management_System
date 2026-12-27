import React from 'react'
import ReactDOM from 'react-dom/client'
import App from './App.jsx'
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

ReactDOM.createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <PageBoundary><App /></PageBoundary>
  </React.StrictMode>,
)
