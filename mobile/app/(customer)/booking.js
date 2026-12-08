import { useCallback, useEffect, useMemo, useState } from 'react';
import { BackHandler, Pressable, ScrollView, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { C, S, dateLabel, localDate, money } from '../../src/theme';
import { Button, Choice, Field, Message, Page } from '../../src/ui';
import { speciesLabel } from '../../src/petSpecies';

import { componentLabel, groupServices, groupSlotTimes, slotGroupKey, toggleService } from '../../../web/src/components/bookingSelection';

async function loadCatalog() {
  const services = [];
  let page = 0;
  let result;
  do {
    result = await api.get('/services', { params: { page, size: 50 } });
    services.push(...rows(result));
    page++;
  } while (page < result.totalPages);
  return services.filter(item => item.isActive);
}

export default function Booking() {
  const { promotionCode, petId: requestedPetId, serviceId: requestedServiceId, suggestedDate, start } = useLocalSearchParams();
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
  const [member, setMember] = useState(null);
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
  const service = selected.length ? {
    name: selected.map(item => item.name).join(' + '),
    basePrice: selected.reduce((total, item) => total + Number(item.basePrice), 0),
    durationMinutes: selected.reduce((total, item) => total + item.durationMinutes, 0),
  } : null;
  const included = new Set(selected.flatMap(item => item.includedServiceIds || []));
  useEffect(() => {
    if (start === '1') {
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
    setLoading(true); setError('');
    try {
      const [petData, activeServices, discount, categories] = await Promise.all([api.get('/pets?size=50'), loadCatalog(), api.get('/loyalty/discount'), api.get('/services/categories')]);
      const ownPets = rows(petData);
      setCategories(rows(categories));
      setPets(ownPets); setServices(activeServices); setMember(discount);
      setPetId(current => ownPets.some(item => item.id === current) ? current : '');
      setSelectedIds(current => current.filter(id => activeServices.some(item => item.id === id)));
    } catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  useEffect(() => {
    setSlot(null); setDoctorId(''); setDoctors([]); setTimes([]);
    if (!serviceIds || !petId) return;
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
    if (!slot) return;
    let active = true; setDoctorsLoading(true);
    api.get('/schedules/doctors/available', { params: { date, serviceIds, petId, slotStart: new Date(slot.startTime).toISOString(), slotEnd: new Date(slot.endTime).toISOString() } })
      .then(result => { if (active) setDoctors(rows(result)); })
      .catch(err => { if (active) setError(err.message); })
      .finally(() => { if (active) setDoctorsLoading(false); });
    return () => { active = false; };
  }, [slot?.slotId, date, serviceIds, petId]);
  const applyCode = async () => {
    if (!code.trim() || !service) return;
    setBusy(true); setError(''); setPromotion(null);
    try {
      const result = await api.post('/promotions/validate', { code: code.trim(), bookingTotal: Number(service.basePrice) });
      setPromotion({ ...result, checkedCode: code.trim(), serviceIds, bookingTotal: service.basePrice });
    }
    catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const applied = promotion?.valid && promotion.checkedCode === code.trim() && promotion.serviceIds === serviceIds
    && promotion.bookingTotal === service?.basePrice;
  const subtotal = applied ? Number(promotion.finalAmount) : Number(service?.basePrice || 0);
  const estimate = Math.max(0, subtotal - Math.round(subtotal * Number(member?.discountPercent || 0) / 100));
  const submit = async () => {
    if (!petId || !serviceIds || !slot) return setError('Chọn thú cưng, dịch vụ và giờ còn trống.');
    if (code.trim() && !applied) return setError('Vui lòng kiểm tra mã ưu đãi trước khi đặt lịch.');
    setBusy(true); setError('');
    try {
      const anchor = doctorId ? staffSlots.find(item => item.staffId === doctorId && slotGroupKey(item) === slotGroupKey(slot)) : slot;
      if (!anchor) { setRetry(value => value + 1); setStep(1); throw new Error('Người phụ trách không còn khung giờ này. Vui lòng chọn lại.'); }
      const created = await api.post('/bookings', { petId, notes: notes.trim() || null,
        promotionCode: code.trim() || null, schedulingMode: 'SEQUENTIAL',
        items: selected.map(item => ({ serviceId: item.id, timeSlotId: anchor.slotId,
          slotStart: anchor.startTime, resourceId: anchor.resourceId ?? null, preferredStaffId: doctorId || null })) });
      setSlot(null); setDoctorId(''); setCode(''); setPromotion(null); setStep(0);
      router.replace({ pathname: '/(customer)/appointments', params: { createdBookingId: created.id } });
    } catch (err) {
      if ([409, 422].includes(err.status)) { setSlot(null); setStep(1); setRetry(value => value + 1); }
      if (err.message === 'PET_ALREADY_BOOKED') setError('Bé đã có lịch hẹn trùng giờ. Vui lòng chọn giờ khác.');
      else if (err.message === 'SLOT_CHANGED') setError('Ca làm việc đã thay đổi. Vui lòng chọn lại từ các giờ còn trống.');
      else setError(err.status === 409 ? 'Giờ này vừa được đặt. Vui lòng chọn giờ khác.' : err.message);
    } finally { setBusy(false); }
  };
  return <Page title="Đặt lịch cho bé" subtitle="Một buổi hẹn chăm sóc, dành riêng cho bé." scrollKey={step} footer={!loading && <View style={S.row}>
    {step > 0 && <View style={{ flex: 1 }}><Button title="Quay lại" secondary disabled={busy} onPress={() => { setStep(value => value - 1); setError(''); }} /></View>}
    <View style={{ flex: step > 0 ? 1.5 : 1 }}>{step < 2 ? <Button title={step === 0 ? 'Chọn ngày và giờ' : 'Xem xác nhận'} disabled={step === 0 ? !petId || !serviceIds : !slot || slotsLoading || doctorsLoading} onPress={() => { setStep(value => value + 1); setError(''); }} /> : <Button title={busy ? 'Đang đặt lịch...' : 'Xác nhận đặt lịch'} disabled={busy || slotsLoading || doctorsLoading || !slot || !petId} onPress={submit} />}</View>
  </View>}>
    <Message loading={loading} error={error} retry={load} />
    {!loading && <>
      <View style={{ flexDirection: 'row', gap: 12 }} accessibilityLabel={`Bước ${step + 1} trên 3`}>
        {['Dịch vụ', 'Ngày & giờ', 'Xác nhận'].map((label, index) => <View key={label} style={{ flex: 1, borderBottomWidth: 2, borderBottomColor: index <= step ? C.sky : C.border, paddingBottom: 12, gap: 8 }}>
          <View style={{ width: 28, height: 28, borderRadius: 14, backgroundColor: index <= step ? C.navy : C.selected, alignItems: 'center', justifyContent: 'center' }}>{index < step ? <Ionicons name="checkmark" size={17} color={C.white} /> : <Text style={[S.label, { color: index === step ? C.white : C.muted }]}>{index + 1}</Text>}</View><Text style={[S.label, { fontSize: 12, color: index === step ? C.navy : C.muted }]}>{label}</Text>
        </View>)}
      </View>
      {step === 0 && <>
      <Text style={S.heading}>Thú cưng</Text>
      {pets.length ? pets.map(pet => <Choice key={pet.id} title={pet.name} detail={speciesLabel(pet.species)} selected={petId === pet.id} onPress={() => setPetId(pet.id)} />)
        : <View style={S.card}><Text style={S.body}>Thêm hồ sơ thú cưng trước khi đặt lịch.</Text><Button title="Thêm thú cưng" secondary onPress={() => router.push('/(customer)/pets')} /></View>}
      {services.length ? groupServices(services, categories).filter(group => group.items.length).map(group => <View key={group.id} style={{ gap: 10 }}>
        <Text style={S.heading}>{group.title}</Text>
        {group.items.map(item => <Choice key={item.id} role="checkbox" title={item.name}
          detail={included.has(item.id) ? 'Đã gồm trong Combo' : [money(item.basePrice) + ' · ' + item.durationMinutes + ' phút', componentLabel(item, services)].filter(Boolean).join('\n')}
          selected={selectedIds.includes(item.id)} disabled={included.has(item.id)}
          onPress={() => { setSelectedIds(current => toggleService(current, item, services)); setCode(''); setPromotion(null); }} />)}
      </View>) : <Message emptyTitle="Dịch vụ đang được cập nhật" empty="Hiện chưa có dịch vụ khả dụng. Bạn quay lại sau nhé." />}
      </>}
      {service && <Text style={S.label}>{selected.length} dịch vụ · {service.durationMinutes} phút · {money(service.basePrice)}</Text>}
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
        {slot && <><Text style={S.heading}>Người phụ trách (tùy chọn)</Text><Message loading={doctorsLoading} empty={!doctorsLoading && !doctors.length ? 'Chưa có người phụ trách để chọn theo giờ này. Cơ sở sẽ sắp xếp cho bé.' : null} />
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
          <Text style={S.label}>Dự kiến: {money(estimate)}{member?.discountPercent ? ` · Thành viên giảm ${member.discountPercent}%` : ''}</Text>
          <Text style={S.body}>Tổng thanh toán sẽ được xác nhận khi đặt lịch.</Text>
        </View>
      </>}
    </>}
  </Page>;
}
