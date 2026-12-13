import { showAppointmentPaymentStatus } from './appointmentLifecycle';
import { Text, View } from 'react-native';
import { S, money } from './theme';

export default function PaymentSummary({ source }) {
  const total = Number(source.totalAmount || 0);
  const discount = Number(source.discountAmount ?? -(source.items || []).reduce((sum, i) => sum + Math.min(0, Number(i.subtotal || 0)), 0));
  const p = source.payment;
  const paid = Number(p?.paidAmount ?? (source.paymentStatus === 'PAID' || source.status === 'PAID' ? total : 0));
  return <View style={{ gap: 10 }}>
    {[['Tiền dịch vụ', total + discount], ['Ưu đãi', -discount], ['Tổng cộng', total], ['Đã nhận (sau hoàn tiền)', paid],
      ...(Number(p?.refundedAmount) > 0 ? [['Đã hoàn', Number(p.refundedAmount)]] : []),
      ...(showAppointmentPaymentStatus(source) ? [['Còn phải thanh toán', Number(p?.remainingAmount ?? Math.max(0, total - paid))]] : [])].map(([label, value]) =>
      <View key={label} style={[S.row, { alignItems: 'flex-start' }]}><Text style={[S.body, { flex: 1 }]}>{label}</Text><Text style={[S.label, { textAlign: 'right', flexShrink: 1 }]}>{money(value)}</Text></View>)}
    {p?.reviewRequired && <Text accessibilityRole="alert" style={S.body}>Có khoản đang chờ đối soát hoặc hoàn tiền. Vui lòng không chuyển thêm tiền; cơ sở sẽ kiểm tra và hỗ trợ bạn.</Text>}
  </View>;
}
