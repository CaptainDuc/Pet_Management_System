import React, { useCallback, useEffect, useState } from 'react';
import { clinicApi } from '../api/clinic';
import { Modal } from '../design-system/components';
import { formatMoney } from './BookingWizard';

const reasons = { CANCELLED_PAYMENT: 'Lịch đã hủy / giao dịch đến muộn', EXTRA_PAYMENT: 'Chuyển dư', DUPLICATE_OR_MISMATCH: 'Chuyển trùng hoặc sai số tiền' };
export default function PaymentReviews({ token, onResolved }) {
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [selected, setSelected] = useState(null);
  const [reference, setReference] = useState('');
  const [note, setNote] = useState('');
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const load = useCallback(async () => {
    setLoading(true); setError('');
    try { setItems(await clinicApi.paymentReviews(token)); }
    catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, [token]);
  useEffect(() => { load(); }, [load]);
  async function resolve(event) {
    event.preventDefault(); setBusy(true); setError('');
    try {
      await clinicApi.recordRefund(selected.bookingId, token, { reference: selected.reference,
        expectedAmount: selected.amount, refundReference: reference.trim(), note: note.trim() });
      setSelected(null); setNotice('Đã lưu xác nhận hoàn tiền.'); await load(); onResolved?.();
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  }
  return <section className="pc-light pc-panel space-y-4" aria-label="Đối soát và hoàn tiền">
    <div className="flex flex-wrap justify-between gap-3"><div><h2 className="pc-section-title">Đối soát & hoàn tiền</h2><p className="pc-muted">Kiểm tra khoản chuyển dư, chuyển trùng và tiền của lịch đã hủy.</p></div><button type="button" className="pc-text-button" disabled={loading || busy} onClick={load}>Cập nhật</button></div>
    {!selected && error && <p className="pc-notice" role="alert">{error}</p>}{notice && <p role="status">{notice}</p>}
    {loading ? <p role="status">Đang tải giao dịch…</p> : !error && !items.length ? <p className="pc-muted">Không có khoản nào đang chờ xử lý.</p> : null}
    {items.map(item => <div key={item.reference} className="flex flex-wrap items-center justify-between gap-3 border-t border-slate-200 pt-3"><div className="min-w-0 space-y-1"><strong>{item.customerName} · {item.petName}</strong><p>{reasons[item.reason] || 'Cần đối soát'} · {formatMoney(item.amount)}</p><p className="pc-muted break-all">Tham chiếu: {item.reference}</p></div><button className="pc-button pc-button--soft" onClick={() => { setSelected(item); setReference(''); setNote(''); setError(''); setNotice(''); }}>Ghi nhận đã hoàn</button></div>)}
    <Modal open={Boolean(selected)} onClose={() => { if (!busy) { setSelected(null); setError(''); } }} title="Xác nhận khoản đã hoàn" className="pc-light pc-work pc-work-dialog">
      {selected && <form className="space-y-4" onSubmit={resolve}><p>Chỉ xác nhận sau khi đã hoàn <strong>{formatMoney(selected.amount)}</strong> cho {selected.customerName} qua ngân hàng hoặc tiền mặt. Thao tác này chỉ lưu biên nhận, không chuyển tiền.</p>
        <label className="pc-field">Mã giao dịch / biên nhận hoàn tiền<input required maxLength={120} value={reference} onChange={e => setReference(e.target.value)} /></label><label className="pc-field">Ghi chú đối soát<textarea required maxLength={1000} value={note} onChange={e => setNote(e.target.value)} /></label>
        {error && <p role="alert" className="pc-notice">{error}</p>}<div className="pc-form-actions"><button type="button" className="pc-button pc-button--line" disabled={busy} onClick={() => { setSelected(null); setError(''); }}>Đóng</button><button className="pc-button" disabled={busy || !reference.trim() || !note.trim()}>{busy ? 'Đang lưu…' : 'Xác nhận đã hoàn tiền'}</button></div></form>}
    </Modal>
  </section>;
}
