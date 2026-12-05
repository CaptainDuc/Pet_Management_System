import React from 'react';
import { formatMoney } from './BookingWizard';

export default function PaymentSummary({ source }) {
  if (!source) return null;
  const total = Number(source.totalAmount ?? source.total ?? source.amount ?? 0);
  const discount = Number(source.discountAmount ?? -(Array.isArray(source.items) ? source.items : []).reduce((sum, i) => sum + Math.min(0, Number(i.subtotal || 0)), 0));
  const p = source.payment;
  const paid = Number(p?.paidAmount ?? (source.paymentStatus === 'PAID' || source.status === 'PAID' ? total : 0));
  return <div className="space-y-3"><dl className="space-y-2 text-sm" aria-label="Chi tiết thanh toán">
    {[['Tiền dịch vụ', total + discount], ['Ưu đãi', -discount], ['Tổng cộng', total], ['Đã nhận (sau hoàn tiền)', paid],
      ...(Number(p?.refundedAmount) > 0 ? [['Đã hoàn', Number(p.refundedAmount)]] : []),
      ['Còn phải thanh toán', Number(p?.remainingAmount ?? Math.max(0, total - paid))]].map(([label, value]) =>
      <div key={label} className="flex justify-between gap-4"><dt>{label}</dt><dd className="font-semibold tabular-nums text-right">{formatMoney(value)}</dd></div>)}
    </dl>{p?.reviewRequired && <p role="status" className="pc-notice">Có khoản đang chờ đối soát hoặc hoàn tiền. Cơ sở sẽ kiểm tra giao dịch và hỗ trợ bạn; vui lòng không chuyển thêm tiền.</p>}</div>;
}
