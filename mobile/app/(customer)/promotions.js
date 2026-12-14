import { useCallback, useState } from 'react';
import { Text, View } from 'react-native';
import { router, useFocusEffect } from 'expo-router';
import api, { rows } from '../../src/api/client';
import { S, money } from '../../src/theme';
import { Badge, Button, Message, Page } from '../../src/ui';

export default function Promotions() {
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const load = useCallback(async () => {
    setLoading(true); setError('');
    try { setItems(rows(await api.get('/promotions/mine')).filter(item => item.active)); }
    catch (err) { setError(err.message); }
    finally { setLoading(false); }
  }, []);
  useFocusEffect(useCallback(() => { load(); }, [load]));
  return <Page title="Ưu đãi của tôi" subtitle="Mã được tặng cho tài khoản của bạn, dùng khi đặt lịch.">
    <Message loading={loading} error={error} emptyTitle="Ưu đãi dành riêng cho bạn" empty={!loading && !items.length ? 'Hiện chưa có mã khả dụng. Những ưu đãi mới sẽ được cập nhật tại đây.' : null} icon="pricetag-outline" retry={load} />
    {items.map(item => <View key={item.id} style={S.card}>
      <Text style={S.heading}>{item.name}</Text>
      <Badge title={item.code} icon="pricetag-outline" tone="warm" />
      <Text style={S.body}>{item.discountType === 'PERCENTAGE' ? `Giảm ${item.discountValue}%` : `Giảm ${money(item.discountValue)}`}
        {item.minOrderAmount ? ` · Đơn từ ${money(item.minOrderAmount)}` : ''}</Text>
      <Text style={S.body}>Hạn dùng: {item.endDate || 'Theo điều kiện chương trình'}</Text>
      <Button title="Đặt lịch sử dụng mã" secondary onPress={() => router.push({ pathname: '/(customer)/booking', params: { promotionCode: item.code } })} />
    </View>)}
  </Page>;
}
