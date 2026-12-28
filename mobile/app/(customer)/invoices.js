import { useCallback, useRef, useState } from 'react';
import { Platform, Text, View } from 'react-native';
import { useFocusEffect, useLocalSearchParams } from 'expo-router';
import * as Print from 'expo-print';
import { File, Paths } from 'expo-file-system';
import { invoiceDocument } from '../../src/invoiceDocument.mjs';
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
  const exporting = useRef(false);
  const pdf = async (invoice, print = false) => {
    if (exporting.current) return;
    exporting.current = true;
    setError('');
    try {
      const html = invoiceDocument(invoice, invoiceStatusLabel(invoice.status), money);
      if (Platform.OS === 'web') {
        const preview = window.open('', '_blank');
        if (!preview) throw new Error('Cho phép mở cửa sổ in để lưu hóa đơn PDF.');
        preview.opener = null;
        preview.document.write(html);
        preview.document.close();
        preview.focus();
        preview.print();
        return;
      }
      if (print || !(await Sharing.isAvailableAsync())) {
        await Print.printAsync({ html });
        return;
      }
      const android = Platform.OS === 'android';
      const result = await Print.printToFileAsync({ html, base64: android });
      let uri = result.uri;
      if (android && result.base64) {
        // Expo Go scopes Sharing to this project's cache, while Print uses the host cache.
        const copy = new File(Paths.cache, 'PetCare-' + Date.now() + '.pdf');
        copy.create();
        copy.write(result.base64, { encoding: 'base64' });
        uri = copy.uri;
      }
      if (!uri) throw new Error('Không tạo được tệp PDF. Vui lòng thử in hóa đơn.');
      await Sharing.shareAsync(uri, { mimeType: 'application/pdf', UTI: 'com.adobe.pdf',
        dialogTitle: 'Lưu hoặc chia sẻ hóa đơn PDF' });
    } catch (err) {
      setError(Platform.OS === 'web' ? err.message :
        'Không thể xuất hoặc chia sẻ tệp. Bạn có thể chọn In hóa đơn để thử lại.');
    } finally {
      exporting.current = false;
    }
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
      <Button title={Platform.OS === 'web' ? 'In hoặc lưu PDF' : 'Lưu / chia sẻ PDF'} onPress={() => pdf(selected)} />
      {Platform.OS !== 'web' && <Button title="In hóa đơn" secondary onPress={() => pdf(selected, true)} />}
      <Button title="Đóng" secondary onPress={() => setSelected(null)} />
    </View>}
  </Page>;
}
