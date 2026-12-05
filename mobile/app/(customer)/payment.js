import { useEffect, useState } from 'react';
import { Image, Text, View } from 'react-native';
import { useLocalSearchParams, router } from 'expo-router';
import api from '../../src/api/client';
import { S, money } from '../../src/theme';
import { Button, Message, Page } from '../../src/ui';
import { bookingStatusLabel, paymentStatusLabel } from '../../src/petPresentation';
import PaymentSummary from '../../src/PaymentSummary';

export default function Payment() {
  const { bookingId } = useLocalSearchParams();
  const [booking, setBooking] = useState(null);
  const [order, setOrder] = useState(null);
  const [status, setStatus] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => {
    let active = true;
    setBooking(null); setOrder(null); setStatus(''); setError(''); setLoading(true);
    if (!bookingId) { setError('Chưa chọn lịch hẹn. Vui lòng quay lại danh sách lịch hẹn.'); setLoading(false); return; }
    api.get(`/bookings/${bookingId}`).then(value => { if (active) setBooking(value); }).catch(err => { if (active) setError(err.message); }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [bookingId]);
  useEffect(() => {
    if (!order?.orderCode) return;
    let active = true;
    let checking = false;
    const poll = async () => {
      if (checking) return;
      checking = true;
      try {
        const result = await api.get(`/orders/${encodeURIComponent(order.orderCode)}/status`);
        if (!active) return;
        setStatus(result.status);
        setOrder(old => ({ ...old, amount: result.remainingAmount, qrUrl: result.qrUrl }));
        const current = await api.get(`/bookings/${bookingId}`);
        if (active) {
          setBooking(current); setError('');
          if (['PAID', 'CANCELLED', 'EXPIRED', 'REFUNDED'].includes(result.status)) clearInterval(timer);
        }
      } catch (err) { if (active) setError(err.message); }
      finally { checking = false; }
    };
    const timer = setInterval(poll, 5000);
    return () => { active = false; clearInterval(timer); };
  }, [order?.orderCode, bookingId]);
  const create = async () => {
    setBusy(true); setError('');
    try {
      const result = await api.post('/payments/create', { amount: Number(booking.totalAmount), bookingId: booking.id,
        invoiceCode: booking.id.slice(0, 8), description: `Thanh toan lich hen ${booking.id.slice(0, 8)}` });
      setOrder(result); setStatus(result.status);
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  return <Page title="Thanh toán VietQR" subtitle="Chuyển đúng số tiền và nội dung để hệ thống tự đối soát.">
    <Message loading={loading} error={error && !booking ? error : null} />
    {booking && <View style={[S.card, { gap: 12 }]}>
      <Text style={S.heading}>{booking.petName} · {money(booking.totalAmount)}</Text>
      <Text style={S.body}>Trạng thái lịch: {bookingStatusLabel(booking.status)} · Thanh toán: {paymentStatusLabel(booking.paymentStatus)}</Text>
      <PaymentSummary source={booking} />
      {booking.payment?.reviewRequired || status === 'REFUND_REVIEW' ? <Text style={S.body}>Giao dịch cần được cơ sở đối soát. Bạn có thể theo dõi kết quả tại chi tiết lịch hẹn.</Text>
        : booking.paymentStatus === 'REFUNDED' || status === 'REFUNDED' ? <Text style={S.label}>Cơ sở đã ghi nhận hoàn tiền cho lịch này.</Text>
        : ['CANCELLED', 'NO_SHOW', 'EXPIRED'].includes(status) || ['CANCELLED', 'NO_SHOW'].includes(booking.status) ? <Text style={S.body}>Lịch hẹn đã đóng. Vui lòng liên hệ cơ sở nếu cần hỗ trợ thanh toán.</Text>
        : status === 'CONFIRMING' ? <Text accessibilityLiveRegion="polite" style={S.body}>Đã nhận giao dịch, đang cập nhật lịch hẹn. Vui lòng không chuyển thêm tiền.</Text>
        : booking.paymentStatus === 'PAID' || status === 'PAID' ? <>
        <Text style={S.label}>Đã nhận thanh toán cho lịch hẹn của bé.</Text>
        <Button title="Về lịch hẹn" onPress={() => router.replace('/(customer)/appointments')} />
      </> : !order ? <Button title={busy ? 'Đang tạo mã...' : 'Tạo mã VietQR'} disabled={busy} onPress={create} /> : <>
        {order.qrUrl ? <Image source={{ uri: order.qrUrl }} resizeMode="contain" style={{ height: 260, width: '100%' }} /> : null}
        <Text style={S.body}>Ngân hàng: {order.bankInfo?.bankCode || '—'}</Text>
        <Text style={S.body}>Tài khoản: {order.bankInfo?.accountNumber || '—'}</Text>
        <Text style={S.body}>Người nhận: {order.bankInfo?.accountName || '—'}</Text>
        <Text style={S.label}>Nội dung: {order.orderCode}</Text>
        <Text style={S.label}>Số tiền còn cần chuyển: {money(order.amount)}</Text>
        <Text style={S.body}>Trạng thái: {paymentStatusLabel(status)}</Text>
        <Text style={S.body}>Ứng dụng tự kiểm tra giao dịch mỗi 5 giây khi màn hình này đang mở.</Text>
      </>}
      {error ? <Text style={S.error}>{error}</Text> : null}
    </View>}
  </Page>;
}
