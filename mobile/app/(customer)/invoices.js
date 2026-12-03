import { useCallback, useState } from 'react';
import { Text, View } from 'react-native';
import { useFocusEffect } from 'expo-router';
import * as Print from 'expo-print';
import * as Sharing from 'expo-sharing';
import api, { rows } from '../../src/api/client';
import { S, money } from '../../src/theme';
import { Button, Choice, Message, Page } from '../../src/ui';
import { invoiceStatusLabel } from '../../src/petPresentation';

export default function Invoices() {
  const [invoices, setInvoices] = useState([]);
  const [selected, setSelected] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const load = useCallback(async () => {
    setLoading(true); setError('');
    try { setInvoices(rows(await api.get('/invoices?size=50'))); }
    catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  const pdf = async invoice => {
    try {
      const escape = value => String(value ?? '').replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[char]);
      const lines = (invoice.items || []).map(item => `<tr><td>${escape(item.description)}</td><td>${escape(item.quantity)}</td><td>${money(item.subtotal)}</td></tr>`).join('');
      const html = `<html><head><meta charset="utf-8"><style>body{font-family:sans-serif;color:#273172;padding:28px}table{width:100%;border-collapse:collapse}td,th{padding:12px;border-bottom:1px solid #dce5f0;text-align:left}</style></head><body><h1>PetCare · Hóa đơn ${escape(invoice.invoiceNumber)}</h1><p>Trạng thái: ${escape(invoice.status)}</p><table><tr><th>Dịch vụ</th><th>Số lượng</th><th>Thành tiền</th></tr>${lines}</table><h2>Tổng cộng: ${money(invoice.totalAmount)}</h2></body></html>`;
      const file = await Print.printToFileAsync({ html });
      await Sharing.shareAsync(file.uri, { mimeType: 'application/pdf', dialogTitle: 'Lưu hoặc chia sẻ hóa đơn PDF' });
    } catch (err) { setError(err.message); }
  };
  useFocusEffect(useCallback(() => { load(); }, [load]));
  return <Page title="Hóa đơn" subtitle="Khoản đã thu và chi tiết dịch vụ của bạn.">
    <Message loading={loading} error={error} emptyTitle="Hóa đơn của bạn sẽ ở đây" empty={!loading && !invoices.length ? 'Sau mỗi lần sử dụng dịch vụ, bạn có thể xem chi tiết và lưu hóa đơn tại đây.' : null} icon="receipt-outline" retry={load} />
    {invoices.map(item => <Choice key={item.id} title={item.invoiceNumber || 'Hóa đơn'}
      detail={`${money(item.totalAmount)} · ${invoiceStatusLabel(item.status)}`} selected={selected?.id === item.id} onPress={() => setSelected(item)} />)}
    {selected && <View style={[S.card, { gap: 12 }]}><Text style={S.heading}>{selected.invoiceNumber}</Text>
      <Text style={S.body}>Trạng thái: {invoiceStatusLabel(selected.status)}</Text>
      {(selected.items || []).map((item, index) => <View key={index} style={S.row}><Text style={[S.body, { flex: 1 }]}>{item.description} × {item.quantity}</Text><Text style={S.label}>{money(item.subtotal)}</Text></View>)}
      <Text style={S.heading}>Tổng cộng: {money(selected.totalAmount)}</Text>
      <Button title="Lưu / chia sẻ PDF" onPress={() => pdf(selected)} />
      <Button title="Đóng" secondary onPress={() => setSelected(null)} />
    </View>}
  </Page>;
}
