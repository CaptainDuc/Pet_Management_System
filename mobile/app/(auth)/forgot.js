import { useState } from 'react';
import { Text, View } from 'react-native';
import { router } from 'expo-router';
import api from '../../src/api/client';
import { S } from '../../src/theme';
import { AuthPage, Button, Field } from '../../src/ui';

export default function ForgotPassword() {
  const [email, setEmail] = useState('');
  const [challenge, setChallenge] = useState(null);
  const [code, setCode] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const request = async () => {
    if (!email.trim()) return setError('Vui lòng nhập email.');
    setBusy(true); setError('');
    try { setChallenge(await api.post('/auth/password/forgot', { email: email.trim() })); }
    catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  const reset = async () => {
    if (!/^\d{6}$/.test(code) || password.length < 6) return setError('Nhập mã 6 chữ số và mật khẩu mới từ 6 ký tự.');
    setBusy(true); setError('');
    try {
      await api.post('/auth/password/reset', { challengeId: challenge.challengeId, email: challenge.email, code, newPassword: password });
      router.replace('/(auth)/login');
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  return <AuthPage title="Đặt lại mật khẩu" subtitle="Chúng tôi sẽ gửi mã xác nhận tới email của bạn.">
    <View style={{ gap: 18, marginBottom: 20 }}>
      {challenge ? <>
        <Text style={S.body}>Mã đã gửi tới {challenge.email}</Text>
        <Field label="Mã xác nhận" value={code} onChangeText={setCode} keyboardType="number-pad" maxLength={6} />
        <Field label="Mật khẩu mới" value={password} onChangeText={setPassword} secureTextEntry />
        {error ? <Text style={S.error}>{error}</Text> : null}
        <Button title={busy ? 'Đang đổi...' : 'Đổi mật khẩu'} onPress={reset} disabled={busy} />
        <Button title="Gửi lại mã" secondary onPress={request} disabled={busy} />
      </> : <>
        <Field label="Email" value={email} onChangeText={setEmail} keyboardType="email-address" autoCapitalize="none" />
        {error ? <Text style={S.error}>{error}</Text> : null}
        <Button title={busy ? 'Đang gửi...' : 'Gửi mã'} onPress={request} disabled={busy} />
      </>}
    </View>
    <Button title="Quay lại đăng nhập" secondary onPress={() => router.replace('/(auth)/login')} />
  </AuthPage>;
}
