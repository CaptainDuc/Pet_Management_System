import React, { useEffect, useState } from 'react';
import { clinicApi } from '../api/clinic';

const dateTime = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh',
});

export default function PreviousCare({ visit, token }) {
  const [open, setOpen] = useState(false);
  const [entries, setEntries] = useState(null);
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    if (!open) return;
    let active = true;
    clinicApi.previousCare(visit.bookingId, visit.itemId, token)
      .then(rows => { if (active) setEntries(rows); })
      .catch(() => { if (active) setError('Chưa tải được lần chăm sóc trước.'); });
    return () => { active = false; };
  }, [open, visit.bookingId, visit.itemId, token, retry]);

  return <div className="mt-2">
    <button type="button" className="pc-text-button" aria-expanded={open}
      onClick={() => { setEntries(null); setError(''); setOpen(!open); }}>
      {open ? 'Thu gọn lần chăm sóc gần nhất' : 'Xem lần chăm sóc gần nhất'}
    </button>
    {open && (error ? <p className="pc-notice" role="alert">{error} <button className="pc-text-button"
      onClick={() => { setError(''); setRetry(n => n + 1); }}>Thử lại</button></p>
      : entries === null ? <p className="pc-muted" role="status">Đang tải lần chăm sóc trước…</p>
      : entries.length === 0 ? <p className="pc-muted">Chưa có buổi chăm sóc hoàn tất trước lịch này.</p>
      : <ul className="mt-2 space-y-2">{entries.map(item => <li key={item.itemId}>
        <strong>{item.serviceName}</strong>{item.visitAt && <> · <time dateTime={item.visitAt}>{dateTime.format(new Date(item.visitAt))}</time></>}
        <p className="whitespace-pre-wrap break-words">{item.careResult || 'Không có ghi chú của bạn cho dịch vụ này.'}</p>
      </li>)}</ul>)}
  </div>;
}
