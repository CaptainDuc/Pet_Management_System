import { Image, Text } from 'react-native';
import { S, money } from './theme';
import { paymentStatusLabel } from './petPresentation';

export default function VietQrDetails({ order, status }) {
  return <>
    {order.qrUrl ? <Image source={{ uri: order.qrUrl }} resizeMode="contain" style={{ height: 260, width: '100%' }} /> : null}
    <Text selectable style={S.body}>Ngân hàng: {order.bankInfo?.bankCode || '—'}</Text>
    <Text selectable style={S.body}>Tài khoản: {order.bankInfo?.accountNumber || '—'}</Text>
    <Text selectable style={S.body}>Người nhận: {order.bankInfo?.accountName || '—'}</Text>
    <Text selectable style={S.label}>Nội dung: {order.orderCode}</Text>
    <Text selectable style={S.label}>Số tiền còn cần chuyển: {money(order.amount)}</Text>
    <Text selectable style={S.body}>Trạng thái: {paymentStatusLabel(status)}</Text>
    <Text selectable style={S.body}>Ứng dụng tự kiểm tra giao dịch mỗi 5 giây khi màn hình này đang mở.</Text>
  </>;
}
