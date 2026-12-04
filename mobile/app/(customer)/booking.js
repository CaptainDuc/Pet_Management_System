import { useCallback, useEffect, useMemo, useState } from 'react';
import { BackHandler, Pressable, ScrollView, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { C, S, dateLabel, localDate, money } from '../../src/theme';
import { Button, Choice, Field, Message, Page } from '../../src/ui';
import { speciesLabel } from '../../src/petSpecies';

export default function Booking() {
  const { promotionCode, petId: requestedPetId, serviceId: requestedServiceId, suggestedDate, start } = useLocalSearchParams();
  const [pets, setPets] = useState([]);
  const [services, setServices] = useState([]);
  const [petId, setPetId] = useState('');
  const [serviceId, setServiceId] = useState('');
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
  const service = services.find(item => item.id === serviceId);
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
      setServiceId(requestedServiceId); setStep(0); setSlot(null); setDoctorId(''); setCode(''); setPromotion(null);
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
      const [petData, serviceData, discount] = await Promise.all([api.get('/pets?size=50'), api.get('/services?size=50'), api.get('/loyalty/discount')]);
      const ownPets = rows(petData);
      const activeServices = rows(serviceData).filter(item => item.isActive);
      setPets(ownPets); setServices(activeServices); setMember(discount);
      setPetId(current => ownPets.some(item => item.id === current) ? current : '');
      setServiceId(current => activeServices.some(item => item.id === current) ? current : '');
    } catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  useEffect(() => {
    setSlot(null); setDoctorId(''); setDoctors([]); setTimes([]);
    if (!serviceId) return;
    let active = true;
    setSlotsLoading(true); setError('');
    api.get('/schedules/slots/available', { params: { date, serviceId } }).then(result => {
      if (!active) return;
      const all = (result?.staff || []).flatMap(group => (group.slots || []).filter(item => item.available && new Date(item.startTime) > new Date())
        .map(item => ({ ...item, branchId: group.branchId, branchName: group.branchName })));
      setTimes([...new Map(all.map(item => [`${item.branchId}/${item.startTime}`, item])).values()].sort((a, b) => Date.parse(a.startTime) - Date.parse(b.startTime)));
    }).catch(err => { if (active) setError(err.message); }).finally(() => { if (active) setSlotsLoading(false); });
    return () => { active = false; };
  }, [date, serviceId, retry]);
  useEffect(() => {
    setDoctors([]); setDoctorId('');
    if (!slot) return;
    let active = true; setDoctorsLoading(true);
    api.get('/schedules/doctors/available', { params: { date, serviceId, branchId: slot.branchId, slotStart: new Date(slot.startTime).toISOString(), slotEnd: new Date(slot.endTime).toISOString() } })
      .then(result => { if (active) setDoctors(rows(result)); })
      .catch(err => { if (active) setError(err.message); })
      .finally(() => { if (active) setDoctorsLoading(false); });
    return () => { active = false; };
  }, [slot?.slotId, date, serviceId]);
  const applyCode = async () => {
    if (!code.trim() || !service) return;
    setBusy(true); setError(''); setPromotion(null);
    try { setPromotion(await api.post('/promotions/validate', { code: code.trim(), bookingTotal: Number(service.basePrice) })); }
    catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const subtotal = promotion?.valid ? Number(promotion.finalAmount) : Number(service?.basePrice || 0);
  const estimate = Math.max(0, subtotal - Math.round(subtotal * Number(member?.discountPercent || 0) / 100));
  const submit = async () => {
    if (!petId || !serviceId || !slot) return setError('Chọn thú cưng, dịch vụ và giờ còn trống.');
    if (code.trim() && !promotion?.valid) return setError('Vui lòng kiểm tra mã ưu đãi trước khi đặt lịch.');
    setBusy(true); setError('');
    try {
      const created = await api.post('/bookings', { petId, branchId: slot.branchId || null, notes: notes.trim() || null,
        promotionCode: code.trim() || null, items: [{ serviceId, timeSlotId: slot.slotId, preferredStaffId: doctorId || null }] });
      setSlot(null); setDoctorId(''); setCode(''); setPromotion(null); setStep(0);
      router.replace({ pathname: '/(customer)/appointments', params: { createdBookingId: created.id } });
    } catch (err) {
      if ([409, 422].includes(err.status)) { setSlot(null); setStep(1); setRetry(value => value + 1); }
      setError(err.status === 409 ? 'Giờ này vừa được đặt. Vui lòng chọn giờ khác.' : err.message);
    } finally { setBusy(false); }
  };
  return <Page title="Đặt lịch cho bé" subtitle="Một buổi hẹn chăm sóc, dành riêng cho bé." scrollKey={step} footer={!loading && <View style={S.row}>
    {step > 0 && <View style={{ flex: 1 }}><Button title="Quay lại" secondary disabled={busy} onPress={() => { setStep(value => value - 1); setError(''); }} /></View>}
    <View style={{ flex: step > 0 ? 1.5 : 1 }}>{step < 2 ? <Button title={step === 0 ? 'Chọn ngày và giờ' : 'Xem xác nhận'} disabled={step === 0 ? !petId || !serviceId : !slot || slotsLoading || doctorsLoading} onPress={() => { setStep(value => value + 1); setError(''); }} /> : <Button title={busy ? 'Đang đặt lịch...' : 'Xác nhận đặt lịch'} disabled={busy || slotsLoading || doctorsLoading || !slot || !petId} onPress={submit} />}</View>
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
      <Text style={S.heading}>Dịch vụ</Text>
      {services.length ? <View accessibilityRole="radiogroup" accessibilityLabel="Dịch vụ chăm sóc" style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 12 }}>
        {services.map(item => <View key={item.id} style={{ width: '100%' }}><Choice style={{ flex: 1 }} title={item.name} detail={`${money(item.basePrice)}  ·  ${item.durationMinutes} phút`} selected={serviceId === item.id}
          onPress={() => { setServiceId(item.id); setCode(''); setPromotion(null); }} /></View>)}
      </View> : <Message emptyTitle="Dịch vụ đang được cập nhật" empty="Hiện chưa có dịch vụ khả dụng. Bạn quay lại sau nhé." />}
      </>}
      {service && step === 1 && <>
        <Text style={S.heading}>Chọn ngày và giờ</Text>
        <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ gap: 8 }}>
          {days.map(day => <Pressable key={day} accessibilityRole="radio" aria-checked={date === day} onPress={() => setDate(day)} style={[S.chip, date === day && S.chipSelected]}><Text style={S.label}>{day.slice(8)}/{day.slice(5, 7)}</Text></Pressable>)}
        </ScrollView>
        <Message loading={slotsLoading} emptyTitle="Mình chọn một ngày khác nhé" empty={!slotsLoading && !times.length ? 'Ngày này chưa có giờ trống phù hợp với dịch vụ bạn chọn.' : null} icon="calendar-outline" />
        {!slotsLoading && !!times.length && <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
          {times.map(item => <Pressable key={item.slotId} accessibilityRole="radio" aria-checked={slot?.slotId === item.slotId} onPress={() => setSlot(item)} style={[S.chip, slot?.slotId === item.slotId && S.chipSelected]}>
            <Text style={S.label}>{new Date(item.startTime).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })}</Text>
            {item.branchName ? <Text style={S.body}>{item.branchName}</Text> : null}
          </Pressable>)}
        </View>}
        {slot && <><Text style={S.heading}>Người phụ trách (tùy chọn)</Text><Message loading={doctorsLoading} empty={!doctorsLoading && !doctors.length ? 'Chưa có người phụ trách để chọn theo giờ này. Cơ sở sẽ sắp xếp cho bé.' : null} />
          <Choice title="Để cơ sở sắp xếp" selected={!doctorId} onPress={() => setDoctorId('')} />
          {doctors.map(item => <Choice key={item.staffId} title={item.staffName} selected={doctorId === item.staffId} onPress={() => setDoctorId(item.staffId)} />)}
        </>}
      </>}
      {service && step === 2 && <>
        <Text style={S.heading}>Xác nhận đặt lịch</Text>
        <View style={[S.card, { gap: 12 }]}>
          <Text style={S.body}>{pets.find(item => item.id === petId)?.name || 'Chưa chọn thú cưng'} · {service.name}</Text>
          <Text style={S.body}>{slot ? dateLabel(slot.startTime) : 'Chưa chọn giờ'}</Text>
          <Field label="Mã ưu đãi (nếu có)" value={code} onChangeText={value => { setCode(value); setPromotion(null); }} autoCapitalize="characters" />
          {code.trim() ? <Button title={busy ? 'Đang kiểm tra...' : 'Kiểm tra mã'} secondary disabled={busy} onPress={applyCode} /> : null}
          {promotion?.valid ? <Text style={S.body}>Đã áp dụng mã {code.trim()}</Text> : null}
          <Field label="Lưu ý khi chăm sóc bé" value={notes} onChangeText={setNotes} multiline />
          <Text style={S.label}>Dự kiến: {money(estimate)}{member?.discountPercent ? ` · Thành viên giảm ${member.discountPercent}%` : ''}</Text>
          <Text style={S.body}>Tổng thanh toán sẽ được xác nhận khi đặt lịch.</Text>
        </View>
      </>}
    </>}
  </Page>;
}
