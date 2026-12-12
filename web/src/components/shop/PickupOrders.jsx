import React, { useState } from 'react';
import { RefreshCw } from 'lucide-react';
import { formatMoney } from '../BookingWizard';

const states = { PENDING: 'Chờ xác nhận', CONFIRMED: 'Chờ thanh toán', READY_FOR_PICKUP: 'Chờ nhận hàng', COMPLETED: 'Đã nhận', CANCELLED: 'Đã hủy' };
const paymentStates = { UNPAID: 'Chưa thanh toán', PARTIALLY_PAID: 'Đã trả một phần', PAID: 'Đã thanh toán', REFUND_REVIEW: 'Cần đối soát' };
const code = id => 'BK-' + id.slice(0,8).toUpperCase();

export default function PickupOrders({ orders, staff, busy, update, pay, refresh, bookingFilter }) {
  const [search, setSearch] = useState(bookingFilter ? code(bookingFilter) : '');
  const [status, setStatus] = useState('');
  const [type, setType] = useState('');
  const filtered = orders.filter(({ order: o }) => (!status || o.status === status)
    && (!type || (type === 'addon') === Boolean(o.bookingId))
    && [o.pickupCode,o.customerName,o.customerPhone,o.paymentOrderCode,o.bookingId && code(o.bookingId)]
      .some(s => s?.toLowerCase().includes(search.trim().toLowerCase())));
  return <section className="pc-panel">
    <div className="shop-actions">
      {staff && <>
        <label className="pc-field shop-grow">Tra cứu đơn<input placeholder="Mã nhận, lịch hẹn, tên hoặc SĐT" value={search} onChange={e => setSearch(e.target.value)} /></label>
        <label className="pc-field">Loại đơn<select value={type} onChange={e => setType(e.target.value)}>
          <option value="">Tất cả</option><option value="direct">Mua riêng</option><option value="addon">Mua kèm lịch</option>
        </select></label>
      </>}
      <label className="pc-field">Trạng thái<select value={status} onChange={e => setStatus(e.target.value)}>
        <option value="">Tất cả đơn</option>{Object.entries(states).map(([id,label]) => <option key={id} value={id}>{label}</option>)}
      </select></label>
      <button className="pc-button pc-button--line" disabled={busy} onClick={refresh}><RefreshCw />Cập nhật</button>
    </div>
    {!filtered.length && <p className="shop-empty">Chưa có đơn hàng phù hợp.</p>}
    {filtered.map(({order:o,items}) => <article className="shop-row shop-order" key={o.id}>
      <div className="shop-grow">
        <h3>Mã nhận {o.pickupCode}</h3>
        {staff && <p>{o.customerName} {o.customerPhone && ' · ' + o.customerPhone}</p>}
        <p>{new Date(o.createdAt).toLocaleString('vi-VN')} · {o.bookingId ? 'Mua kèm ' + code(o.bookingId) : 'Mua riêng'}{o.petName && ' · ' + o.petName}</p>
        {items.map(i => <p key={i.variantId}>{i.quantity} × {i.productName} · {i.variantLabel} — {formatMoney(i.subtotal)}</p>)}
        {o.paymentOrderCode && <small>VietQR {o.paymentOrderCode} · Đã nhận {formatMoney(o.receivedAmount)}</small>}
        {(o.paymentStatus === 'REFUND_REVIEW' || o.receivedAmount > o.totalAmount) &&
          <p role="alert">Cần đối soát tại quầy. Vui lòng không chuyển thêm.</p>}
      </div>
      <div><strong>{formatMoney(o.totalAmount)}</strong>
        <p>{paymentStates[o.paymentStatus]}</p>
        <span className={'pc-status ' + (o.paymentStatus === 'PAID' ? 'pc-status--ok' : '')}>{states[o.status]}</span>
        {o.status === 'PENDING' && !staff && <p>VietQR sẽ mở khi nhân viên xác nhận đủ hàng.</p>}
        {['PENDING','CONFIRMED'].includes(o.status) && <div className="shop-actions">
          {staff && o.status === 'PENDING' && <button className="pc-button" disabled={busy} onClick={() => {
            if (window.confirm('Đã kiểm tra và để riêng đủ các món cho đơn ' + o.pickupCode + '?')) update(o.id,'confirm');
          }}>Xác nhận đủ hàng</button>}
          {!staff && o.status === 'CONFIRMED' && <button className="pc-button" disabled={busy} onClick={() => pay(o)}>Thanh toán VietQR</button>}
          {o.paymentStatus === 'UNPAID' && <button className="pc-text-button" disabled={busy} onClick={() => {
            if (window.confirm('Hủy đơn ' + o.pickupCode + '? Chỉ hủy khi chưa chuyển khoản.')) update(o.id,'cancel');
          }}>Hủy đơn</button>}
        </div>}
        {staff && o.status === 'READY_FOR_PICKUP' && <div className="shop-actions"><button className="pc-button" disabled={busy} onClick={() => {
          if (window.confirm('Đã đối chiếu mã ' + o.pickupCode + ' và giao đủ hàng cho ' + o.customerName + '?')) update(o.id,'complete');
        }}>Xác nhận đã giao</button></div>}
      </div>
    </article>)}
  </section>;
}
