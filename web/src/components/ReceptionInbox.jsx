import React, { useCallback, useEffect, useState } from 'react';
import { clinicApi } from '../api/clinic';
import { Modal } from '../design-system/components';

const when = value => new Date(value).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' });

function MessageThread({ row, latestId, token, onRead, onClose }) {
  const [messages, setMessages] = useState(null);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    let active = true;
    setError('');
    clinicApi.receptionMessages(row.bookingId, token)
      .then(data => { if (active) setMessages(data); })
      .catch(err => { if (active) setError(err.message || 'Chưa tải được lời nhắn.'); });
    return () => { active = false; };
  }, [row.bookingId, token, revision]);

  useEffect(() => {
    if (!messages?.length) return;
    let active = true;
    clinicApi.markMessagesRead(row.bookingId, messages.at(-1).id, token)
      .then(onRead)
      .catch(err => { if (active) setError(err.message || 'Chưa cập nhật được trạng thái đã đọc.'); });
    return () => { active = false; };
  }, [messages, row.bookingId, token, onRead]);

  return <Modal isOpen onClose={onClose} title="Lời nhắn từ khách" className="pc-light pc-dialog">
    <p><strong>{row.customerName} · {row.petName}</strong></p>
    <p className="pc-muted">BK-{row.bookingId.slice(0, 8).toUpperCase()}{row.startTime && ` · Hẹn ${when(row.startTime)}`}</p>
    {error && <p role="alert" className="pc-notice">{error} <button className="pc-text-button" onClick={() => setRevision(n => n + 1)}>Thử lại</button></p>}
    {!messages && !error && <p role="status">Đang tải lời nhắn…</p>}
    {messages && <ol className="mt-4 space-y-3">{messages.map(item => <li key={item.id}>
      <time className="pc-muted" dateTime={item.sentAt}>{when(item.sentAt)}</time>
      <p className="whitespace-pre-wrap break-words">{item.message}</p>
    </li>)}</ol>}
    {messages?.length > 0 && latestId > messages.at(-1).id && <button className="pc-text-button" onClick={() => setRevision(n => n + 1)}>Xem tin mới</button>}
    <div className="pc-form-actions"><button className="pc-button pc-button--line" onClick={onClose}>Đóng</button></div>
  </Modal>;
}

export default function ReceptionInbox({ token }) {
  const [unreadOnly, setUnreadOnly] = useState(true);
  const [rows, setRows] = useState(null);
  const [error, setError] = useState('');
  const [opened, setOpened] = useState(null);
  const [revision, setRevision] = useState(0);
  const refresh = useCallback(() => setRevision(n => n + 1), []);

  useEffect(() => {
    let active = true, loading = false;
    async function load() {
      if (loading) return;
      loading = true;
      try {
        const result = await clinicApi.receptionInbox(unreadOnly, token);
        if (active) { setRows(result); setError(''); }
      } catch (err) { if (active) setError(err.message || 'Chưa tải được danh sách lời nhắn.'); }
      finally { loading = false; }
    }
    load();
    const timer = setInterval(load, 10000);
    window.addEventListener('focus', load);
    return () => { active = false; clearInterval(timer); window.removeEventListener('focus', load); };
  }, [unreadOnly, revision, token]);

  return <section aria-label="Lời nhắn từ khách" className="space-y-2">
    <div className="flex flex-wrap justify-between items-center gap-2"><h3 className="pc-section-title">Lời nhắn từ khách</h3>
      <button className="pc-text-button" onClick={() => { setRows(null); setError(''); setUnreadOnly(value => !value); }}>
        {unreadOnly ? 'Xem tất cả lời nhắn' : 'Chỉ xem chưa đọc'}
      </button></div>
    {error && <p className="pc-notice" role="alert">{error} <button className="pc-text-button" onClick={refresh}>Thử lại</button></p>}
    {!error && <p className="pc-muted" role="status">{!rows ? 'Đang tải lời nhắn…' : unreadOnly
      ? (rows.length ? `${rows.length} lịch hẹn có tin mới` : 'Không có lời nhắn chưa đọc.')
      : `${rows.length} lịch hẹn có lời nhắn`}</p>}
    {rows?.map(row => <button type="button" key={row.bookingId} onClick={() => setOpened(row)}
      className="block w-full rounded-xl border border-slate-200 p-3 text-left hover:bg-sky-50">
      <span className="flex flex-wrap items-center justify-between gap-2"><strong>{row.customerName} · {row.petName}</strong>
        {row.unreadCount > 0 && <span className="pc-status">{row.unreadCount} tin chưa đọc</span>}</span>
      <span className="block pc-muted">{row.startTime ? `Hẹn ${when(row.startTime)}` : 'Chưa có giờ hẹn'} · BK-{row.bookingId.slice(0, 8).toUpperCase()}</span>
      <span className="block truncate">{row.latestMessage}</span>
    </button>)}
    {opened && <MessageThread key={opened.bookingId} row={opened} latestId={rows?.find(row => row.bookingId === opened.bookingId)?.latestId}
      token={token} onRead={refresh} onClose={() => setOpened(null)} />}
  </section>;
}
