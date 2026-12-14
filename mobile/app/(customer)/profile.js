import { useCallback, useRef, useState } from 'react';
import { Alert, BackHandler, Image, Keyboard, Text, View, useWindowDimensions } from 'react-native';
import { router, useFocusEffect } from 'expo-router';
import * as ImagePicker from 'expo-image-picker';
import { Ionicons } from '@expo/vector-icons';
import api from '../../src/api/client';
import { useAuthStore } from '../../src/store/authStore';
import { C, S } from '../../src/theme';
import { Button, Field, LinkRow, Page } from '../../src/ui';

function PasswordForm({ onClose }) {
  const { height } = useWindowDimensions();
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const nextRef = useRef(null);
  const confirmRef = useRef(null);
  useFocusEffect(useCallback(() => {
    const listener = BackHandler.addEventListener('hardwareBackPress', () => {
      if (!busy) onClose();
      return true;
    });
    return () => listener.remove();
  }, [busy, onClose]));

  const submit = async () => {
    if (busy) return;
    Keyboard.dismiss();
    if (!current.trim()) return setError('Vui lòng nhập mật khẩu hiện tại.');
    if (current.length > 72) return setError('Mật khẩu hiện tại quá dài. Vui lòng kiểm tra lại.');
    if (!next.trim() || next.length < 6 || next.length > 72) return setError('Mật khẩu mới phải có từ 6 đến 72 ký tự.');
    if (next !== confirm) return setError('Mật khẩu nhập lại chưa khớp với mật khẩu mới.');
    setBusy(true);
    setError('');
    let session;
    try {
      session = await api.post('/users/me/password', { currentPassword: current, newPassword: next, confirmPassword: confirm });
    } catch (err) {
      setError(err.message || 'Chưa đổi được mật khẩu. Vui lòng thử lại.');
      setBusy(false);
      return;
    }
    try {
      await useAuthStore.getState().acceptSession(session);
      onClose('Đã đổi mật khẩu. Bạn có thể tiếp tục sử dụng ứng dụng.');
    } catch {
      onClose('Đã đổi mật khẩu. Chưa lưu được phiên đăng nhập trên thiết bị này. Vui lòng đăng nhập lại bằng mật khẩu mới.');
    }
  };
  const edit = setter => value => { setter(value); setError(''); };
  return <Page title="Đổi mật khẩu">
    <View style={{ gap: height < 680 ? 10 : 18 }}>
      <Field label="Mật khẩu hiện tại" value={current} onChangeText={edit(setCurrent)} secureTextEntry
        autoCapitalize="none" autoComplete="current-password" editable={!busy} returnKeyType="next" onSubmitEditing={() => nextRef.current?.focus()} />
      <Field ref={nextRef} label="Mật khẩu mới" placeholder="Từ 6 đến 72 ký tự" value={next} onChangeText={edit(setNext)} secureTextEntry
        autoCapitalize="none" autoComplete="new-password" editable={!busy} returnKeyType="next" onSubmitEditing={() => confirmRef.current?.focus()} />
      <Field ref={confirmRef} label="Nhập lại mật khẩu mới" value={confirm} onChangeText={edit(setConfirm)} secureTextEntry
        autoCapitalize="none" autoComplete="new-password" editable={!busy} returnKeyType="done" onSubmitEditing={submit} />
      <View style={{ gap: 10 }}>
        {error ? <Text accessibilityRole="alert" accessibilityLiveRegion="assertive" style={S.error}>{error}</Text> : null}
        <Button title={busy ? 'Đang đổi mật khẩu…' : 'Lưu mật khẩu mới'} disabled={busy} onPress={submit} />
        <Button title="Quay lại hồ sơ" secondary disabled={busy} onPress={() => onClose()} />
      </View>
    </View>
  </Page>;
}

export default function Profile() {
  const user = useAuthStore(state => state.user);
  const logout = useAuthStore(state => state.logout);
  const [name, setName] = useState(user?.fullName || '');
  const [phone, setPhone] = useState(user?.phone || '');
  const [avatar, setAvatar] = useState(user?.avatarUrl || '');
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
  const closePassword = useCallback((message = '') => {
    setChangingPassword(false);
    setSuccess(message);
  }, []);
  if (changingPassword) return <PasswordForm onClose={closePassword} />;
  return <Page title="Hồ sơ cá nhân" subtitle="Quản lý thông tin tài khoản của bạn.">
    {error ? <Text style={S.error}>{error}</Text> : null}
    {success ? <Text accessibilityRole="alert" accessibilityLiveRegion="polite" style={[S.body, { color: C.navy, backgroundColor: C.selected, padding: 16, borderRadius: 13 }]}>{success}</Text> : null}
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
      <LinkRow title="Đổi mật khẩu" icon="lock-closed-outline" onPress={() => { setError(''); setChangingPassword(true); }} />
      <LinkRow title="Hạng thành viên" detail="Điểm tích lũy và quyền lợi của bạn" icon="ribbon-outline" onPress={() => router.push('/(customer)/loyalty')} />
      <LinkRow title="Ưu đãi của tôi" icon="pricetag-outline" onPress={() => router.push('/(customer)/promotions')} />
      <LinkRow title="Hóa đơn" icon="receipt-outline" onPress={() => router.push('/(customer)/invoices')} />
      <LinkRow title="Trợ lý PetCare" detail="Hỏi về dịch vụ, sản phẩm và đặt lịch cho bé" icon="chatbubble-ellipses-outline" onPress={() => router.push('/(customer)/chat')} />
    </View>
    <Button title="Đăng xuất" secondary onPress={async () => { await logout(); router.replace('/(auth)/login'); }} />
  </Page>;
}
