import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { BackHandler, Pressable, ScrollView, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { C, S, dateLabel, localDate, money } from '../../src/theme';
import { Button, Choice, Field, Message, Page } from '../../src/ui';
import { speciesLabel } from '../../src/petSpecies';

import { componentLabel, coveredServiceIds, groupServices, groupSlotTimes, matchesService, rebookingDraft, slotGroupKey, toggleService, workConflict } from '../../../web/src/components/bookingSelection';

const bookingSteps = ['Dịch vụ', 'Ngày & giờ', 'Xác nhận'];

async function loadAll(path) {
  const items = [];
  let page = 0;
  let result;
  do {
    result = await api.get(path, { params: { page, size: 50 } });
    items.push(...rows(result));
    page++;
  } while (page < result.totalPages);
  return items;
}

export default function Booking() {
  const { promotionCode, petId: requestedPetId, serviceId: requestedServiceId, suggestedDate, start, repeatId } = useLocalSearchParams();
  const pendingRepeat = useRef(repeatId);
  pendingRepeat.current = repeatId;
  const loadVersion = useRef(0);
  const [notice, setNotice] = useState('');
  const [loadError, setLoadError] = useState('');
  const [pets, setPets] = useState([]);
  const [services, setServices] = useState([]);
  const [petId, setPetId] = useState('');
  const [selectedIds, setSelectedIds] = useState([]);
  const [categories, setCategories] = useState([]);
  const [staffSlots, setStaffSlots] = useState([]);
  const [date, setDate] = useState(localDate());
  const [times, setTimes] = useState([]);
  const [slot, setSlot] = useState(null);
  const [doctors, setDoctors] = useState([]);
  const [doctorId, setDoctorId] = useState('');
  const [code, setCode] = useState('');
  const [promotion, setPromotion] = useState(null);
  const [quote, setQuote] = useState(null);
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState('');
  const [conflict, setConflict] = useState(null);
  const [notes, setNotes] = useState('');
  const [loading, setLoading] = useState(true);
  const [slotsLoading, setSlotsLoading] = useState(false);
  const [doctorsLoading, setDoctorsLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [step, setStep] = useState(0);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    if (typeof suggestedDate === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(suggestedDate) && suggestedDate >= localDate()) {
      const last = new Date(); last.setDate(last.getDate() + 13);
      if (suggestedDate <= localDate(last)) { setDate(suggestedDate); setSlot(null); setDoctorId(''); }
      router.setParams({ suggestedDate: '' });
    }
  }, [suggestedDate]);
  const selected = selectedIds.map(id => services.find(item => item.id === id)).filter(Boolean);
  const serviceIds = selected.map(item => item.id).join(',');
  const service = selected.length ? { name: selected.map(item => item.name).join(' + ') } : null;
  const groups = groupServices(services.filter(item => matchesService(item, query)), categories)
    .filter(group => group.items.length && (!filter || group.id === filter));
  const quoteKey = petId + '/' + serviceIds;
  const currentQuote = quote?.key === quoteKey ? quote : null;
  const included = new Set(selected.flatMap(coveredServiceIds));
  useEffect(() => {
    if (start === '1') {
      setQuery(''); setFilter(''); setConflict(null);
      setStep(0); setSlot(null); setDoctorId(''); setError('');
      router.setParams({ start: '' });
    }
  }, [start]);
  useEffect(() => {
    if (requestedPetId && pets.some(pet => pet.id === requestedPetId)) {
      setPetId(requestedPetId); setStep(0); router.setParams({ petId: '' });
    }
  }, [requestedPetId, pets]);
  useEffect(() => {
    if (requestedServiceId && services.some(item => item.id === requestedServiceId)) {
      setQuery(''); setFilter(''); setConflict(null);
      setSelectedIds([requestedServiceId]); setStep(0); setSlot(null); setDoctorId(''); setCode(''); setPromotion(null);
      router.setParams({ serviceId: '' });
    }
  }, [requestedServiceId, services]);
  useFocusEffect(useCallback(() => {
    const listener = BackHandler.addEventListener('hardwareBackPress', () => {
      if (busy) return true;
      if (step > 0) { setStep(value => value - 1); setError(''); return true; }
      return false;
    });
    return () => listener.remove();
  }, [step, busy]));
  useEffect(() => { if (typeof promotionCode === 'string') { setCode(promotionCode); setPromotion(null); } }, [promotionCode]);
  const days = useMemo(() => Array.from({ length: 14 }, (_, index) => { const d = new Date(); d.setDate(d.getDate() + index); return localDate(d); }), []);
  const load = useCallback(async () => {
    const version = ++loadVersion.current;
    const sourceId = pendingRepeat.current;
    setLoading(true); setError(''); setLoadError('');
    try {
      const [ownPets, catalog, categories, previous] = await Promise.all([
        loadAll('/pets'), loadAll('/services'), api.get('/services/categories'),
        sourceId ? api.get(`/bookings/${encodeURIComponent(sourceId)}`) : null,
      ]);
      if (version !== loadVersion.current) return;
      const activeServices = catalog.filter(item => item.isActive !== false);
      setCategories(rows(categories));
      setPets(ownPets); setServices(activeServices);
      if (previous?.status === 'COMPLETED') {
        const draft = rebookingDraft(previous, ownPets, activeServices);
        setPetId(draft.petId); setSelectedIds(draft.serviceIds); setNotice(draft.notice);
        setStep(0); setDate(localDate()); setSlot(null); setDoctorId('');
        setNotes(''); setCode(''); setPromotion(null); setRetry(value => value + 1);
        router.setParams({ repeatId: '' });
        return;
      }
      if (sourceId) throw new Error('Chỉ có thể đặt lại dịch vụ từ lịch đã hoàn thành.');
      setPetId(current => ownPets.some(item => item.id === current) ? current : '');
      setSelectedIds(current => current.filter(id => activeServices.some(item => item.id === id)));
    } catch (err) { if (version === loadVersion.current) setLoadError(err.message); }
    finally { if (version === loadVersion.current) setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); return () => { loadVersion.current++; }; }, [load]));
  useEffect(() => {
    setSlot(null); setDoctorId(''); setDoctors([]); setTimes([]);
    if (!serviceIds || !petId) { setSlotsLoading(false); return; }
    let active = true;
    setSlotsLoading(true);
    api.get('/schedules/slots/available', { params: { date, serviceIds, petId } }).then(result => {
      if (!active) return;
      const all = (result?.staff || []).flatMap(group => (group.slots || []).filter(item => item.available && new Date(item.startTime) > new Date())
        .map(item => ({ ...item, staffId: group.staffId, branchId: item.branchId || group.branchId, branchName: item.branchName || group.branchName })));
      setStaffSlots(all); setTimes(groupSlotTimes(all));
    }).catch(err => { if (active) setError(err.message); }).finally(() => { if (active) setSlotsLoading(false); });
    return () => { active = false; };
  }, [date, serviceIds, petId, retry]);
  useEffect(() => {
    setDoctors([]); setDoctorId('');
    if (!slot) { setDoctorsLoading(false); return; }
    let active = true; setDoctorsLoading(true);
    api.get('/schedules/doctors/available', { params: { date, serviceIds, petId, slotStart: new Date(slot.startTime).toISOString(), slotEnd: new Date(slot.endTime).toISOString() } })
      .then(result => { if (active) setDoctors(rows(result)); })
      .catch(err => { if (active) setError(err.message); })
      .finally(() => { if (active) setDoctorsLoading(false); });
    return () => { active = false; };
  }, [slot?.slotId, date, serviceIds, petId]);
  const getQuote = async promotionCode => ({
    ...await api.post('/bookings/quote', { petId, serviceIds: serviceIds.split(','), promotionCode }),
    key: quoteKey, checkedCode: promotionCode,
  });
  useEffect(() => {
    let active = true;
    setQuote(null); setPromotion(null);
    if (!petId || !serviceIds || loading) return;
    getQuote(null).then(value => { if (active) setQuote(value); })
      .catch(err => { if (active) setError(err.message); });
    return () => { active = false; };
  }, [quoteKey, loading, retry]);
  const applyCode = async () => {
    if (!code.trim() || !service) return;
    setBusy(true); setError(''); setPromotion(null);
    try {
      setPromotion(await getQuote(code.trim()));
    }
    catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const applied = promotion?.key === quoteKey && promotion.checkedCode === code.trim();
  const estimate = applied ? promotion : currentQuote;
  const submit = async () => {
    if (!petId || !serviceIds || !slot || !estimate || busy) return setError('Chọn thú cưng, dịch vụ và giờ còn trống.');
    if (code.trim() && !applied) return setError('Vui lòng kiểm tra mã ưu đãi trước khi đặt lịch.');
    setBusy(true); setError('');
    try {
      const verified = await getQuote(code.trim() || null);
      if (verified.durationMinutes !== estimate.durationMinutes || verified.total !== estimate.total ||
          verified.subtotal !== estimate.subtotal || Date.parse(slot.endTime) - Date.parse(slot.startTime) !== verified.durationMinutes * 60000) {
        setStep(0); setSlot(null); setCode(''); setPromotion(null);
        await load();
        throw new Error('Giá hoặc thời lượng đã thay đổi. Bạn kiểm tra lại trước khi chọn giờ nhé.');
      }
      const anchor = doctorId ? staffSlots.find(item => item.staffId === doctorId && slotGroupKey(item) === slotGroupKey(slot)) : slot;
      if (!anchor) { setRetry(value => value + 1); setStep(1); throw new Error('Người phụ trách không còn khung giờ này. Vui lòng chọn lại.'); }
      const created = await api.post('/bookings', { petId, notes: notes.trim() || null,
        promotionCode: code.trim() || null, schedulingMode: 'SEQUENTIAL',
        items: selected.map(item => ({ serviceId: item.id, timeSlotId: anchor.slotId,
          slotStart: anchor.startTime, resourceId: anchor.resourceId ?? null, preferredStaffId: doctorId || null })) });
      setSlot(null); setDoctorId(''); setCode(''); setPromotion(null); setNotes(''); setNotice(''); setSelectedIds([]); setDate(localDate()); setStep(0);
      router.replace({ pathname: '/(customer)/appointments', params: { createdBookingId: created.id } });
    } catch (err) {
      if ([409, 422].includes(err.status)) { setSlot(null); setStep(1); setRetry(value => value + 1); }
      if (err.message === 'PET_ALREADY_BOOKED') setError('Bé đã có lịch hẹn trùng giờ. Vui lòng chọn giờ khác.');
      else if (err.message === 'SLOT_CHANGED') setError('Ca làm việc đã thay đổi. Vui lòng chọn lại từ các giờ còn trống.');
      else setError(err.status === 409 ? 'Giờ này vừa được đặt. Vui lòng chọn giờ khác.' : err.message);
    } finally { setBusy(false); }
  };
  return <Page title="Đặt lịch cho bé" subtitle="Một buổi hẹn chăm sóc, dành riêng cho bé." scrollKey={step} footer={!loading && !loadError && <View style={S.row}>
    {step > 0 && <View style={{ flex: 1 }}><Button title="Quay lại" secondary disabled={busy} onPress={() => { setStep(value => value - 1); setError(''); }} /></View>}
    <View style={{ flex: step > 0 ? 1.5 : 1 }}>
      {step === 0 && currentQuote && <Text style={[S.label, { textAlign: 'center', marginBottom: 6 }]}>{selected.length} mục · {currentQuote.durationMinutes} phút · {money(currentQuote.subtotal)}</Text>}
      {step < 2 ? <Button title={step === 0 ? 'Chọn ngày và giờ' : 'Xem xác nhận'} disabled={!currentQuote || (step === 1 && (!slot || slotsLoading || doctorsLoading))} onPress={() => { setStep(value => value + 1); setError(''); }} /> : <Button title={busy ? 'Đang đặt lịch...' : 'Xác nhận đặt lịch'} disabled={busy || slotsLoading || doctorsLoading || !slot || !petId || !estimate} onPress={submit} />}
    </View>
  </View>}>
    <Message loading={loading} error={loadError || error} retry={!loadError && step === 1 ? () => { setError(''); setRetry(value => value + 1); } : load} />
    {!loading && loadError && repeatId ? <Button title="Chọn dịch vụ cho lịch mới" secondary onPress={() => {
      pendingRepeat.current = ''; router.setParams({ repeatId: '' });
      setStep(0); setSelectedIds([]); setPetId(''); setSlot(null); setNotice(''); setNotes(''); setCode(''); setPromotion(null); setDate(localDate());
      load();
    }} /> : null}
    {!loading && !loadError && <>
      <View style={{ flexDirection: 'row', gap: 12 }} accessible
        accessibilityLabel={`Bước ${step + 1} trên ${bookingSteps.length}, ${bookingSteps[step]}`}>
        {bookingSteps.map((label, index) => <View key={label} style={{ flex: 1, borderBottomWidth: 2, borderBottomColor: index <= step ? C.sky : C.border, paddingBottom: 12, gap: 8 }}>
          <View style={{ width: 28, height: 28, borderRadius: 14, backgroundColor: index <= step ? C.navy : C.selected, alignItems: 'center', justifyContent: 'center' }}>{index < step ? <Ionicons name="checkmark" size={17} color={C.white} /> : <Text style={[S.label, { color: index === step ? C.white : C.muted }]}>{index + 1}</Text>}</View><Text style={[S.label, { fontSize: 12, color: index === step ? C.navy : C.muted }]}>{label}</Text>
        </View>)}
      </View>
      {step === 0 && <>
      {notice ? <Text style={S.body} accessibilityLiveRegion="polite">{notice}</Text> : null}
      <Text style={S.heading}>Thú cưng</Text>
      {pets.length ? pets.map(pet => <Choice key={pet.id} title={pet.name} detail={speciesLabel(pet.species)} selected={petId === pet.id} onPress={() => setPetId(pet.id)} />)
        : !error && <View style={S.card}><Text style={S.body}>Thêm hồ sơ thú cưng trước khi đặt lịch.</Text><Button title="Thêm thú cưng" secondary onPress={() => router.navigate({ pathname: '/(customer)/pets', params: { create: 'booking' } })} /></View>}
      <Field label="Tìm dịch vụ đang hoạt động" placeholder="Tên dịch vụ hoặc mô tả" value={query}
        onChangeText={setQuery} returnKeyType="search" />
      <View style={{ flexDirection: 'row', gap: 8, flexWrap: 'wrap' }}>
        {[['', 'Tất cả'], ['bang-gia', 'Dịch vụ lẻ'], ['combo', 'Combo']].map(([id, title]) =>
          <Pressable key={id} accessibilityRole="radio" aria-checked={filter === id}
            onPress={() => setFilter(id)} style={[S.chip, filter === id && S.chipSelected]}><Text style={S.label}>{title}</Text></Pressable>)}
      </View>
      {!!selected.length && <View style={{ gap: 8 }}>
        <Text style={S.label}>Đã chọn</Text>
        {selected.map(item => <Button key={item.id} title={'Bỏ ' + item.name} secondary onPress={() => {
          setSelectedIds(ids => ids.filter(id => id !== item.id)); setConflict(null); setCode(''); setPromotion(null); setError('');
        }} />)}
      </View>}
      {!!services.length && !groups.length && <Text style={S.body}>Không tìm thấy dịch vụ. Hãy đổi từ khóa hoặc bộ lọc.</Text>}
      {services.length ? groups.map(group => <View key={group.id} style={{ gap: 10 }}>
        <Text style={S.heading}>{group.title}</Text>
        {group.items.map(item => <View key={item.id} style={{ gap: 6 }}><Choice role="checkbox" title={item.name}
          detail={[included.has(item.id) && 'Đã gồm trong lựa chọn', money(item.basePrice) + ' · ' + item.durationMinutes + ' phút', item.description, componentLabel(item, services)].filter(Boolean).join('\n')}
          selected={selectedIds.includes(item.id)} disabled={included.has(item.id)}
          onPress={() => {
            const other = !selectedIds.includes(item.id) && workConflict(item, selected);
            if (other) return setConflict({ id: item.id, text: 'Trùng công việc với “' + other.name + '”. Hãy bỏ lựa chọn đó trước.' });
            const next = toggleService(selectedIds, item, services);
            const replaced = selected.filter(row => row.id !== item.id && !next.includes(row.id));
            setConflict(replaced.length ? { id: item.id, text: 'Đã bỏ phần trùng với ' + replaced.map(row => row.name).join(', ') + '.' } : null);
            setError(''); setSelectedIds(next); setCode(''); setPromotion(null);
          }} />
          {conflict?.id === item.id && <Text accessibilityRole="alert" style={S.error}>{conflict.text}</Text>}
        </View>)}
      </View>) : <Message emptyTitle="Dịch vụ đang được cập nhật" empty="Hiện chưa có dịch vụ khả dụng. Bạn quay lại sau nhé." />}
      </>}
      {step > 0 && currentQuote && <Text style={S.label}>{selected.length} dịch vụ · {currentQuote.durationMinutes} phút · {money(currentQuote.subtotal)}</Text>}
      {service && step === 1 && <>
        <Text style={S.heading}>Chọn ngày và giờ</Text>
        <Text style={S.body}>08:00–11:30 và 13:00–16:30 (giờ Việt Nam)</Text>
        <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: 8 }}>
          {days.map(day => <Pressable key={day} accessibilityRole="radio" aria-checked={date === day} onPress={() => setDate(day)} style={[S.chip, date === day && S.chipSelected]}><Text style={S.label}>{day.slice(8)}/{day.slice(5, 7)}</Text></Pressable>)}
        </ScrollView>
        <Message loading={slotsLoading} emptyTitle="Mình chọn một ngày khác nhé" empty={!slotsLoading && !times.length ? 'Ngày này chưa có giờ trống phù hợp với dịch vụ bạn chọn.' : null} icon="calendar-outline" />
        {!slotsLoading && !!times.length && <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
          {times.map(item => <Pressable key={item.slotId} accessibilityRole="radio" aria-checked={slot?.slotId === item.slotId} onPress={() => setSlot(item)} style={[S.chip, slot?.slotId === item.slotId && S.chipSelected]}>
            <Text style={S.label}>{new Date(item.startTime).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Ho_Chi_Minh' })}</Text>
            {item.branchName && <Text style={S.body}>{item.branchName}</Text>}
          </Pressable>)}
        </View>}
        {slot && <><Text style={S.heading}>Người phụ trách chăm sóc (tùy chọn)</Text><Message loading={doctorsLoading} empty={!doctorsLoading && !doctors.length ? 'Chưa có người phụ trách để chọn theo giờ này. Cơ sở sẽ sắp xếp cho bé.' : null} />
          <Choice title="Để cơ sở sắp xếp" selected={!doctorId} onPress={() => setDoctorId('')} />
          {doctors.filter(item => staffSlots.some(candidate => candidate.staffId === item.staffId && slotGroupKey(candidate) === slotGroupKey(slot))).map(item => <Choice key={item.staffId} title={item.staffName} selected={doctorId === item.staffId} onPress={() => setDoctorId(item.staffId)} />)}
        </>}
      </>}
      {service && step === 2 && <>
        <Text style={S.heading}>Xác nhận đặt lịch</Text>
        <View style={[S.card, { gap: 12 }]}>
          <Text style={S.body}>{pets.find(item => item.id === petId)?.name || 'Chưa chọn thú cưng'} · {service.name}</Text>
          <Text style={S.body}>{slot ? dateLabel(slot.startTime) : 'Chưa chọn giờ'}</Text>
          <Field label="Mã ưu đãi (nếu có)" value={code} onChangeText={value => { setCode(value); setPromotion(null); }} autoCapitalize="characters" />
          {code.trim() ? <Button title={busy ? 'Đang kiểm tra...' : 'Kiểm tra mã'} secondary disabled={busy} onPress={applyCode} /> : null}
          {applied ? <Text style={S.body}>Đã áp dụng mã {code.trim()}</Text> : null}
          <Field label="Lưu ý khi chăm sóc bé" value={notes} onChangeText={setNotes} multiline />
          {estimate && <Text style={S.label}>Dự kiến {money(estimate.total)}{estimate.memberPercent ? ` · Thành viên giảm ${estimate.memberPercent}%` : ''}</Text>}
          <Text style={S.body}>Tổng thanh toán sẽ được xác nhận khi đặt lịch.</Text>
        </View>
      </>}
    </>}
  </Page>;
}
