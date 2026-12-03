import { useCallback, useState } from 'react';
import { Alert, BackHandler, Pressable, Text, View } from 'react-native';
import { router, useFocusEffect } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { C, S, dateLabel, localDate, money } from '../../src/theme';
import { Badge, Button, Choice, Message, Page } from '../../src/ui';
import { bookingStatusLabel, paymentStatusLabel } from '../../src/petPresentation';

export default function Appointments() {
  const [bookings, setBookings] = useState([]);
  const [selected, setSelected] = useState(null);
  const [options, setOptions] = useState([]);
  const [timeKey, setTimeKey] = useState('');
  const [newSlot, setNewSlot] = useState(null);
  const [date, setDate] = useState(localDate());
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [filter, setFilter] = useState('active');
  const load = useCallback(async () => {
    setLoading(true); setError('');
    try { setBookings(rows(await api.get('/bookings?size=50'))); }
    catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  useFocusEffect(useCallback(() => {
    const listener = BackHandler.addEventListener('hardwareBackPress', () => {
      if (busy) return true;
      if (selected) { setSelected(null); return true; }
      return false;
    });
    return () => listener.remove();
  }, [selected, busy]));
  const showOptions = async (booking, item, day = date) => {
    setBusy(true); setError(''); setOptions([]); setNewSlot(null); setTimeKey('');
    try {
      const result = await api.get(`/bookings/${booking.id}/items/${item.id}/slots`, { params: { date: day } });
      setOptions((result?.staff || []).flatMap(group => (group.slots || []).filter(slot => slot.available)
        .map(slot => ({ ...slot, staffName: group.staffName, branchId: group.branchId, branchName: group.branchName }))));
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const reschedule = async () => {
    const item = selected?.items?.[0];
    if (!newSlot || !item) return;
    setBusy(true); setError('');
    try {
      await api.post(`/bookings/${selected.id}/items/${item.id}/reschedule`, { expectedSlotId: item.timeSlotId, timeSlotId: newSlot.slotId });
      setSelected(null); setOptions([]); await load();
      Alert.alert('Đã gửi yêu cầu đổi lịch', 'Lịch hẹn quay về trạng thái chờ lễ tân xác nhận.');
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const cancel = booking => Alert.alert('Hủy lịch hẹn?', 'Bạn muốn hủy lịch này?', [
    { text: 'Giữ lịch' }, { text: 'Hủy lịch', style: 'destructive', onPress: async () => {
      setBusy(true); setError('');
      try { await api.post(`/bookings/${booking.id}/cancel`, { reason: 'Khách hàng hủy trên ứng dụng Android' }); setSelected(null); await load(); }
      catch (err) { setError(err.message); }
      finally { setBusy(false); }
    } },
  ]);
  const sorted = [...bookings].sort((a, b) => Date.parse(a.items?.[0]?.startTime || 0) - Date.parse(b.items?.[0]?.startTime || 0));
  const upcoming = sorted.filter(item => !['COMPLETED', 'CANCELLED', 'NO_SHOW'].includes(item.status));
  const history = sorted.filter(item => ['COMPLETED', 'CANCELLED', 'NO_SHOW'].includes(item.status)).reverse();
  const keyFor = slot => `${slot.startTime}/${slot.branchId || ''}`;
  const times = [...new Map(options.map(slot => [keyFor(slot), slot])).values()];
  const list = items => items.map(item => <Pressable key={item.id} accessibilityRole="button" accessibilityLabel={`Xem lịch hẹn của ${item.petName || 'bé cưng'}`} onPress={() => { setSelected(item); setOptions([]); setError(''); }} style={({ pressed }) => [S.card, { gap: 12 }, pressed && { backgroundColor: C.selected }]}>
    <Badge title={bookingStatusLabel(item.status)} tone={item.status === 'PENDING' ? 'warm' : ['CANCELLED', 'NO_SHOW'].includes(item.status) ? 'muted' : 'blue'} />
    <Text style={S.heading}>{item.petName || 'Bé cưng'}</Text><Text style={S.body}>{item.items?.[0]?.serviceName || 'Dịch vụ chăm sóc'}</Text>
    <Text style={S.label}>{dateLabel(item.items?.[0]?.startTime)}</Text>
    <View style={[S.row, { borderTopWidth: 1, borderTopColor: C.border, paddingTop: 12 }]}><Text style={[S.body, { flex: 1 }]}>{paymentStatusLabel(item.paymentStatus)}</Text><Text style={S.label}>{money(item.totalAmount)}</Text></View>
  </Pressable>);
  return <Page scrollKey={selected?.id || filter} title="Lịch hẹn của tôi" subtitle="Theo dõi lịch sắp tới và những lần đã chăm sóc.">
    <Message loading={loading} error={error && !selected ? error : null} retry={load} />
    {!loading && !selected && <>
      <View accessibilityRole="tablist" style={{ flexDirection: 'row', gap: 6, backgroundColor: '#E7EEF8', padding: 5, borderRadius: 18 }}>
        {[{ value: 'active', title: 'Đang theo dõi' }, { value: 'history', title: 'Lịch sử' }].map(item => <Pressable key={item.value} accessibilityRole="tab" aria-selected={filter === item.value} onPress={() => setFilter(item.value)} style={{ flex: 1, minHeight: 48, justifyContent: 'center', alignItems: 'center', borderRadius: 13, backgroundColor: filter === item.value ? C.white : 'transparent' }}><Text style={S.label}>{item.title}</Text></Pressable>)}
      </View>
      {(filter === 'active' ? upcoming : history).length ? list(filter === 'active' ? upcoming : history) : <Message emptyTitle={filter === 'active' ? 'Chưa có lịch hẹn đang theo dõi' : 'Chưa có lịch sử chăm sóc'} empty="Những buổi hẹn của bé sẽ được lưu ở đây để bạn dễ dàng theo dõi." icon="calendar-outline" />}
    </>}
    {selected && <Button title="Về danh sách lịch hẹn" secondary icon="arrow-back-outline" onPress={() => setSelected(null)} />}
    {selected && <View style={[S.card, { gap: 12 }]}>
      <Text style={S.heading}>Chi tiết lịch hẹn</Text>
      <Text style={S.body}>Thú cưng: {selected.petName}</Text>
      {(selected.items || []).map(item => <Text key={item.id} style={S.body}>{item.serviceName} · {dateLabel(item.startTime)} · {item.staffName || item.preferredStaffName || 'Chờ phân công'}</Text>)}
      <Badge title={bookingStatusLabel(selected.status)} tone={selected.status === 'PENDING' ? 'warm' : 'blue'} />
      <Text style={S.body}>Thanh toán: {paymentStatusLabel(selected.paymentStatus)} · {money(selected.totalAmount)}</Text>
      {selected.notes ? <Text style={S.body}>Ghi chú: {selected.notes}</Text> : null}
      {error ? <Text style={S.error}>{error}</Text> : null}
      {!['COMPLETED', 'CANCELLED', 'NO_SHOW'].includes(selected.status) && selected.items?.[0] ? <>
        <Text style={S.label}>Đổi lịch trước giờ hẹn ít nhất 30 phút</Text>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>{Array.from({ length: 7 }, (_, index) => { const d = new Date(); d.setDate(d.getDate() + index); const day = localDate(d); return <Choice key={day} title={`${day.slice(8)}/${day.slice(5, 7)}`} selected={date === day} onPress={() => { setDate(day); showOptions(selected, selected.items[0], day); }} />; })}</View>
        {busy ? <Message loading /> : options.length ? <>
          <Text style={S.label}>Chọn giờ phù hợp</Text>
          {times.map(slot => <Choice key={keyFor(slot)} title={dateLabel(slot.startTime)} detail={slot.branchName} selected={timeKey === keyFor(slot)} onPress={() => { setTimeKey(keyFor(slot)); setNewSlot(null); }} />)}
          {timeKey ? <><Text style={S.label}>Chọn người phụ trách</Text>{options.filter(slot => keyFor(slot) === timeKey).map(slot =>
            <Choice key={slot.slotId} title={slot.staffName || 'Người phụ trách'} selected={newSlot?.slotId === slot.slotId} onPress={() => setNewSlot(slot)} />)}</> : null}
        </> : <Text style={S.body}>Chọn ngày để xem giờ còn trống.</Text>}
        {newSlot ? <Button title={busy ? 'Đang đổi...' : 'Xác nhận đổi lịch'} disabled={busy} onPress={reschedule} /> : null}
        <Button title="Hủy lịch" secondary disabled={busy} onPress={() => cancel(selected)} />
      </> : null}
      {selected.paymentStatus !== 'PAID' && selected.status !== 'CANCELLED' ? <Button title="Thanh toán VietQR" onPress={() => router.push({ pathname: '/(customer)/payment', params: { bookingId: selected.id } })} /> : null}
      <Button title="Xem hóa đơn" secondary onPress={() => router.push('/(customer)/invoices')} />
      <Button title="Đóng chi tiết" secondary onPress={() => setSelected(null)} />
    </View>}
    <Button title="Đặt lịch mới" icon="add-outline" onPress={() => router.push('/(customer)/booking')} />
  </Page>;
}
