import React, { useEffect, useRef, useState } from 'react';
import { ArrowRight, Bell, CheckCheck, Inbox } from 'lucide-react';
import { notificationApi } from '../api/notifications';

const when = value => new Date(value).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' });

export default function NotificationBell({ token, onOpenAppointment }) {
  const [open, setOpen] = useState(false);
  const [unread, setUnread] = useState(0);
  const [items, setItems] = useState([]);
  const [page, setPage] = useState(0);
  const [hasMore, setHasMore] = useState(false);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const containerRef = useRef(null);
  const buttonRef = useRef(null);
  const currentToken = useRef(token);
  const view = useRef({ open, page, busy });
  currentToken.current = token;
  view.current = { open, page, busy };

  async function loadUnread() {
    if (!token) return;
    try {
      const data = await notificationApi.unreadCount(token);
      if (currentToken.current === token) setUnread(Number(data?.count || 0));
    } catch { /* Keep the last known badge while the service reconnects. */ }
  }

  async function loadItems(nextPage = 0, quiet = false) {
    if (!token) return;
    if (!quiet) { setLoading(true); setError(''); }
    try {
      const requested = quiet ? Array.from({ length: view.current.page + 1 }, (_, index) => index) : [nextPage];
      const pages = await Promise.all(requested.map(page => notificationApi.list(token, { page, size: 20 })));
      if (currentToken.current !== token || (quiet && view.current.busy)) return;
      const incoming = pages.flatMap(result => result.content || []);
      const result = pages[pages.length - 1];
      setItems(previous => !quiet && nextPage ? [...new Map([...previous, ...incoming].map(item => [item.id, item])).values()] : incoming);
      const loadedPage = Math.min(quiet ? view.current.page : nextPage, Math.max(0, result.totalPages - 1));
      setPage(loadedPage); setHasMore(loadedPage + 1 < result.totalPages);
    } catch (err) { if (currentToken.current === token) setError(err.message || 'Không tải được thông báo.'); }
    finally { if (currentToken.current === token && !quiet) setLoading(false); }
  }

  useEffect(() => {
    loadUnread();
    const timer = setInterval(() => { loadUnread(); if (view.current.open && !view.current.busy) loadItems(0, true); }, 30000);
    window.addEventListener('focus', loadUnread);
    return () => { clearInterval(timer); window.removeEventListener('focus', loadUnread); };
  }, [token]);

  useEffect(() => { if (open) { loadItems(); loadUnread(); } }, [open, token]);

  useEffect(() => {
    const outside = event => { if (containerRef.current && !containerRef.current.contains(event.target)) setOpen(false); };
    const escape = event => { if (open && event.key === 'Escape') { setOpen(false); buttonRef.current?.focus(); } };
    document.addEventListener('mousedown', outside); document.addEventListener('keydown', escape);
    return () => { document.removeEventListener('mousedown', outside); document.removeEventListener('keydown', escape); };
  }, [open]);

  async function mark(item) {
    if (busy) return;
    setBusy(true); setError('');
    try {
      if (!item.isRead) {
        await notificationApi.markRead(item.id, token);
        setItems(previous => previous.map(row => row.id === item.id ? { ...row, isRead: true } : row));
        await loadUnread();
      }
    } catch (err) { setError(err.message || 'Chưa đánh dấu được đã đọc.'); }
    finally { setBusy(false); }
    if (item.appointmentId) {
      setOpen(false);
      if (onOpenAppointment) onOpenAppointment(item.appointmentId);
      else window.location.assign(`/dashboard?tab=bookings&appointmentId=${encodeURIComponent(item.appointmentId)}`);
    }
  }

  async function markAll() {
    setBusy(true); setError('');
    try {
      await notificationApi.markAllRead(token);
      setItems(previous => previous.map(item => ({ ...item, isRead: true }))); await loadUnread();
    } catch (err) { setError(err.message || 'Chưa đánh dấu được đã đọc. Vui lòng thử lại.'); }
    finally { setBusy(false); }
  }

  return <div className="relative" ref={containerRef}>
    <button ref={buttonRef} type="button" className="pc-icon-button relative" aria-label="Thông báo" aria-expanded={open} aria-controls="notification-panel" onClick={() => setOpen(value => !value)}>
      <Bell size={21} />{unread > 0 && <span className="absolute -top-1 -right-1 rounded-full bg-[var(--pc-navy,#273172)] text-white px-1 text-xs font-bold" aria-label={`${unread} thông báo chưa đọc`}>{unread > 99 ? '99+' : unread}</span>}
    </button>
    {open && <section id="notification-panel" aria-label="Danh sách thông báo" className="absolute right-0 mt-2 w-80 max-w-[calc(100vw-2rem)] bg-white border border-slate-200 rounded-2xl shadow-lg overflow-hidden z-[60]">
      <div className="px-4 pt-4 pb-3 border-b border-slate-100 space-y-2">
        <h2 className="font-bold">Thông báo <span className="pc-muted">({unread} chưa đọc)</span></h2>
        <div className="flex flex-wrap items-center gap-3"><button type="button" className="pc-text-button" disabled={busy || unread === 0} onClick={markAll}><CheckCheck size={16} />Đọc tất cả</button><button type="button" className="pc-text-button" disabled={loading || busy} onClick={() => { loadItems(); loadUnread(); }}>Làm mới</button></div>
      </div>
      <div className="overflow-y-auto" style={{ maxHeight: 'min(24rem, calc(100dvh - 12rem))' }}>
        {error && <p className="pc-notice m-3" role="alert">{error}</p>}
        {!loading && !error && !items.length && <div className="p-6 text-center pc-muted"><Inbox size={28} className="mx-auto mb-3" /><p>Chưa có thông báo nào</p></div>}
        {items.map(item => <button key={item.id} type="button" disabled={busy} onClick={() => mark(item)} className={`w-full text-left p-4 border-b border-slate-100 hover:bg-slate-50 ${item.isRead ? 'bg-white' : 'bg-sky-50'}`}>
          <span className="block text-sm font-bold">{item.title}</span><span className="block text-sm font-normal mt-1">{item.body}</span>
          <span className="block text-xs font-normal pc-muted mt-2">{item.isRead ? 'Đã đọc' : 'Chưa đọc'} · {when(item.createdAt)}</span>
          {item.appointmentId && <span className="pc-text-button mt-2">Xem lịch hẹn<ArrowRight size={14} /></span>}
        </button>)}
        {loading && <p className="p-4 pc-muted" role="status">Đang tải thông báo…</p>}
        {hasMore && <button type="button" className="pc-text-button w-full p-4" disabled={loading || busy} onClick={() => loadItems(page + 1)}>Xem thông báo cũ hơn</button>}
      </div>
    </section>}
  </div>;
}
