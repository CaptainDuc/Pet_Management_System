import { useCallback, useState } from 'react';
import { Text, View } from 'react-native';
import { useFocusEffect } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { C, S, dateLabel } from '../../src/theme';
import { Button, Message, Page } from '../../src/ui';

export default function Notifications() {
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const load = useCallback(async () => {
    setLoading(true); setError('');
    try { setItems(rows(await api.get('/notifications?size=50'))); }
    catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  const mark = async item => {
    if (item.isRead) return;
    try { await api.patch(`/notifications/${item.id}`); setItems(old => old.map(row => row.id === item.id ? { ...row, isRead: true } : row)); }
    catch (err) { setError(err.message); }
  };
  return <Page title="Thông báo" subtitle="Cập nhật lịch hẹn và chăm sóc thú cưng.">
    <Message loading={loading} error={error} emptyTitle="Chưa có thông báo" empty={!loading && !items.length ? 'Nhắc lịch và những cập nhật dành cho bé sẽ xuất hiện tại đây.' : null} icon="notifications-outline" retry={load} />
    {items.map(item => <View key={item.id} style={[S.card, !item.isRead && { borderColor: C.sky }]}>
      <Text style={S.label}>{item.title}</Text><Text style={S.body}>{item.body}</Text><Text style={S.body}>{dateLabel(item.createdAt)}</Text>
      {!item.isRead ? <Button title="Đánh dấu đã đọc" secondary onPress={() => mark(item)} /> : null}
    </View>)}
  </Page>;
}
