import { useCallback, useEffect, useState } from 'react';
import { Image, Pressable, RefreshControl, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { router, useFocusEffect } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { useAuthStore } from '../../src/store/authStore';
import { C, S, dateLabel, money } from '../../src/theme';
import { bookingStatusLabel } from '../../src/petPresentation';
import { Badge, Button, LinkRow, Message, Page } from '../../src/ui';
import { speciesLabel } from '../../src/petSpecies';

function SectionHeading({ title, action, onPress }) {
  return <View style={[S.row, { gap: 8 }]}>
    <Text accessibilityRole="header" style={[S.heading, { flex: 1 }]}>{title}</Text>
    {action && <Pressable accessibilityRole="button" accessibilityLabel={`${action} ${title.toLowerCase()}`} onPress={onPress} style={({ pressed }) => ({ minHeight: 48, justifyContent: 'center', paddingHorizontal: 8, borderRadius: 11, backgroundColor: pressed ? C.selected : 'transparent' })}><Text style={S.label}>{action}</Text></Pressable>}
  </View>;
}

function PetPreview({ pet, index }) {
  const [failed, setFailed] = useState(false);
  useEffect(() => { setFailed(false); }, [pet.photoUrl]);
  return <Pressable accessibilityRole="button" accessibilityLabel={`Xem hồ sơ của ${pet.name}`} onPress={() => router.push({ pathname: '/(customer)/pets', params: { petId: pet.id } })} style={({ pressed }) => [S.card, { flexDirection: 'row', alignItems: 'center', padding: 14, gap: 14 }, pressed && { backgroundColor: C.selected }]}>
    <View style={{ width: 64, height: 64, borderRadius: 16, backgroundColor: index % 2 ? C.peachLight : C.selected, overflow: 'hidden', alignItems: 'center', justifyContent: 'center' }}>
      {pet.photoUrl && !failed ? <Image source={{ uri: pet.photoUrl }} resizeMode="contain" onError={() => setFailed(true)} style={{ width: 64, height: 64 }} /> : <Ionicons name="paw-outline" size={30} color={C.navy} />}
    </View>
    <View style={{ flex: 1, gap: 4 }}><Text style={[S.heading, { fontSize: 18, lineHeight: 25 }]}>{pet.name}</Text><Text style={S.body}>{speciesLabel(pet.species)}{pet.breedName ? ` · ${pet.breedName}` : ''}</Text></View>
    <Ionicons name="chevron-forward" size={18} color={C.muted} />
  </Pressable>;
}

export default function Dashboard() {
  const user = useAuthStore(state => state.user);
  const [pets, setPets] = useState([]);
  const [bookings, setBookings] = useState([]);
  const [services, setServices] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [serviceError, setServiceError] = useState('');
  const load = useCallback(async () => {
    setLoading(true); setError(''); setServiceError('');
    try {
      const [p, b, s] = await Promise.allSettled([api.get('/pets?size=50'), api.get('/bookings?size=50'), api.get('/services?size=50')]);
      if (p.status === 'rejected') throw p.reason;
      if (b.status === 'rejected') throw b.reason;
      setPets(rows(p.value)); setBookings(rows(b.value));
      if (s.status === 'fulfilled') setServices(rows(s.value).filter(item => item.isActive));
      else { setServices([]); setServiceError(s.reason.message); }
    } catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  const next = [...bookings].filter(item => ['PENDING', 'CONFIRMED'].includes(item.status) && Date.parse(item.items?.[0]?.startTime) > Date.now())
    .sort((a, b) => Date.parse(a.items[0].startTime) - Date.parse(b.items[0].startTime))[0];
  const book = () => router.push({ pathname: '/(customer)/booking', params: { start: '1' } });
  const appointments = () => router.push('/(customer)/appointments');
  const addPet = () => router.push({ pathname: '/(customer)/pets', params: { create: '1' } });
  return <Page refreshControl={<RefreshControl refreshing={loading} onRefresh={load} tintColor={C.navy} colors={[C.navy]} />}>
    <View style={[S.card, { backgroundColor: C.navy, borderColor: C.navy, padding: 22, gap: 18 }]}>
      <View style={{ flexDirection: 'row', gap: 16, alignItems: 'flex-start' }}>
        <View style={{ flex: 1, gap: 8 }}><Text accessibilityRole="header" style={[S.title, { color: C.white, fontSize: 24, lineHeight: 32 }]}>{`Xin chào, ${user?.fullName?.trim().split(/\s+/).slice(-1)[0] || 'bạn'}!`}</Text><Text style={[S.body, { color: '#E0E7FF' }]}>Một buổi chăm sóc, thêm yêu thương dành cho bé.</Text></View>
        <View style={{ width: 44, height: 44, borderRadius: 15, backgroundColor: C.peach, alignItems: 'center', justifyContent: 'center' }}><Ionicons name="paw-outline" size={27} color={C.navy} /></View>
      </View>
      <Pressable accessibilityRole="button" onPress={book} style={({ pressed }) => [S.button, { backgroundColor: pressed ? C.selected : C.white, flexDirection: 'row', justifyContent: 'space-between', gap: 12 }]}><Text style={[S.buttonText, { color: C.navy, textAlign: 'left' }]}>Đặt lịch cho bé</Text><Ionicons name="arrow-forward" size={20} color={C.navy} /></Pressable>
    </View>
    <View style={[S.card, { padding: 4 }]}><LinkRow title="Trò chuyện với AI" detail="Hỏi về dịch vụ, chuẩn bị buổi hẹn và chăm sóc bé" icon="chatbubble-ellipses-outline" onPress={() => router.push('/(customer)/chat')} /></View>
    <Message loading={loading && !pets.length && !bookings.length} error={error} retry={load} />
    {!error && !loading && <>
      <View style={{ gap: 10 }}>
        <SectionHeading title="Lịch hẹn sắp tới" action="Xem tất cả" onPress={appointments} />
        {next ? <View style={[S.card, { padding: 18, gap: 12 }]}>
          <Badge title={bookingStatusLabel(next.status)} icon="calendar-outline" tone={next.status === 'CONFIRMED' ? 'blue' : 'warm'} />
          <Text style={S.heading}>{next.petName || 'Bé cưng'}</Text><Text style={S.body}>{next.items[0].serviceName}</Text>
          <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}><Ionicons name="time-outline" size={18} color={C.navy} /><Text style={[S.label, { flex: 1 }]}>{dateLabel(next.items[0].startTime)}</Text></View>
          <Button title="Xem lịch hẹn" secondary onPress={appointments} />
        </View> : <View style={[S.empty, { flexDirection: 'row', alignItems: 'center', padding: 18, gap: 14 }]}><Ionicons name="calendar-outline" size={30} color={C.navy} /><View style={{ flex: 1, gap: 5 }}><Text style={S.label}>Chưa có lịch hẹn sắp tới</Text><Text style={S.body}>Chọn dịch vụ và giờ phù hợp, phần còn lại để PetCare Studio chăm bé nhé.</Text></View></View>}
      </View>
      <View style={{ gap: 10 }}>
        <SectionHeading title="Các bé cưng" action={pets.length ? 'Xem tất cả' : undefined} onPress={() => router.push('/(customer)/pets')} />
        {pets.slice(0, 2).map((pet, index) => <PetPreview key={pet.id} pet={pet} index={index} />)}
        <Pressable accessibilityRole="button" onPress={addPet} style={({ pressed }) => [S.empty, { padding: 14, flexDirection: 'row', alignItems: 'center', justifyContent: 'center', minHeight: 56, gap: 9 }, pressed && { backgroundColor: C.selected }]}><Ionicons name="add-circle-outline" size={22} color={C.navy} /><Text style={[S.label, { flexShrink: 1 }]}>Thêm một người bạn nhỏ</Text></Pressable>
      </View>
      <View style={{ gap: 10 }}>
        <SectionHeading title="Dịch vụ chăm sóc" action="Xem tất cả" onPress={book} />
        <Message error={serviceError} retry={load} empty={!serviceError && !services.length ? 'Danh sách dịch vụ đang được cập nhật. Bạn quay lại sau nhé.' : null} emptyTitle="Chăm bé chu đáo hơn" icon="sparkles-outline" />
        {services.slice(0, 3).map(service => <Pressable key={service.id} accessibilityRole="button" accessibilityLabel={`Đặt ${service.name}, ${money(service.basePrice)}, ${service.durationMinutes} phút`} onPress={() => router.push({ pathname: '/(customer)/booking', params: { serviceId: service.id } })} style={({ pressed }) => [S.card, { padding: 16, gap: 10 }, pressed && { backgroundColor: C.selected }]}>
          <View style={{ flexDirection: 'row', alignItems: 'center', gap: 12 }}><View style={{ width: 40, height: 40, borderRadius: 13, backgroundColor: C.selected, alignItems: 'center', justifyContent: 'center' }}><Ionicons name="sparkles-outline" size={21} color={C.navy} /></View><Text style={[S.label, { flex: 1, fontSize: 15, lineHeight: 22 }]}>{service.name}</Text><Ionicons name="chevron-forward" size={17} color={C.muted} /></View>
          <View style={S.row}><Text style={S.body}>{service.durationMinutes} phút</Text><Text style={[S.label, { fontSize: 15 }]}>{money(service.basePrice)}</Text></View>
        </Pressable>)}
      </View>
      <View style={[S.card, { backgroundColor: C.peachLight, borderColor: '#F9DFC5', padding: 16, gap: 6 }]}>
        <Text accessibilityRole="header" style={S.heading}>Ưu đãi & thành viên</Text>
        <Text style={[S.body, { color: '#735C4C' }]}>Xem mã dành cho bạn và điểm tích lũy.</Text>
        <LinkRow title="Ưu đãi của tôi" icon="pricetag-outline" onPress={() => router.push('/(customer)/promotions')} />
        <LinkRow title="Hạng thành viên" icon="ribbon-outline" onPress={() => router.push('/(customer)/loyalty')} />
      </View>
    </>}
  </Page>;
}
