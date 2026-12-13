import { useState } from 'react';
import { Alert, Image, Pressable, Text, View } from 'react-native';
import { router } from 'expo-router';
import * as ImagePicker from 'expo-image-picker';
import { Ionicons } from '@expo/vector-icons';
import api from '../../src/api/client';
import { useAuthStore } from '../../src/store/authStore';
import { C, S } from '../../src/theme';
import { Button, Field, LinkRow, Page } from '../../src/ui';

export default function Profile() {
  const user = useAuthStore(state => state.user);
  const logout = useAuthStore(state => state.logout);
  const [name, setName] = useState(user?.fullName || '');
  const [phone, setPhone] = useState(user?.phone || '');
  const [avatar, setAvatar] = useState(user?.avatarUrl || '');
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState('');
  const [editing, setEditing] = useState(false);
  const [changingPassword, setChangingPassword] = useState(false);
  const pick = async () => {
    try {
      const result = await ImagePicker.launchImageLibraryAsync({ mediaTypes: ImagePicker.MediaTypeOptions.Images, allowsEditing: true, aspect: [1, 1], quality: .35, base64: true });
      if (result.canceled) return;
      const base64 = result.assets[0]?.base64;
      if (!base64?.startsWith('/9j/') || base64.length > 349900) return Alert.alert('Ảnh chưa phù hợp', 'Vui lòng chọn ảnh JPEG nhỏ hơn.');
      setAvatar(`data:image/jpeg;base64,${base64}`);
    } catch { setError('Chưa mở được thư viện ảnh. Bạn thử lại nhé.'); }
  };
  const save = async () => {
    if (!name.trim()) return setError('Họ tên không được để trống.');
    setBusy(true); setError(''); setSuccess('');
    try {
      const updated = await api.put('/users/me', { fullName: name.trim(), phone: phone.trim(), avatarUrl: avatar || null });
      useAuthStore.setState({ user: updated }); setSuccess('Đã lưu thông tin tài khoản của bạn.'); setEditing(false);
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const password = async () => {
    if (!current || next.length < 6 || next !== confirm) return setError('Nhập mật khẩu hiện tại; mật khẩu mới từ 6 ký tự và xác nhận phải khớp.');
    setBusy(true); setError(''); setSuccess('');
    try {
      const session = await api.post('/users/me/password', { currentPassword: current, newPassword: next, confirmPassword: confirm });
      await useAuthStore.getState().acceptSession(session);
      setCurrent(''); setNext(''); setConfirm(''); setSuccess('Đã đổi mật khẩu. Bạn có thể tiếp tục sử dụng ứng dụng.');
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  return <Page title="Hồ sơ cá nhân" subtitle="Quản lý thông tin tài khoản của bạn.">
    {error ? <Text style={S.error}>{error}</Text> : null}
    {success ? <Text accessibilityRole="alert" style={[S.body, { color: C.navy, backgroundColor: C.selected, padding: 16, borderRadius: 13 }]}>{success}</Text> : null}
    <View style={[S.card, { gap: 13 }]}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 16 }}>
        {avatar ? <Image source={{ uri: avatar }} style={{ width: 72, height: 72, borderRadius: 36 }} /> : <View style={{ width: 72, height: 72, borderRadius: 36, alignItems: 'center', justifyContent: 'center', backgroundColor: '#FFDFBF' }}><Ionicons name="person-outline" size={30} color={C.navy} /></View>}
        <View style={{ flex: 1, gap: 5 }}><Text style={S.heading}>{user?.fullName}</Text><Text style={S.body}>Tài khoản khách hàng</Text></View>
      </View>
      <Text style={S.body}>{user?.email}</Text>
      {!editing && <Button title="Chỉnh sửa thông tin" secondary icon="create-outline" onPress={() => { setEditing(true); setError(''); setSuccess(''); }} />}
      {editing && <>
      <Button title="Chọn ảnh đại diện" secondary onPress={pick} />
      <Field label="Họ và tên" value={name} onChangeText={setName} />
      <Field label="Số điện thoại" value={phone} onChangeText={setPhone} keyboardType="phone-pad" />
      <Text style={S.label}>Email (không thể đổi)</Text><Text style={S.body}>{user?.email}</Text>
      <Button title={busy ? 'Đang lưu...' : 'Lưu hồ sơ'} disabled={busy} onPress={save} />
      <Button title="Để sau" secondary disabled={busy} onPress={() => { setName(user?.fullName || ''); setPhone(user?.phone || ''); setAvatar(user?.avatarUrl || ''); setEditing(false); setError(''); }} />
      </>}
    </View>
    <View style={[S.card, { padding: 4, gap: 0 }]}>
      <LinkRow title="Hạng thành viên" detail="Điểm tích lũy và quyền lợi của bạn" icon="ribbon-outline" onPress={() => router.push('/(customer)/loyalty')} />
      <LinkRow title="Ưu đãi của tôi" icon="pricetag-outline" onPress={() => router.push('/(customer)/promotions')} />
      <LinkRow title="Hóa đơn" icon="receipt-outline" onPress={() => router.push('/(customer)/invoices')} />
      <LinkRow title="Trợ lý PetCare" detail="Hỏi về dịch vụ, sản phẩm và đặt lịch cho bé" icon="chatbubble-ellipses-outline" onPress={() => router.push('/(customer)/chat')} />
    </View>
    <View style={[S.card, { gap: 13 }]}>
      <Pressable accessibilityRole="button" accessibilityState={{ expanded: changingPassword }} onPress={() => setChangingPassword(value => !value)} style={[S.row, { minHeight: 48 }]}><View style={{ flexDirection: 'row', gap: 12, alignItems: 'center', flex: 1 }}><Ionicons name="lock-closed-outline" size={22} color={C.navy} /><Text style={S.label}>Đổi mật khẩu</Text></View><Ionicons name={changingPassword ? 'chevron-up' : 'chevron-down'} size={18} color={C.muted} /></Pressable>
      {changingPassword && <>
      <Field label="Mật khẩu hiện tại" value={current} onChangeText={setCurrent} secureTextEntry />
      <Field label="Mật khẩu mới" value={next} onChangeText={setNext} secureTextEntry />
      <Field label="Nhập lại mật khẩu mới" value={confirm} onChangeText={setConfirm} secureTextEntry />
      <Button title={busy ? 'Đang xử lý...' : 'Đổi mật khẩu'} disabled={busy} onPress={password} />
      </>}
    </View>
    <Button title="Đăng xuất" secondary onPress={async () => { await logout(); router.replace('/(auth)/login'); }} />
  </Page>;
}
