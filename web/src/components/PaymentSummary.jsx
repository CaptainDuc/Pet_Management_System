import React from 'react';
import { showAppointmentPaymentStatus } from '../utils/appointmentLifecycle';
import { formatMoney } from './BookingWizard';

export default function PaymentSummary({ source, cashier = false, compact = false }) {
  if (!source) return null;
  const total = Number(source.totalAmount ?? source.total ?? source.amount ?? 0);
  const discount = Number(source.discountAmount ?? -(Array.isArray(source.items) ? source.items : []).reduce((sum, i) => sum + Math.min(0, Number(i.subtotal || 0)), 0));
  const p = source.payment;
  const status = source.paymentStatus ?? source.status;
  const closed = ['CANCELLED', 'NO_SHOW'].includes(source.status) || status === 'REFUNDED';
  const paid = p?.paidAmount ?? (status === 'PARTIALLY_PAID' ? null : status === 'PAID' ? total : 0);
  const remaining = p?.remainingAmount ?? (closed || status === 'PAID' ? 0 : paid == null ? null : Math.max(0, total - paid));
  const rows = [
    ...(compact ? [] : [['Tiền dịch vụ', total + discount], ['Ưu đãi', -discount]]),
    ['Tổng cộng', total], ['Đã nhận (sau hoàn tiền)', paid],
    ...(Number(p?.refundedAmount) > 0 ? [['Đã hoàn', p.refundedAmount]] : []),
  ];
  return <div className="space-y-3"><dl className="space-y-2 text-sm" aria-label="Chi tiết thanh toán">
    {rows.map(([label, value]) =>
      <div key={label} className="flex justify-between gap-4"><dt>{label}</dt><dd className="font-semibold tabular-nums text-right">{value == null ? 'Chưa có số liệu' : formatMoney(value)}</dd></div>)}
    {showAppointmentPaymentStatus(source) && <div className={cashier ? 'flex justify-between gap-4 border-t pt-2 font-bold' : 'flex justify-between gap-4'}>
      <dt>{cashier ? 'Còn phải thu' : 'Còn phải thanh toán'}</dt>
      <dd className="font-semibold tabular-nums text-right">{remaining == null ? 'Chưa có số liệu' : formatMoney(remaining)}</dd>
    </div>}
    </dl>{p?.reviewRequired && <p role="status" className="pc-notice">{cashier ? 'Tạm dừng thu tiền. Giao dịch đang chờ đối soát.' : 'Có khoản đang chờ đối soát hoặc hoàn tiền. Cơ sở sẽ kiểm tra giao dịch và hỗ trợ bạn; vui lòng không chuyển thêm tiền.'}</p>}</div>;
}
