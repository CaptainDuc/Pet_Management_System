import { useState } from 'react';
import { Text, View } from 'react-native';
import { router } from 'expo-router';
import api from '../../src/api/client';
import { useAuthStore } from '../../src/store/authStore';
import { S } from '../../src/theme';
import { AuthPage, Button, Field } from '../../src/ui';

export default function Register() {
  const [form, setForm] = useState({ fullName: '', email: '', phone: '', password: '' });
  const [challenge, setChallenge] = useState(null);
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const change = key => value => setForm(previous => ({ ...previous, [key]: value }));
  const request = async () => {
    if (!form.fullName.trim() || !form.email.trim() || form.password.length < 6) return setError('Nhập họ tên, email và mật khẩu từ 6 ký tự.');
    setBusy(true); setError('');
    try { setChallenge(await api.post('/auth/register', { ...form, fullName: form.fullName.trim(), email: form.email.trim(), phone: form.phone.trim() || null })); }
    catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const verify = async () => {
    if (!/^\d{6}$/.test(code)) return setError('Mã xác nhận gồm 6 chữ số.');
    setBusy(true); setError('');
    try {
      const session = await api.post('/auth/register/verify', { challengeId: challenge.challengeId, email: challenge.email, code });
      await useAuthStore.getState().acceptSession(session);
      router.replace('/(customer)/dashboard');
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const resend = async () => {
    setBusy(true); setError('');
    try { setChallenge(await api.post('/auth/register/resend', { email: challenge.email })); setCode(''); }
    catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  return <AuthPage title={challenge ? 'Xác nhận email' : 'Tạo tài khoản'} subtitle={challenge ? `Mã đã gửi tới ${challenge.email}. Tài khoản sẽ được tạo sau khi xác nhận.` : 'Tạo hồ sơ để đặt lịch chăm sóc cho bé.'}>
    <View style={{ gap: 18, marginBottom: 20 }}>
      {challenge ? <>
        <Field label="Mã xác nhận" value={code} onChangeText={setCode} keyboardType="number-pad" maxLength={6} />
        {error ? <Text style={S.error}>{error}</Text> : null}
        <Button title={busy ? 'Đang xác nhận...' : 'Xác nhận và đăng nhập'} onPress={verify} disabled={busy} />
        <Button title="Gửi lại mã" secondary onPress={resend} disabled={busy} />
      </> : <>
        <Field label="Họ và tên" value={form.fullName} onChangeText={change('fullName')} />
        <Field label="Email" value={form.email} onChangeText={change('email')} keyboardType="email-address" autoCapitalize="none" />
        <Field label="Số điện thoại (không bắt buộc)" value={form.phone} onChangeText={change('phone')} keyboardType="phone-pad" />
        <Field label="Mật khẩu" value={form.password} onChangeText={change('password')} secureTextEntry />
        {error ? <Text style={S.error}>{error}</Text> : null}
        <Button title={busy ? 'Đang gửi mã...' : 'Gửi mã xác nhận'} onPress={request} disabled={busy} />
      </>}
    </View>
    <Button title="Quay lại đăng nhập" secondary onPress={() => router.replace('/(auth)/login')} />
  </AuthPage>;
}
