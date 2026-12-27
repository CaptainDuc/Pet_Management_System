import React, { useState } from 'react';
import { CalendarDays } from 'lucide-react';
import { invoiceApi } from '../api/clinic';
import { Button, Modal } from '../design-system/components';
import { appointmentTimeRange } from '../utils/appointmentLifecycle';
import { formatMoney } from '../utils/money';
import { paymentStatusLabel } from '../pages/dashboard/bookingPayment';
import VisitSearch from './VisitSearch';
import { matchesVisit, visitCode, visitDate, visitHour } from './visitLookup';

export default function IssueInvoiceDialog({ bookings, initialId, token, onClose, onIssued }) {
  const [selectedId, setSelectedId] = useState(initialId);
  const [search, setSearch] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const choices = bookings.filter(b => matchesVisit(b, search));
  // Keep the booking opened from a cashier shortcut visible, even in a long list.
  if (initialId) choices.sort((a, b) => Number(b.id === initialId) - Number(a.id === initialId));
  const selected = choices.find(b => b.id === selectedId);

  async function issue(event) {
    event.preventDefault();
    if (busy || !selected) return;
    setBusy(true);
    setError('');
    try {
      await invoiceApi.issueInvoice(selected.id, token);
      onIssued();
    } catch (err) {
      setError(err.message || 'Không thể phát hành hóa đơn. Vui lòng thử lại.');
      setBusy(false);
    }
  }

  return <Modal isOpen title="Phát hành hóa đơn" className="pc-light pc-work pc-work-dialog pc-workspace-dialog pc-issue-invoice"
    onClose={busy ? undefined : onClose}>
    {bookings.length > 0 && <VisitSearch value={search} disabled={busy} onChange={value => {
      setSearch(value);
      if (selected && !matchesVisit(selected, value)) setSelectedId('');
      setError('');
    }} />}
    <form onSubmit={issue}>
      {bookings.length ? <>
        <p className="pc-visit-caption" role="status">{choices.length} lịch hẹn đã hoàn tất, chưa có hóa đơn</p>
        {choices.length ? <div className="pc-invoice-choices" role="radiogroup" aria-label="Lịch hẹn đã hoàn tất">
          {choices.map(booking => {
            const { start } = appointmentTimeRange(booking);
            return <label key={booking.id} className="pc-invoice-choice">
              <input type="radio" name="booking" value={booking.id} required disabled={busy}
                checked={booking.id === selectedId} onChange={() => { setSelectedId(booking.id); setError(''); }} />
              <span className="pc-visit-main">
                <span><strong>{booking.petName || 'Thú cưng'}</strong> · {booking.customerName || 'Khách hàng'}</span>
                <span>{booking.items.map(i => i.serviceName).filter(Boolean).join(', ') || 'Dịch vụ chăm sóc'}</span>
                <small><CalendarDays size={14} aria-hidden="true" />{visitDate(start)} {visitHour(start)} · {visitCode(booking.id)}</small>
              </span>
              <span className="pc-invoice-amount">
                <strong>{formatMoney(booking.totalAmount)}</strong>
                <small className={booking.paymentStatus === 'PAID' ? 'text-emerald-700' : ''}>{paymentStatusLabel(booking.paymentStatus)}</small>
              </span>
            </label>;
          })}
        </div> : <p className="pc-muted">Không tìm thấy lịch phù hợp. Hãy thử tên khác hoặc mã hẹn.</p>}
      </> : <p className="pc-muted">Không có lịch đã hoàn tất nào cần phát hành hóa đơn.</p>}
      {error && <p role="alert" className="pc-notice">{error}</p>}
      <div className="pc-invoice-actions">
        {bookings.length > 0 && <span>{selected
          ? <>{visitCode(selected.id)} · <strong>{formatMoney(selected.totalAmount)}</strong></>
          : 'Chọn một lịch hẹn'}</span>}
        <Button variant="outline" disabled={busy} onClick={onClose}>{bookings.length ? 'Hủy' : 'Đóng'}</Button>
        {bookings.length > 0 && <Button type="submit" disabled={!selected || busy}>
          {busy ? 'Đang phát hành…' : 'Phát hành hóa đơn'}
        </Button>}
      </div>
    </form>
  </Modal>;
}
