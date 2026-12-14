import { useCallback, useState } from 'react';
import { Text, View } from 'react-native';
import { useFocusEffect } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import api from '../../src/api/client';
import { C, F, S } from '../../src/theme';
import { Message, Page } from '../../src/ui';

export default function Loyalty() {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const load = useCallback(async () => {
    setLoading(true); setError('');
    try { setData(await api.get('/loyalty/me')); }
    catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  return <Page title="Hạng thành viên" subtitle="Điểm được tính từ giao dịch và dịch vụ đã hoàn tất.">
    <Message loading={loading} error={error} retry={load} />
    {data && <View style={[S.card, { backgroundColor: C.peachLight, borderColor: '#F9DFC5', padding: 24, gap: 18 }]}>
      <View style={[S.row, { justifyContent: 'flex-start' }]}><View style={{ width: 48, height: 48, borderRadius: 16, backgroundColor: C.peach, alignItems: 'center', justifyContent: 'center' }}><Ionicons name="ribbon-outline" size={26} color={C.navy} /></View><Text style={[S.heading, { flex: 1 }]}>{data.tier === 'CHƯA CÓ HẠNG' ? 'Thành viên mới' : `Hạng ${data.tier}`}</Text></View>
      <View style={{ gap: 4 }}><Text style={S.body}>Điểm hiện có</Text><Text style={{ fontFamily: F.display, fontSize: 36, lineHeight: 44, color: C.navy }}>{Number(data.points || 0).toLocaleString('vi-VN')}</Text></View>
      <View style={[S.row, { borderTopWidth: 1, borderTopColor: '#F2D7BD', paddingTop: 16 }]}><Text style={[S.body, { flex: 1 }]}>Tổng điểm tích lũy</Text><Text style={S.label}>{Number(data.lifetimePoints || 0).toLocaleString('vi-VN')}</Text></View>
    </View>}
  </Page>;
}
