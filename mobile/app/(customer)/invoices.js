import { useCallback, useRef, useState } from 'react';
import { Text, View } from 'react-native';
import { useFocusEffect, useLocalSearchParams } from 'expo-router';
import * as Print from 'expo-print';
import * as Sharing from 'expo-sharing';
import api, { rows } from '../../src/api/client';
import { S, money } from '../../src/theme';
import { Button, Choice, Message, Page } from '../../src/ui';
import { invoiceStatusLabel } from '../../src/petPresentation';
import PaymentSummary from '../../src/PaymentSummary';

export default function Invoices() {
  const { bookingId } = useLocalSearchParams();
  const [invoices, setInvoices] = useState([]);
  const [selected, setSelected] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [missing, setMissing] = useState(false);
  const request = useRef(0);
  const load = useCallback(async () => {
    const sequence = ++request.current;
    setMissing(false);
    setLoading(true); setError(''); setSelected(null); setInvoices([]);
    try {
      if (bookingId) {
        const invoice = await api.get(`/invoices/by-booking/${bookingId}`);
        if (sequence !== request.current) return;
        setInvoices([invoice]); setSelected(invoice);
      } else {
        const first = await api.get('/invoices?size=50');
        const rest = await Promise.all(Array.from({ length: Math.max(0, (first.totalPages || 1) - 1) }, (_, page) => api.get(`/invoices?size=50&page=${page + 1}`)));
        if (sequence !== request.current) return;
        setInvoices([first, ...rest].flatMap(rows));
      }
    }
    catch (err) {
      if (sequence !== request.current) return;
      if (err.status === 404 && bookingId) setMissing(true);
      else setError(err.message);
    }
    finally { if (sequence === request.current) setLoading(false); }
  }, [bookingId]);
  const pdf = async invoice => {
    try {
      const escape = value => String(value ?? '').replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char]);
      const lines = (invoice.items || []).map(item => `<tr><td>${escape(item.description)}</td><td>${escape(item.quantity)}</td><td>${money(item.subtotal)}</td></tr>`).join('');
      const html = `<html><head><meta charset="utf-8"><style>body{font-family:sans-serif;color:#273172;padding:28px}table{width:100%;border-collapse:collapse}td,th{padding:12px;border-bottom:1px solid #dce5f0;text-align:left}</style></head><body><h1>PetCare Studio · Hóa đơn ${escape(invoice.invoiceNumber)}</h1><p>Trạng thái: ${escape(invoiceStatusLabel(invoice.status))}</p><table><tr><th>Dịch vụ</th><th>Số lượng</th><th>Thành tiền</th></tr>${lines}</table><h2>Tổng cộng: ${money(invoice.totalAmount)}</h2><p>Đã nhận (sau hoàn tiền): ${money(invoice.payment?.paidAmount || 0)}</p><p>Đã hoàn: ${money(invoice.payment?.refundedAmount || 0)}</p><p>Còn phải thanh toán: ${money(invoice.payment?.remainingAmount || 0)}</p>${invoice.payment?.reviewRequired ? '<p>Đang chờ đối soát / hoàn tiền.</p>' : ''}</body></html>`;
      const file = await Print.printToFileAsync({ html });
      await Sharing.shareAsync(file.uri, { mimeType: 'application/pdf', dialogTitle: 'Lưu hoặc chia sẻ hóa đơn PDF' });
    } catch (err) { setError(err.message); }
  };
  useFocusEffect(useCallback(() => { load(); return () => { request.current++; }; }, [load]));
  return <Page title="Hóa đơn" subtitle="Khoản đã thu và chi tiết dịch vụ của bạn.">
    <Message loading={loading} error={error} emptyTitle={missing ? 'Chưa có hóa đơn cho lịch này' : 'Hóa đơn của bạn sẽ ở đây'} empty={!loading && !invoices.length ? missing ? 'Cơ sở chưa phát hành hóa đơn cho lịch này. Bạn có thể xem lại sau khi dịch vụ hoàn tất.' : 'Sau mỗi lần sử dụng dịch vụ, bạn có thể xem chi tiết và lưu hóa đơn tại đây.' : null} icon="receipt-outline" retry={load} />
    {invoices.map(item => <Choice key={item.id} title={item.invoiceNumber || 'Hóa đơn'}
      detail={`${money(item.totalAmount)} · ${invoiceStatusLabel(item.status)}`} selected={selected?.id === item.id} onPress={() => setSelected(item)} />)}
    {selected && <View style={[S.card, { gap: 12 }]}><Text style={S.heading}>{selected.invoiceNumber}</Text>
      <Text style={S.body}>Trạng thái: {invoiceStatusLabel(selected.status)}</Text>
      <PaymentSummary source={selected} />
      {(selected.items || []).map((item, index) => <View key={index} style={S.row}><Text style={[S.body, { flex: 1 }]}>{item.description} × {item.quantity}</Text><Text style={S.label}>{money(item.subtotal)}</Text></View>)}
      <Text style={S.heading}>Tổng cộng: {money(selected.totalAmount)}</Text>
      <Button title="Lưu / chia sẻ PDF" onPress={() => pdf(selected)} />
      <Button title="Đóng" secondary onPress={() => setSelected(null)} />
    </View>}
  </Page>;
}
