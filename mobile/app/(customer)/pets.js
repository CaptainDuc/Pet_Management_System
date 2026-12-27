import { useCallback, useEffect, useState } from 'react';
import { Alert, BackHandler, Image, Pressable, Text, useWindowDimensions, View } from 'react-native';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import * as ImagePicker from 'expo-image-picker';
import { Ionicons } from '@expo/vector-icons';
import api, { rows } from '../../src/api/client';
import { C, S } from '../../src/theme';
import { Badge, Button, Choice, Field, Message, Page, PetCard } from '../../src/ui';
import { PET_SPECIES, speciesLabel, speciesValue } from '../../src/petSpecies';
import PetPreferences from '../../src/PetPreferences';
import { petAge, petGender } from '../../src/petPresentation';

export default function Pets() {
  const width = useWindowDimensions().width;
  const { petId, create } = useLocalSearchParams();
  const [pets, setPets] = useState([]);
  const [selected, setSelected] = useState(null);
  const [form, setForm] = useState(null);
  const [records, setRecords] = useState([]);
  const [archive, setArchive] = useState(false);
  const [visits, setVisits] = useState([]);
  const [vaccines, setVaccines] = useState([]);
  const [healthError, setHealthError] = useState('');
  const [healthLoading, setHealthLoading] = useState(false);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const load = useCallback(async () => {
    setLoading(true); setError('');
    try {
      const latest = rows(await api.get('/pets?size=50'));
      setPets(latest);
      setSelected(current => current && (latest.find(pet => pet.id === current.id) || current));
    }
    catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  const showPet = useCallback(pet => {
    setSelected({ ...pet }); setArchive(false); setForm(null); setHealthError(''); setError(''); setHealthLoading(true);
  }, []);
  useEffect(() => {
    if (!selected) return;
    let active = true;
    setHealthLoading(true); setHealthError(''); setRecords([]); setVaccines([]);
    const request = archive
      ? Promise.all([api.get(`/medical/records/pet/${selected.id}`), api.get(`/medical/vaccinations/pet/${selected.id}`)])
      : api.get(`/pets/${selected.id}/care-history`);
    request.then(result => {
      if (!active) return;
      if (archive) {
        setRecords(rows(result[0]).sort((a, b) => (b.visitDate || '').localeCompare(a.visitDate || '')));
        setVaccines(rows(result[1]));
      } else setVisits(rows(result));
    })
      .catch(err => { if (active) setHealthError(err.message); })
      .finally(() => { if (active) setHealthLoading(false); });
    return () => { active = false; };
  }, [selected, archive]);
  useEffect(() => {
    if (create === '1' || create === 'booking') {
      setSelected(null); setForm({ name: '', species: '', gender: '', bookingAfterSave: create === 'booking' }); setError('');
      router.setParams({ create: '' });
    } else if (petId) {
      const pet = pets.find(item => item.id === petId);
      if (pet) { showPet(pet); router.setParams({ petId: '' }); }
    }
  }, [petId, create, pets, showPet]);
  useFocusEffect(useCallback(() => {
    const listener = BackHandler.addEventListener('hardwareBackPress', () => {
      if (busy) return true;
      if (form) { setForm(null); setError(''); return true; }
      if (selected) { setSelected(null); return true; }
      return false;
    });
    return () => listener.remove();
  }, [form, selected, busy]));
  const change = key => value => setForm(previous => ({ ...previous, [key]: value }));
  const photo = async () => {
    try {
      const picked = await ImagePicker.launchImageLibraryAsync({ mediaTypes: ImagePicker.MediaTypeOptions.Images, allowsEditing: true, aspect: [1, 1], quality: .35, base64: true });
      if (picked.canceled) return;
      const base64 = picked.assets[0]?.base64;
      if (!base64?.startsWith('/9j/') || base64.length > 349900) return setError('Vui lòng chọn ảnh JPEG có dung lượng nhỏ hơn.');
      change('photoUrl')(`data:image/jpeg;base64,${base64}`);
    } catch (err) { setError(err.message || 'Chưa mở được thư viện ảnh. Bạn thử lại nhé.'); }
  };
  const save = async () => {
    if (busy) return;
    if (!form.name?.trim()) return setError('Vui lòng nhập tên thú cưng.');
    const species = speciesValue(form.species);
    if (!species) return setError('Vui lòng chọn loài Chó hoặc Mèo.');
    if (form.dateOfBirth && !/^\d{4}-\d{2}-\d{2}$/.test(form.dateOfBirth)) return setError('Ngày sinh cần có dạng YYYY-MM-DD.');
    if (form.weight && (!Number.isFinite(Number(form.weight)) || Number(form.weight) <= 0)) return setError('Cân nặng phải là số lớn hơn 0.');
    setBusy(true); setError('');
    try {
      const body = { name: form.name.trim(), species, breedId: form.breedId || null, gender: form.gender || null,
        dateOfBirth: form.dateOfBirth || null, weight: form.weight ? Number(form.weight) : null, photoUrl: form.photoUrl || null, allergies: (form.allergies || '').trim(), notes: form.notes || null };
      const saved = form.id ? await api.put(`/pets/${form.id}`, body) : await api.post('/pets', body);
      setForm(null); setSelected(null);
      if (form.bookingAfterSave) {
        router.navigate({ pathname: '/(customer)/booking', params: { petId: saved.id } });
      } else {
        await load();
      }
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const remove = pet => Alert.alert('Xóa hồ sơ?', `Xóa hồ sơ của ${pet.name}? Lịch sử chăm sóc vẫn được lưu giữ.`, [
    { text: 'Giữ lại', style: 'cancel' }, { text: 'Xóa hồ sơ', style: 'destructive', onPress: async () => {
      try { await api.delete(`/pets/${pet.id}`); setSelected(null); await load(); }
      catch (err) { setError(err.message); }
    } },
  ]);
  const add = () => { setSelected(null); setForm({ name: '', species: '', gender: '' }); setError(''); };
  const gender = petGender(selected?.gender);
  return <Page scrollKey={form ? 'form' : selected?.id || 'list'} title={form ? (form.id ? 'Chỉnh sửa hồ sơ' : 'Thêm người bạn nhỏ') : selected ? selected.name : 'Thú cưng của tôi'} subtitle={form ? 'Một hồ sơ nhỏ để chăm bé chu đáo hơn.' : selected ? 'Thông tin và hành trình chăm sóc của bé.' : 'Mỗi bé có một nơi riêng để lưu giữ những điều quan trọng.'}>
    {error && (form || selected) ? <Text accessibilityRole="alert" style={S.error}>{error}</Text> : null}
    {form ? <>
      <View style={[S.card, { gap: 18 }]}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 16 }}>
          <View style={{ width: 80, height: 80, borderRadius: 16, backgroundColor: C.selected, alignItems: 'center', justifyContent: 'center', overflow: 'hidden' }}>{form.photoUrl ? <Image source={{ uri: form.photoUrl }} style={{ width: 80, height: 80 }} /> : <Ionicons name="paw-outline" size={34} color={C.navy} />}</View>
          <View style={{ flex: 1, gap: 8 }}><Text style={S.label}>Ảnh của bé</Text><Button title="Chọn ảnh" secondary disabled={busy} onPress={photo} /></View>
        </View>
        <Field label="Tên thú cưng" placeholder="Ví dụ: Milo, Mimi..." value={form.name || ''} onChangeText={change('name')} editable={!busy} />
        <Text style={S.label}>Loài</Text>
        <View accessibilityRole="radiogroup" accessibilityLabel="Loài thú cưng" style={{ flexDirection: 'row', gap: 12 }}>
          {PET_SPECIES.map(item => <View key={item.value} style={{ flex: 1 }}><Choice title={item.label} disabled={busy} selected={form.species === item.value} onPress={() => { if (!busy) setForm(previous => ({ ...previous, species: item.value, breedId: previous.species === item.value ? previous.breedId : null })); }} /></View>)}
        </View>
        <Text style={S.label}>Giới tính</Text>
        <View accessibilityRole="radiogroup" accessibilityLabel="Giới tính thú cưng" style={{ flexDirection: width < 380 ? 'column' : 'row', gap: 10 }}>
          {[{ value: 'MALE', label: 'Đực' }, { value: 'FEMALE', label: 'Cái' }, { value: '', label: 'Chưa rõ' }].map(item => <View key={item.label} style={{ flex: 1 }}><Choice title={item.label} disabled={busy} selected={(petGender(form.gender)?.label || '') === (petGender(item.value)?.label || '')} onPress={() => { if (!busy) change('gender')(item.value); }} /></View>)}
        </View>
        <Field label="Ngày sinh (YYYY-MM-DD)" placeholder="Ví dụ: 2023-08-15" value={form.dateOfBirth || ''} onChangeText={change('dateOfBirth')} editable={!busy} />
        <Field label="Cân nặng (kg)" placeholder="Ví dụ: 4.5" value={String(form.weight || '')} onChangeText={change('weight')} keyboardType="decimal-pad" editable={!busy} />
        <Field label="Dị ứng thực phẩm (cách nhau bằng dấu phẩy)" placeholder="Ví dụ gà, sữa, hải sản" value={form.allergies || ''} onChangeText={change('allergies')} maxLength={500} editable={!busy} />
        <Field label="Giống và những điều cần lưu ý" placeholder="Giống, thói quen của bé..." value={form.notes || ''} onChangeText={change('notes')} multiline editable={!busy} />
      </View>
      <Button title={busy ? 'Đang lưu...' : form.bookingAfterSave ? 'Lưu và tiếp tục đặt lịch' : 'Lưu hồ sơ của bé'} icon="checkmark-outline" disabled={busy} onPress={save} />
      <Button title="Để sau" secondary disabled={busy} onPress={() => { setForm(null); setError(''); }} />
    </> : selected ? <>
      <Button title="Về danh sách thú cưng" secondary icon="arrow-back-outline" onPress={() => setSelected(null)} />
      <View style={S.card}>
        <View style={{ flexDirection: 'row', gap: 16, alignItems: 'center' }}>
          <View style={{ width: 88, height: 88, borderRadius: 16, backgroundColor: C.selected, overflow: 'hidden', alignItems: 'center', justifyContent: 'center' }}>{selected.photoUrl ? <Image source={{ uri: selected.photoUrl }} resizeMode="contain" style={{ width: 88, height: 88 }} /> : <Ionicons name="paw-outline" size={38} color={C.navy} />}</View>
          <View style={{ flex: 1, gap: 7 }}><Text style={S.heading}>{selected.name}</Text><Text style={S.body}>{speciesLabel(selected.species)} · {gender?.label || 'Chưa rõ giới tính'}</Text><Text style={S.body}>{petAge(selected.dateOfBirth)}</Text><Text style={S.body}>{selected.weight ? `${selected.weight} kg` : 'Chưa có cân nặng'}</Text></View>
        </View>
        {selected.allergies ? <Text style={S.body}>Dị ứng thực phẩm · {selected.allergies}</Text> : null}
        {selected.notes ? <Text style={S.body}>{selected.notes}</Text> : null}
        <Button title="Chỉnh sửa hồ sơ" secondary icon="create-outline" onPress={() => setForm({ ...selected, species: speciesValue(selected.species), weight: selected.weight ? String(selected.weight) : '' })} />
      </View>
      <PetPreferences key={selected.id} petId={selected.id} />
      <Text style={S.heading}>{archive ? 'Hồ sơ y tế đã lưu' : 'Lịch sử chăm sóc'}</Text>
      {healthLoading || healthError ? <Message loading={healthLoading} error={healthError} retry={() => setSelected({ ...selected })} /> : !archive ? (
        visits.length ? <View style={S.card}>{visits.map(visit => <View key={visit.itemId} style={{ gap: 6 }}>
          <Text style={S.label}>{visit.serviceName}</Text>
          <Text style={S.body}>{[visit.visitAt && new Date(visit.visitAt).toLocaleDateString('vi-VN'), visit.staffName].filter(Boolean).join(' · ')}</Text>
          <Text style={S.body}>{visit.careResult || 'Chưa có ghi chú cho dịch vụ này.'}</Text>
        </View>)}</View> : <Message emptyTitle="Bé chưa có dịch vụ đã hoàn tất" empty="Kết quả sẽ xuất hiện sau buổi chăm sóc." icon="document-text-outline" />
      ) : <>
        <Text style={S.heading}>Lịch sử khám</Text>
        {records.length ? <View style={S.card}>{records.map(item => <View key={item.id} style={{ gap: 6 }}><Text style={S.label}>{item.visitDate}</Text><Text style={S.body}>{item.diagnosis || 'Chưa ghi chẩn đoán'}{item.treatment ? ` · ${item.treatment}` : ''}</Text></View>)}</View> : <Message emptyTitle="Chưa có hồ sơ khám đã lưu" empty="Các ghi nhận y tế trước đây của bé xuất hiện tại đây." icon="document-text-outline" />}
        <Text style={S.heading}>Hồ sơ tiêm chủng</Text>
        {vaccines.length ? <View style={S.card}>{vaccines.map(item => <View key={item.id} style={{ gap: 7 }}><Text style={S.label}>{item.vaccineName}</Text><Text style={S.body}>Ngày tiêm: {item.administeredDate || 'Chưa cập nhật'}</Text>{item.nextDueDate ? <Badge title={`Nhắc lại: ${item.nextDueDate}`} icon="calendar-outline" /> : null}</View>)}</View> : <Message emptyTitle="Chưa có hồ sơ tiêm" empty="Thông tin tiêm chủng đã ghi nhận sẽ được hiển thị tại đây." icon="medical-outline" />}
      </>}
      <Button title={archive ? 'Trở về kết quả chăm sóc' : 'Xem hồ sơ y tế đã lưu'} secondary icon="document-text-outline" onPress={() => { setHealthLoading(true); setArchive(!archive); }} />
      <Button title="Đặt lịch cho bé" icon="calendar-outline" onPress={() => router.push({ pathname: '/(customer)/booking', params: { petId: selected.id } })} />
      <Pressable accessibilityRole="button" accessibilityLabel="Xóa hồ sơ thú cưng" onPress={() => remove(selected)} style={{ minHeight: 48, justifyContent: 'center', alignItems: 'center' }}><Text style={S.error}>Xóa hồ sơ thú cưng</Text></Pressable>
    </> : <>
      <Message loading={loading} error={error} empty={!loading && !pets.length ? 'Thêm hồ sơ đầu tiên để lưu thông tin và đặt lịch chăm sóc cho bé.' : null} emptyTitle="Chào đón người bạn nhỏ" actionTitle="Thêm thú cưng" onAction={add} retry={load} />
      {!loading && !!pets.length && <><Button title="Thêm thú cưng" icon="add-outline" onPress={add} /><View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 16 }}>{pets.map((pet, index) => <View key={pet.id} style={{ width: width >= 800 ? '48%' : '100%' }}><PetCard pet={pet} warm={!!(index % 2)} onPress={() => showPet(pet)} /></View>)}</View></>}
    </>}
  </Page>;
}
