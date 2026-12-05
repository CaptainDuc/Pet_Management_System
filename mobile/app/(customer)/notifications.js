import { useCallback, useRef, useState } from 'react';
import { Pressable, RefreshControl, Text } from 'react-native';
import { router, useFocusEffect } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { C, S, dateLabel } from '../../src/theme';
import { Button, Message, Page } from '../../src/ui';
import { useNotificationStore } from '../../src/store/notificationStore';

export default function Notifications() {
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [hasMore, setHasMore] = useState(false);
  const page = useRef(0);
  const version = useRef(0);
  const { unread, setUnread } = useNotificationStore();
  const load = useCallback(async (nextPage = 0, quiet = false) => {
    const request = ++version.current;
    if (!quiet) { setLoading(true); setError(''); }
    try {
      const requested = quiet ? Array.from({ length: page.current + 1 }, (_, index) => index) : [nextPage];
      const [pages, count] = await Promise.all([
        Promise.all(requested.map(index => api.get(`/notifications?page=${index}&size=20`))),
        api.get('/notifications/unread-count'),
      ]);
      if (request !== version.current) return;
      const incoming = pages.flatMap(rows);
      setItems(previous => quiet || !nextPage ? incoming : [...new Map([...previous, ...incoming].map(item => [item.id, item])).values()]);
      if (!quiet) page.current = nextPage;
      setHasMore(page.current + 1 < (pages[pages.length - 1]?.totalPages || 1)); setUnread(count.count); setError('');
    } catch (err) { if (request === version.current) setError(err.message); }
    finally { if (request === version.current) setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => {
    load();
    const timer = setInterval(() => load(0, true), 30000);
    return () => { clearInterval(timer); version.current++; };
  }, [load]));
  const mark = async item => {
    if (busy) return;
    setBusy(true); setError('');
    try {
      if (!item.isRead) {
        await api.patch(`/notifications/${item.id}`);
        setItems(old => old.map(row => row.id === item.id ? { ...row, isRead: true } : row));
        setUnread((await api.get('/notifications/unread-count')).count);
      }
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
    if (item.appointmentId) router.push({ pathname: '/(customer)/appointments', params: { appointmentId: item.appointmentId } });
  };
  const markAll = async () => {
    setBusy(true); setError('');
    try { await api.patch('/notifications/read-all'); await load(0, true); }
    catch (err) { setError(err.message); }
    finally { setBusy(false); }
  };
  return <Page title="Thông báo" subtitle="Nhắc lịch và những cập nhật dành cho bé." refreshControl={<RefreshControl refreshing={loading} onRefresh={() => load()} tintColor={C.navy} />}>
    <Text style={S.body}>{unread} thông báo chưa đọc</Text>
    <Button title={busy ? 'Đang cập nhật…' : 'Đánh dấu tất cả đã đọc'} secondary disabled={busy || !unread} onPress={markAll} />
    <Message loading={loading} error={error} emptyTitle="Chưa có thông báo" empty={!loading && !items.length ? 'Nhắc lịch và những cập nhật dành cho bé sẽ xuất hiện tại đây.' : null} icon="notifications-outline" retry={() => load()} />
    {items.map(item => <Pressable key={item.id} accessibilityRole="button" accessibilityLabel={`${item.title}. ${item.isRead ? 'Đã đọc' : 'Chưa đọc'}. ${item.appointmentId ? 'Xem lịch hẹn' : 'Đánh dấu đã đọc'}`} disabled={busy} onPress={() => mark(item)} style={({ pressed }) => [S.card, { gap: 10 }, !item.isRead && { borderColor: C.sky, backgroundColor: C.selected }, pressed && { opacity: .8 }]}>
      <Text style={S.heading}>{item.title}</Text><Text style={S.body}>{item.body}</Text><Text style={S.body}>{item.isRead ? 'Đã đọc' : 'Chưa đọc'} · {dateLabel(item.createdAt)}</Text>
      {item.appointmentId ? <Text style={S.label}>Xem lịch hẹn</Text> : null}
    </Pressable>)}
    {hasMore && <Button title="Xem thông báo cũ hơn" secondary disabled={loading || busy} onPress={() => load(page.current + 1)} />}
  </Page>;
}
