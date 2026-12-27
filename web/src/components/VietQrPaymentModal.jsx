import React, { useEffect, useMemo, useRef, useState } from 'react';
import { Building2, Check, Copy, Loader2, RefreshCw } from 'lucide-react';
import { paymentApi } from '../api/payments';
import { Modal } from '../design-system/components';
import PaymentSummary from './PaymentSummary';

const POLL_INTERVAL_MS = 3000;

function formatCurrency(value, currency = 'VND') {
  const amount = Number(value || 0);
  return `${amount.toLocaleString('vi-VN')} ${currency}`;
}

export default function VietQrPaymentModal({ open, invoice, booking, productOrder, onClose, onPaid }) {
  const [payment, setPayment] = useState(null);
  const [status, setStatus] = useState('PENDING');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [copied, setCopied] = useState('');
  const [attempt, setAttempt] = useState(0);
  const paidRef = useRef(false);

  const orderCode = payment?.orderCode;
  const isBooking = Boolean(booking);
  const reference = productOrder ? productOrder.pickupCode : isBooking ? booking?.code : (invoice?.number || invoice?.id);
  const targetKey = productOrder ? `shop:${productOrder.id}` : isBooking ? `booking:${booking?.id}` : `invoice:${invoice?.id || invoice?.number || ''}`;

  useEffect(() => {
    if (!open || (!invoice && !booking && !productOrder)) return undefined;

    let cancelled = false;
    paidRef.current = false;
    setPayment(null);
    setStatus('PENDING');
    setError('');
    setCopied('');
    setLoading(true);

    paymentApi
      .createPayment({
        orderId: productOrder?.id,
        amount: Number(productOrder ? productOrder.totalAmount : isBooking ? booking?.totalAmount : invoice?.totalAmount || invoice?.total || 0),
        bookingId: isBooking ? booking?.id : undefined,
        invoiceId: isBooking ? undefined : invoice?.id,
        invoiceCode: reference,
        description: productOrder ? `Pet Shop ${reference}` : isBooking
          ? `Thanh toan lich hen ${reference || ''}`.trim()
          : `Thanh toan hoa don ${reference || ''}`.trim(),
      })
      .then((data) => {
        if (!cancelled) { setPayment(data); setStatus(data.status); }
      })
      .catch((err) => {
        if (!cancelled) setError(err.message || 'Không tạo được mã thanh toán.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [open, targetKey, attempt]);

  useEffect(() => {
    if (!open || !orderCode) return undefined;
    let active = true;
    let checking = false;
    const timer = setInterval(async () => {
      if (paidRef.current || checking) return;
      checking = true;
      try {
        const data = await paymentApi.orderStatus(orderCode);
        if (!active) return;
        if (data?.status) { setStatus(data.status); setError(''); }
        if (data) {
          setPayment(current => current?.orderCode === orderCode
            ? { ...current, amount: data.remainingAmount, remainingAmount: data.remainingAmount, qrUrl: data.qrUrl } : current);
        }
        if (data?.status === 'PAID') {
          paidRef.current = true;
          clearInterval(timer);
          if (onPaid) onPaid(data);
        }
        if (['CANCELLED', 'EXPIRED', 'REFUNDED'].includes(data?.status)) clearInterval(timer);
      } catch {
        if (active) setError('Chưa kiểm tra được giao dịch. Vui lòng kiểm tra kết nối; không chuyển lại nếu đã thanh toán.');
      }
      finally { checking = false; }
    }, POLL_INTERVAL_MS);

    return () => { active = false; clearInterval(timer); };
  }, [open, orderCode, onPaid]);

  const isPaid = status === 'PAID';
  const closed = ['CANCELLED', 'REFUND_REVIEW', 'EXPIRED', 'REFUNDED', 'CONFIRMING'].includes(status);
  const statusMessage = { CANCELLED: 'Giao dịch đã đóng. Liên hệ cơ sở nếu bạn đã chuyển tiền.',
    REFUND_REVIEW: 'Khoản tiền đang chờ cơ sở đối soát hoặc hoàn tiền. Vui lòng không chuyển thêm.',
    EXPIRED: 'Mã thanh toán đã hết hạn. Vui lòng kiểm tra trạng thái thanh toán.',
    REFUNDED: 'Cơ sở đã ghi nhận hoàn tiền cho lịch này.',
    CONFIRMING: 'Đã nhận giao dịch, đang cập nhật trạng thái. Vui lòng không chuyển thêm tiền.' };
  const bankInfo = payment?.bankInfo;

  const copy = async (value, field) => {
    if (!value) return;
    try {
      await navigator.clipboard.writeText(String(value));
      setCopied(field);
      setTimeout(() => setCopied(''), 1500);
    } catch {
      setCopied('');
    }
  };

  const statusMeta = useMemo(() => {
    switch (status) {
      case 'PAID':
        return { label: 'Đã thanh toán', cls: 'bg-emerald-50 text-emerald-700 border-emerald-200' };
      case 'PARTIALLY_PAID':
        return { label: 'Thanh toán một phần', cls: 'bg-amber-50 text-amber-700 border-amber-200' };
      case 'REFUND_REVIEW':
        return { label: 'Chờ đối soát hoàn tiền', cls: 'bg-amber-50 text-amber-700' };
      case 'CONFIRMING':
        return { label: 'Đang cập nhật thanh toán', cls: 'bg-sky-50 text-sky-700' };
      case 'REFUNDED':
        return { label: 'Đã hoàn tiền', cls: 'bg-slate-100 text-slate-600' };
      case 'CANCELLED':
        return { label: 'Đã hủy', cls: 'bg-slate-100 text-slate-500 border-slate-200' };
      case 'EXPIRED':
        return { label: 'Hết hạn', cls: 'bg-slate-100 text-slate-500 border-slate-200' };
      default:
        return { label: 'Chờ chuyển khoản', cls: 'bg-sky-50 text-sky-700 border-sky-200' };
    }
  }, [status]);

  if (!open) return null;

  return (
    <Modal open={open} onClose={onClose} title="Thanh toán VietQR" className="pc-light pc-work pc-work-dialog">
        <div className="space-y-4">
          {loading && (
            <div className="flex flex-col items-center justify-center py-14 text-slate-500 space-y-3">
              <Loader2 className="w-7 h-7 animate-spin text-sky-600" />
              <p className="text-sm">Đang tạo mã thanh toán...</p>
            </div>
          )}

          {!loading && error && (
            <div className="rounded-xl border border-rose-200 bg-rose-50 p-4 text-sm text-rose-700">
              {error}
              <button
                onClick={() => {
                  setError('');
                  setPayment(null);
                  setStatus('PENDING');
                  paidRef.current = false;
                  setAttempt((value) => value + 1);
                }}
                className="ml-2 inline-flex items-center space-x-1 font-semibold underline"
              >
                <RefreshCw className="w-3.5 h-3.5" />
                <span>Thử lại</span>
              </button>
            </div>
          )}

          {!loading && !error && payment && (
            <>
              <div className="flex items-center justify-between">
                <div>
                  <p className="text-sm text-slate-600">Mã thanh toán</p>
                  <p className="font-mono font-bold text-slate-900">{payment.orderCode}</p>
                </div>
                <span className={`px-2.5 py-1 rounded-full text-xs font-semibold border ${statusMeta.cls}`}>
                  {statusMeta.label}
                </span>
              </div>

              {!productOrder && status === 'PENDING' && <p className="text-sm text-slate-600">Mã chưa nhận tiền có hiệu lực 15 phút kể từ khi tạo.</p>}
              {!productOrder && status === 'EXPIRED' && <div>
                <p className="text-sm">Nếu đã chuyển khoản, vui lòng liên hệ cơ sở và không chuyển thêm.</p>
                <button type="button" className="pc-button" onClick={() => setAttempt(value => value + 1)}>Tạo mã VietQR mới</button>
              </div>}
              <PaymentSummary compact={Boolean(productOrder)} source={{ ...(productOrder || booking || invoice), payment: {
                ...(productOrder || booking || invoice)?.payment,
                ...(['PENDING', 'PARTIALLY_PAID', 'PAID'].includes(status) ? {
                  remainingAmount: isPaid ? 0 : payment.amount,
                  paidAmount: isPaid ? Number((productOrder || booking || invoice)?.totalAmount ?? invoice?.total ?? 0)
                    : Math.max(0, Number((productOrder || booking || invoice)?.totalAmount ?? invoice?.total ?? 0) - Number(payment.amount)),
                } : {}),
              } }} />
              {closed ? <p role="status">{statusMessage[status]}</p> : isPaid ? <p role="status" className="font-semibold">{productOrder ? 'Đã nhận thanh toán cho đơn hàng.' : 'Đã nhận thanh toán cho lịch hẹn của bé.'}</p> : <div className="flex flex-col sm:flex-row gap-5 items-center">
                <div className={`shrink-0 rounded-2xl border p-2 ${isPaid ? 'border-emerald-200 bg-emerald-50' : 'border-slate-200 bg-white'}`}>
                    <img
                      src={payment.qrUrl}
                      alt={`VietQR ${payment.orderCode}`}
                      className="w-44 h-44 object-contain"
                    />
                </div>

                <div className="flex-1 w-full space-y-2.5 text-xs">
                  <div className="rounded-xl bg-slate-50 border border-slate-100 p-3 space-y-2">
                    <div className="flex items-center justify-between">
                      <span className="text-slate-500">{status === 'PARTIALLY_PAID' ? 'Còn cần chuyển' : 'Số tiền'}</span>
                      <span className="font-bold text-slate-900">{formatCurrency(payment.amount)}</span>
                    </div>
                    <div className="flex items-center justify-between">
                      <span className="text-slate-500">Ngân hàng</span>
                      <span className="font-semibold text-slate-800 flex items-center space-x-1">
                        <Building2 className="w-3.5 h-3.5" />
                        <span>{bankInfo?.bankCode}</span>
                      </span>
                    </div>
                    <CopyRow
                      label="Số tài khoản"
                      value={bankInfo?.accountNumber}
                      copied={copied === 'account'}
                      onCopy={() => copy(bankInfo?.accountNumber, 'account')}
                      mono
                    />
                    <div className="flex items-center justify-between">
                      <span className="text-slate-500">Chủ tài khoản</span>
                      <span className="font-semibold text-slate-800 text-right">{bankInfo?.accountName}</span>
                    </div>
                    <CopyRow
                      label="Nội dung CK"
                      value={payment.orderCode}
                      copied={copied === 'content'}
                      onCopy={() => copy(payment.orderCode, 'content')}
                      mono
                      highlight
                    />
                  </div>
                  <p className="text-xs text-amber-800">
                    Vui lòng chuyển đúng số tiền và nội dung để hệ thống tự xác nhận.
                  </p>
                  {isBooking && status === 'PENDING' && !closed && (
                    <p className="text-xs text-slate-500">
                      Nếu chưa chuyển khoản được, bạn có thể đóng cửa sổ này và thanh toán tại quầy lễ tân.
                    </p>
                  )}
                </div>
              </div>}

              {!isPaid && !closed && (
                <div className="flex items-center justify-center space-x-2 text-xs text-slate-500">
                  <Loader2 className="w-3.5 h-3.5 animate-spin text-sky-500" />
                  <span>Đang chờ xác nhận giao dịch…</span>
                </div>
              )}
            </>
          )}
        </div>
    </Modal>
  );
}

function CopyRow({ label, value, copied, onCopy, mono, highlight }) {
  return (
    <div className="flex items-center justify-between">
      <span className="text-slate-500">{label}</span>
      <button
        type="button"
        onClick={onCopy}
        className={`inline-flex min-h-11 items-center space-x-1 font-semibold rounded-lg px-2 py-1 transition ${
          highlight ? 'bg-sky-50 text-sky-700 hover:bg-sky-100' : 'text-slate-800 hover:bg-slate-100'
        } ${mono ? 'font-mono' : ''}`}
      >
        <span>{value || '—'}</span>
        {copied ? <Check className="w-3.5 h-3.5 text-emerald-600" /> : <Copy className="w-3.5 h-3.5" />}
      </button>
    </div>
  );
}
