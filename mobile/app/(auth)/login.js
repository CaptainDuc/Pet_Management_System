import { useEffect, useRef, useState } from 'react';
import { Pressable, Text, View } from 'react-native';
import { router } from 'expo-router';
import { useAuthStore } from '../../src/store/authStore';
import { C, S } from '../../src/theme';
import { AuthPage, Button, Field } from '../../src/ui';
import { Ionicons } from '@expo/vector-icons';
import tokenStorage from '../../src/tokenStorage';

export default function Login() {
  const submitRef = useRef(null);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [remember, setRemember] = useState(true);
  useEffect(() => { let active = true; tokenStorage.getRemember().then(value => { if (active) setRemember(value); }); return () => { active = false; }; }, []);
  const [error, setError] = useState('');
  const [fieldErrors, setFieldErrors] = useState({});
  const passwordRef = useRef(null);
  const { login, isLoading } = useAuthStore();
  const submit = async () => {
    if (isLoading) return;
    const errors = {};
    if (!email.trim()) errors.email = 'Vui lòng nhập địa chỉ email.';
    else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())) errors.email = 'Định dạng email không hợp lệ.';
    if (!password) errors.password = 'Vui lòng nhập mật khẩu.';
    setFieldErrors(errors); setError('');
    if (Object.keys(errors).length) return;
    try { await login(email, password, remember); router.replace('/(customer)/dashboard'); }
    catch (err) { setError(err.status === 401 ? 'Email hoặc mật khẩu không chính xác. Vui lòng kiểm tra và thử lại.' : err.message); }
  };
  return <AuthPage title="Chào bạn trở lại!" subtitle="Đăng nhập để tiếp tục chăm sóc những người bạn nhỏ của mình." back={false} submitRef={submitRef}>
    <View style={{ gap: 18 }}>
      {error ? <View style={{ padding: 14, borderRadius: 11, backgroundColor: '#FEF3F2', borderWidth: 1, borderColor: '#FECDCA' }}><Text accessibilityRole="alert" style={S.error}>{error}</Text></View> : null}
      <Field label="Email" placeholder="Email address" value={email} onChangeText={value => { setEmail(value); setError(''); setFieldErrors(previous => ({ ...previous, email: undefined })); }} error={fieldErrors.email} keyboardType="email-address" autoCapitalize="none" autoComplete="email" textContentType="username" editable={!isLoading} returnKeyType="next" onSubmitEditing={() => passwordRef.current?.focus()} />
      <View style={{ gap: 2 }}>
        <View style={S.row}><Text style={S.label}>Mật khẩu</Text><Pressable accessibilityRole="button" onPress={() => router.push('/(auth)/forgot')} style={{ minHeight: 48, justifyContent: 'center' }}><Text style={[S.body, { color: C.navy, fontSize: 13 }]}>Quên mật khẩu?</Text></Pressable></View>
        <Field ref={passwordRef} accessibilityLabel="Mật khẩu" placeholder="Password" value={password} onChangeText={value => { setPassword(value); setError(''); setFieldErrors(previous => ({ ...previous, password: undefined })); }} error={fieldErrors.password} secureTextEntry autoComplete="current-password" textContentType="password" autoCapitalize="none" editable={!isLoading} returnKeyType="go" onSubmitEditing={submit} />
      </View>
      <Pressable accessibilityRole="checkbox" accessibilityLabel="Ghi nhớ đăng nhập" accessibilityState={{ checked: remember, disabled: isLoading }} disabled={isLoading} onPress={() => setRemember(value => !value)} style={{ minHeight: 48, flexDirection: 'row', gap: 12, alignItems: 'center' }}>
        <Ionicons name={remember ? 'checkbox' : 'square-outline'} size={24} color={C.navy} /><Text style={S.body}>Ghi nhớ đăng nhập</Text>
      </Pressable>
      <View ref={submitRef} collapsable={false}>
        <Button title={isLoading ? 'Đang đăng nhập...' : 'Đăng nhập'} onPress={submit} disabled={isLoading} />
      </View>
      <View style={{ borderTopWidth: 1, borderTopColor: C.border, marginTop: 2, paddingTop: 10, flexDirection: 'row', flexWrap: 'wrap', alignItems: 'center', justifyContent: 'center' }}><Text style={S.body}>Chưa có tài khoản? </Text><Pressable accessibilityRole="button" onPress={() => router.push('/(auth)/register')} style={{ minHeight: 48, justifyContent: 'center' }}><Text style={[S.label, { color: C.navy }]}>Đăng ký ngay</Text></Pressable></View>
    </View>
  </AuthPage>;
}
