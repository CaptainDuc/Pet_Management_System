import { useCallback, useRef, useState } from 'react';
import { AppState, Text, View } from 'react-native';
import { useFocusEffect } from 'expo-router';
import api from './api/client';
import { C, S, dateLabel, money } from './theme';
import { Badge, Button, Message } from './ui';
import VietQrDetails from './VietQrDetails';

const labels = {
  PENDING: 'Chờ xác nhận', CONFIRMED: 'Chờ thanh toán', READY_FOR_PICKUP: 'Chờ nhận hàng',
  COMPLETED: 'Đã nhận hàng', CANCELLED: 'Đã hủy',
};

export default function ShopOrders({ onBrowse }) {
  const [orders, setOrders] = useState(null);
  const [error, setError] = useState('');
  const [qr, setQr] = useState(null);
  const [cancelId, setCancelId] = useState('');
  const [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);
  const refresh = () => setReload(n => n + 1);
  const lock = useRef(false);

  useFocusEffect(useCallback(() => {
    let active = true;
    let checking = false;
    async function poll() {
      if (checking || lock.current) return;
      checking = true;
      try {
        if (qr?.orderCode) {
          const info = await api.get('/orders/' + encodeURIComponent(qr.orderCode) + '/status');
          if (!active) return;
          // Hide the QR as soon as the bank has received funds, even while Core is updating.
          setQr(current => current?.orderCode !== qr.orderCode ? current
            : { ...current, amount: info.remainingAmount, qrUrl: info.qrUrl, status: info.status });
        }
        const list = await api.get('/shop/orders?mine=true');
        if (active && !lock.current) {
          setOrders(list); setError('');
          setQr(current => current && list.some(({ order }) =>
            order.id === current.productOrderId && order.status === 'CONFIRMED') ? current : null);
        }
      } catch (err) {
        if (active) setError(err.message + (qr ? ' Nếu đã chuyển tiền, vui lòng không chuyển lại.' : ''));
      } finally { checking = false; }
    }
    poll();
    const timer = setInterval(poll, qr?.orderCode ? 5000 : 15000);
    const subscription = AppState.addEventListener('change', state => { if (state === 'active') poll(); });
    return () => { active = false; clearInterval(timer); subscription.remove(); };
  }, [reload, qr?.orderCode]));

  async function act(order, cancel) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true); setError(''); setCancelId('');
    try {
      if (cancel) {
        await api.post('/shop/orders/' + order.id + '/cancel');
        refresh();
      } else {
        // Even an add-on is paid separately. The payment target must never be the booking.
        const data = await api.post('/payments/create', { orderId: order.id, description: 'Pet Shop ' + order.pickupCode });
        setQr({ ...data, productOrderId: order.id });
      }
    } catch (err) { setError(err.message); }
    finally { lock.current = false; setBusy(false); }
  }

  return <>
    <Button title="Cập nhật đơn hàng" secondary icon="refresh" onPress={refresh} disabled={busy} />
    <Message loading={!orders && !error} error={error} retry={refresh} empty={orders?.length === 0 && 'Đơn mua riêng và mua kèm lịch hẹn sẽ xuất hiện ở đây.'}
      emptyTitle="Chưa có đơn hàng" icon="bag-outline" actionTitle="Chọn sản phẩm" onAction={onBrowse} />
    {orders?.map(({ order: o, items }) => {
      const paying = qr?.productOrderId === o.id;
      const review = o.paymentStatus === 'REFUND_REVIEW' || o.receivedAmount > o.totalAmount;
      return <View key={o.id} style={S.card}>
        <Badge title={labels[o.status]} tone={o.status === 'PENDING' ? 'warm' : 'blue'} />
        <Text selectable style={S.heading}>Mã nhận {o.pickupCode}</Text>
        <Text style={S.body}>{dateLabel(o.createdAt)}{o.petName ? ' · ' + o.petName : ''}{'\n'}
          {o.bookingId ? 'Mua kèm BK-' + o.bookingId.slice(0,8).toUpperCase() : 'Mua riêng tại phòng khám'}</Text>
        {items.map(i => <View key={i.variantId} style={S.row}>
          <Text style={[S.body,{ flex:1 }]}>{i.quantity} × {i.productName} · {i.variantLabel}</Text><Text style={S.label}>{money(i.subtotal)}</Text>
        </View>)}
        <View style={[S.row,{ borderTopWidth:1, borderColor:C.border, paddingTop:10 }]}>
          <Text style={S.label}>{o.paymentStatus === 'PAID' ? 'Đã thanh toán' : 'Tổng cộng'}</Text><Text style={S.heading}>{money(o.totalAmount)}</Text>
        </View>
        {o.receivedAmount > 0 && o.paymentStatus !== 'PAID' && <Text style={S.body}>Đã chuyển {money(o.receivedAmount)}</Text>}
        {o.status === 'PENDING' && <Text style={S.body}>Nhân viên sẽ kiểm tra đủ hàng trước khi bạn thanh toán VietQR.</Text>}
        {o.status === 'READY_FOR_PICKUP' && <Text style={S.label}>Đưa mã nhận cho nhân viên tại quầy để lấy sản phẩm.</Text>}
        {review && <Text style={S.error}>Vui lòng liên hệ quầy để đối soát. Không chuyển thêm tiền.</Text>}
        {o.status === 'CONFIRMED' && !review && (paying ? <>
          {['CONFIRMING','PAID'].includes(qr.status) ? <Text style={S.label}>Đã nhận giao dịch, đang cập nhật đơn. Vui lòng không chuyển thêm.</Text>
            : !['PENDING','PARTIALLY_PAID'].includes(qr.status) ? <Text style={S.error}>Mã QR đã đóng. Không chuyển thêm tiền. Vui lòng liên hệ phòng khám.</Text>
            : !error && <VietQrDetails order={qr} status={qr.status} />}
          <Button title="Đóng thông tin chuyển khoản" secondary onPress={() => setQr(null)} />
        </> : <Button disabled={busy || !!qr} title="Thanh toán VietQR" onPress={() => act(o,false)} />)}
        {['PENDING','CONFIRMED'].includes(o.status) && !paying && o.paymentStatus === 'UNPAID' &&
          (cancelId === o.id ? <>
            <Text style={S.error}>Chỉ hủy nếu chưa chuyển khoản. Bạn muốn hủy đơn này?</Text>
            <Button title="Xác nhận hủy đơn" disabled={busy} onPress={() => act(o,true)} />
            <Button secondary title="Giữ đơn" onPress={() => setCancelId('')} />
          </> : <Button secondary title="Hủy đơn" disabled={busy} onPress={() => setCancelId(o.id)} />)}
      </View>;
    })}
  </>;
}
