import { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, AppState, BackHandler, Linking, Platform, Pressable, RefreshControl, Text, View } from 'react-native';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { C, S, dateLabel, localDate, money } from '../../src/theme';
import { Badge, Button, Choice, Field, Message, Page } from '../../src/ui';
import { canAddProducts } from '../../../web/src/utils/shop';
import { appointmentProgressLabel } from '../../../web/src/components/appointmentProgress';
import { studioPhone, studioPhoneUrl } from '../../../web/src/utils/studioContact';
import { paymentStatusLabel } from '../../src/petPresentation';
import PaymentSummary from '../../src/PaymentSummary';
import BookingReview from '../../src/BookingReview';
import { appointmentSection, appointmentTimeRange, canChangeAppointment, canChangeAppointmentItem, groupAppointments, isOverdueAppointment, showAppointmentPaymentStatus } from '../../src/appointmentLifecycle';

const hour = value => new Date(value).toLocaleTimeString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit' });
const when = (start, end) => `${dateLabel(start)}${end ? ` – ${localDate(new Date(start)) === localDate(new Date(end)) ? hour(end) : dateLabel(end)}` : ''}`;

function MessageReception({ bookingId }) {
  const [open, setOpen] = useState(false);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [sent, setSent] = useState(false);
  async function send() {
    if (busy || !text.trim()) return;
    setBusy(true); setError('');
    try {
      await api.post(`/bookings/${bookingId}/report`, { message: text.trim() });
      setText(''); setOpen(false); setSent(true);
    } catch (err) { setError(err.message || 'Chưa gửi được lời nhắn. Vui lòng thử lại.'); }
    finally { setBusy(false); }
  }
  if (!open) return <>
    <Button title="Nhắn lễ tân" secondary icon="chatbubble-outline" onPress={() => { setSent(false); setOpen(true); }} />
    {sent && <Text accessibilityLiveRegion="polite" style={S.body}>Đã gửi lời nhắn đến lễ tân.</Text>}
  </>;
  return <>
    <Field label="Lời nhắn cho lễ tân" value={text} onChangeText={setText} multiline maxLength={2000} editable={!busy} />
    {error ? <Text accessibilityRole="alert" style={S.error}>{error}</Text> : null}
    <Button title={busy ? 'Đang gửi…' : 'Gửi lời nhắn'} disabled={busy || !text.trim()} onPress={send} />
    <Button title="Để sau" secondary disabled={busy} onPress={() => { setError(''); setOpen(false); }} />
  </>;
}

export default function Appointments() {
  const { createdBookingId, appointmentId } = useLocalSearchParams();
  const [opening, setOpening] = useState(false);
  const [linkError, setLinkError] = useState('');
  const lastTarget = useRef('');
  const [lastCreated, setLastCreated] = useState('');
  const [bookings, setBookings] = useState([]);
  const [selected, setSelected] = useState(null);
  const [movingItemId, setMovingItemId] = useState('');
  const [options, setOptions] = useState([]);
  const [timeKey, setTimeKey] = useState('');
  const [newSlot, setNewSlot] = useState(null);
  const [date, setDate] = useState(localDate());
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [filter, setFilter] = useState('upcoming');
  const [now, setNow] = useState(Date.now());
  const loadVersion = useRef(0);
  const load = useCallback(async (quiet = false) => {
    const version = ++loadVersion.current;
    if (!quiet) { setLoading(true); setError(''); }
    try {
      const first = await api.get('/bookings?page=0&size=50');
      const all = [...rows(first)];
      for (let page = 1; page < (first.totalPages || 1); page++) {
        all.push(...rows(await api.get(`/bookings?page=${page}&size=50`)));
      }
      if (version !== loadVersion.current) return;
      setBookings(all); setNow(Date.now()); setError('');
      setSelected(current => current ? all.find(item => item.id === current.id) || null : null);
    }
    catch (err) { if (version === loadVersion.current) setError(err.message); }
    finally { if (version === loadVersion.current) setLoading(false); }
  }, []);
  useEffect(() => {
    if (createdBookingId) {
      setSelected(null); setFilter('upcoming'); setLastCreated(createdBookingId); setNow(Date.now());
      router.setParams({ createdBookingId: '' });
    }
  }, [createdBookingId]);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  useFocusEffect(useCallback(() => {
    if (!appointmentId) return;
    let active = true;
    lastTarget.current = appointmentId;
    setOpening(true); setSelected(null); setLinkError(''); setOptions([]); setMovingItemId('');
    api.get(`/bookings/${encodeURIComponent(appointmentId)}`).then(booking => {
      if (active) { setSelected(booking); setFilter(appointmentSection(booking)); }
    }).catch(err => {
      if (active) setLinkError(err.status === 404 ? 'Lịch hẹn không còn tồn tại hoặc bạn không có quyền xem.' : err.message);
    }).finally(() => { if (active) { setOpening(false); router.setParams({ appointmentId: '' }); } });
    return () => { active = false; };
  }, [appointmentId]));
  useFocusEffect(useCallback(() => {
    const listener = BackHandler.addEventListener('hardwareBackPress', () => {
      if (busy) return true;
      if (selected) { setSelected(null); return true; }
      return false;
    });
    return () => listener.remove();
  }, [selected, busy]));
  useFocusEffect(useCallback(() => {
    setNow(Date.now());
    const timer = setInterval(() => { setNow(Date.now()); if (!busy) load(true); }, 10_000);
    const state = AppState.addEventListener('change', value => {
      if (value === 'active') { setNow(Date.now()); load(); }
    });
    return () => { clearInterval(timer); state.remove(); };
  }, [load, busy]));
  const showOptions = async (booking, item, day = date) => {
    setBusy(true); setError(''); setOptions([]); setNewSlot(null); setTimeKey('');
    try {
      const result = await api.get(`/bookings/${booking.id}/items/${item.id}/slots`, { params: { date: day } });
      setOptions((result?.staff || []).flatMap(group => (group.slots || []).filter(slot => slot.available)
        .map(slot => ({ ...slot, staffName: group.staffName }))));
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const reschedule = async () => {
    const item = selected?.items?.find(item => item.id === movingItemId);
    if (!newSlot || !item) return;
    setBusy(true); setError('');
    try {
      const result = await api.post(`/bookings/${selected.id}/items/${item.id}/reschedule`, { expectedSlotId: item.timeSlotId, timeSlotId: newSlot.slotId });
      setSelected(null); setOptions([]); await load();
      Alert.alert('Đã đổi lịch hẹn', result.status === 'PENDING' ? 'Giờ hẹn đã cập nhật. Lễ tân sẽ xác nhận người phụ trách.' : 'Giờ hẹn đã cập nhật, trạng thái thanh toán được giữ nguyên.');
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const cancelling = useRef(false);
  const cancel = booking => {
    if (busy || cancelling.current) return;
    const message = `Giờ đã giữ sẽ được trả lại.${['PAID', 'PARTIALLY_PAID'].includes(booking.paymentStatus) ? ' Khoản đã nhận sẽ được đưa vào danh sách đối soát và hoàn tiền. Cơ sở sẽ kiểm tra trước khi hoàn.' : ''}`;
    const confirm = async () => {
      if (cancelling.current) return;
      cancelling.current = true;
      setBusy(true); setError('');
      try {
        await api.post(`/bookings/${booking.id}/cancel`, { reason: 'Khách hàng hủy trên ứng dụng' });
        setSelected(null); await load();
      } catch (err) { setError(err.message); }
      finally { cancelling.current = false; setBusy(false); }
    };
    if (Platform.OS === 'web') {
      if (window.confirm(`Hủy lịch hẹn?\n${message}`)) return confirm();
      return;
    }
    Alert.alert('Hủy lịch hẹn?', message, [
      { text: 'Giữ lịch', style: 'cancel' }, { text: 'Hủy lịch', style: 'destructive', onPress: confirm },
    ]);
  };
  const groups = groupAppointments(bookings, now);
  const expired = selected && isOverdueAppointment(selected, now);
  const justCreated = groups.upcoming.find(b => b.id === lastCreated);
  const addon = booking => canAddProducts(booking) && <Button secondary icon="bag-handle-outline"
    title={'Mua kèm cho ' + (booking.petName || 'bé')} onPress={() => router.navigate({
      pathname: '/(customer)/shop', params: { addon: booking.id },
    })} />;
  const movingItem = selected?.items?.find(item => item.id === movingItemId);
  const editableItems = (selected?.items || []).filter(item => item.timeSlotId && canChangeAppointmentItem(selected, item, now));
  const keyFor = slot => slot.startTime;
  const times = [...new Map(options.map(slot => [keyFor(slot), slot])).values()];
  const list = items => items.map(item => <Pressable key={item.id} accessibilityRole="button" accessibilityLabel={`Xem lịch hẹn của ${item.petName || 'bé cưng'}`} onPress={() => { setSelected(item); setMovingItemId(''); setOptions([]); setError(''); }} style={({ pressed }) => [S.card, { gap: 12 }, pressed && { backgroundColor: C.selected }]}>
    {isOverdueAppointment(item, now) ? <Badge title="Đã qua giờ hẹn" tone="muted" /> :
      <Badge title={appointmentProgressLabel(item)} tone={item.status === 'PENDING' ? 'warm' : ['CANCELLED', 'NO_SHOW'].includes(item.status) ? 'muted' : 'blue'} />}
    <Text style={S.heading}>{item.petName || 'Bé cưng'}</Text><Text style={S.body}>{item.items?.map(service => service.serviceName).filter(Boolean).join(', ') || 'Dịch vụ chăm sóc'}</Text>
    <Text style={S.label}>{when(appointmentTimeRange(item).start, appointmentTimeRange(item).end)}</Text>
    <Text style={S.body}>BK-{item.id.slice(0, 8).toUpperCase()} · {[...new Set(item.items?.map(service => service.staffName).filter(Boolean))].join(', ') || 'Chưa phân công'}</Text>
    <View style={[S.row, { borderTopWidth: 1, borderTopColor: C.border, paddingTop: 12 }]}>{showAppointmentPaymentStatus(item) && <Text style={S.body}>{paymentStatusLabel(item.paymentStatus)}</Text>}<Text style={[S.label, { flex: 1, textAlign: 'right' }]}>{money(item.totalAmount)}</Text></View>
  </Pressable>);
  const book = <Button title="Đặt lịch mới" icon="add-outline" onPress={() => router.push('/(customer)/booking')} />;
  return <Page scrollKey={selected?.id || `${filter}:${lastCreated}`} title="Lịch hẹn của tôi" refreshControl={<RefreshControl refreshing={loading} onRefresh={() => { setLinkError(''); load(); }} tintColor={C.navy} colors={[C.navy]} />}>
    {!selected && !opening && book}
    <Message loading={loading || opening} error={!selected ? linkError || error : null} retry={() => linkError && lastTarget.current ? router.setParams({ appointmentId: lastTarget.current }) : load()} />
    {!loading && !opening && !selected && <>
      {filter === 'upcoming' && addon(justCreated)}
      <View accessibilityRole="tablist" style={{ flexDirection: 'row', gap: 6, backgroundColor: '#E7EEF8', padding: 5, borderRadius: 18 }}>
        {[{ value: 'upcoming', title: 'Sắp tới' }, { value: 'ongoing', title: 'Đang diễn ra' }, { value: 'history', title: 'Lịch sử' }].map(item => <Pressable key={item.value} accessibilityRole="tab" accessibilityLabel={item.title} aria-selected={filter === item.value} onPress={() => setFilter(item.value)} style={{ flex: 1, minHeight: 48, paddingHorizontal: 4, paddingVertical: 8, justifyContent: 'center', alignItems: 'center', borderRadius: 13, backgroundColor: filter === item.value ? C.white : 'transparent' }}><Text style={[S.label, { textAlign: 'center' }]}>{item.title} ({groups[item.value].length})</Text></Pressable>)}
      </View>
      {groups[filter].length ? list(groups[filter]) : <Message emptyTitle={{ upcoming: 'Chưa có lịch hẹn sắp tới', ongoing: 'Không có buổi hẹn đang diễn ra', history: 'Chưa có lịch sử chăm sóc' }[filter]} empty={filter === 'history' ? 'Lịch đã qua giờ hẹn, đã hoàn tất, đã hủy hoặc vắng mặt được lưu tại đây.' : 'Những buổi hẹn của bé sẽ được lưu ở đây để bạn dễ dàng theo dõi.'} icon="calendar-outline" />}
    </>}
    {selected && <Button title="Về danh sách lịch hẹn" secondary disabled={busy} icon="arrow-back-outline" onPress={() => setSelected(null)} />}
    {selected && <View style={[S.card, { gap: 12 }]}>
      <Text style={S.heading}>Chi tiết lịch hẹn</Text>
      <Text style={S.body}>Thú cưng: {selected.petName}</Text>
      <Text style={S.label}>BK-{selected.id.slice(0, 8).toUpperCase()}</Text>
      {(selected.items || []).map(item => <View key={item.id} style={{ gap: 6, borderTopWidth: 1, borderTopColor: C.border, paddingTop: 12 }}>
        <Text style={S.label}>{item.serviceName}</Text><Text style={S.body}>{when(item.startTime, item.endTime)}</Text>
        <Text style={S.body}>Phụ trách: {item.staffName || 'Chưa phân công'}</Text>
        {item.preferredStaffName ? <Text style={S.body}>Mong muốn: {item.preferredStaffName}</Text> : null}
        <Text style={S.body}>{appointmentProgressLabel(item.status ? item : selected)}</Text>
      </View>)}
      {expired && <Text style={S.label}>Đã qua giờ hẹn · Ghi nhận cuối cùng</Text>}
      <Badge title={appointmentProgressLabel(selected)} tone={selected.status === 'PENDING' ? 'warm' : ['CANCELLED', 'NO_SHOW'].includes(selected.status) ? 'muted' : 'blue'} />
      {showAppointmentPaymentStatus(selected) && <Text style={S.body}>Thanh toán: {paymentStatusLabel(selected.paymentStatus)} · {money(selected.totalAmount)}</Text>}
      <PaymentSummary source={selected} />
      {addon(selected)}
      {selected.status === 'COMPLETED' && <Button title="Đặt lại dịch vụ" icon="refresh-outline" onPress={() => router.navigate({ pathname: '/(customer)/booking', params: { repeatId: selected.id } })} />}
      {selected.status === 'COMPLETED' && <BookingReview key={selected.id} bookingId={selected.id} />}
      {selected.notes ? <Text style={S.body}>Ghi chú: {selected.notes}</Text> : null}
      {selected.staffNote ? <Text style={S.body}>Cơ sở: {selected.staffNote}</Text> : null}
      {error ? <Text style={S.error}>{error}</Text> : null}
      {editableItems.length ? <>
        <Text style={S.label}>Đổi lịch trước giờ hẹn ít nhất 30 phút</Text>
        {editableItems.map(item => <Choice key={item.id} title={`Đổi lịch: ${item.serviceName}`} disabled={busy} selected={movingItemId === item.id} onPress={() => { setMovingItemId(item.id); const day = localDate(new Date(item.startTime)); setDate(day); showOptions(selected, item, day); }} />)}
        {movingItem && <>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>{Array.from({ length: 14 }, (_, index) => { const d = new Date(); d.setDate(d.getDate() + index); const day = localDate(d); return <Choice key={day} title={`${day.slice(8)}/${day.slice(5, 7)}`} disabled={busy} selected={date === day} onPress={() => { setDate(day); showOptions(selected, movingItem, day); }} />; })}</View>
        {busy ? <Message loading /> : options.length ? <>
          <Text style={S.label}>Chọn giờ phù hợp</Text>
          {times.map(slot => <Choice key={keyFor(slot)} title={dateLabel(slot.startTime)} selected={timeKey === keyFor(slot)} onPress={() => { setTimeKey(keyFor(slot)); setNewSlot(null); }} />)}
          {timeKey ? <><Text style={S.label}>Chọn người phụ trách chăm sóc</Text>{options.filter(slot => keyFor(slot) === timeKey).map(slot =>
            <Choice key={slot.slotId} title={slot.staffName || 'Người phụ trách'} selected={newSlot?.slotId === slot.slotId} onPress={() => setNewSlot(slot)} />)}</> : null}
        </> : <Text style={S.body}>Chọn ngày để xem giờ còn trống.</Text>}
        {newSlot ? <Button title={busy ? 'Đang đổi...' : 'Xác nhận đổi lịch'} disabled={busy} onPress={reschedule} /> : null}
        </>}
      </> : null}
      {canChangeAppointment(selected, now) ? <Button title="Hủy lịch" secondary disabled={busy} onPress={() => cancel(selected)} /> : null}
      {!expired && ['PENDING', 'CONFIRMED'].includes(selected.status) && !canChangeAppointment(selected, now) ? <Text style={S.body}>Cần thay đổi trong vòng 30 phút trước giờ hẹn hoặc khi bé đã được tiếp đón? Vui lòng liên hệ lễ tân.</Text> : null}
      <MessageReception key={`message-${selected.id}`} bookingId={selected.id} />
      <Button title={`Gọi lễ tân · ${studioPhone}`} icon="call-outline" secondary onPress={() =>
        Linking.openURL(studioPhoneUrl).catch(() => Alert.alert('Chưa mở được trình gọi điện', `Bạn có thể gọi lễ tân theo số ${studioPhone}.`))} />
      {['UNPAID', 'PARTIALLY_PAID'].includes(selected.paymentStatus) && !selected.payment?.reviewRequired && !['CANCELLED', 'NO_SHOW'].includes(selected.status) ? <Button title="Thanh toán VietQR" onPress={() => router.push({ pathname: '/(customer)/payment', params: { bookingId: selected.id } })} /> : null}
      <Button title="Xem hóa đơn" secondary onPress={() => router.push({ pathname: '/(customer)/invoices', params: { bookingId: selected.id } })} />
      <Button title="Đóng chi tiết" secondary disabled={busy} onPress={() => setSelected(null)} />
    </View>}
    {selected && book}
  </Page>;
}
