import { useCallback, useEffect, useRef, useState } from 'react';
import { Image, Pressable, RefreshControl, StyleSheet, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useShopCart } from '../../src/ShopCart';
import { appointmentTimeRange } from '../../src/appointmentLifecycle';
import api, { rows } from '../../src/api/client';
import { C, S, dateLabel, money } from '../../src/theme';
import { Button, Field, Message, Page } from '../../src/ui';
import ShopOrders from '../../src/ShopOrders';
import { shopVariants, addToCart, canAddProducts, orderLines, variantLabel } from '../../../web/src/utils/shop';

const species = { BOTH: 'Chó và mèo', DOG: 'Chó', CAT: 'Mèo' };
const styles = StyleSheet.create({
  wrap: { flexDirection:'row', flexWrap:'wrap', gap:8 },
  divider: { borderTopWidth:1, borderColor:C.border, paddingTop:15, gap:10 },
  image: { width:52, height:52, backgroundColor:C.selected, alignItems:'center', justifyContent:'center', borderRadius:14 },
  icon: { width:44, height:44, borderRadius:12, backgroundColor:C.selected, alignItems:'center', justifyContent:'center' },
});

async function all(path) {
  const list = [];
  let page = 0;
  let result;
  do {
    result = await api.get(path, { params:{ page, size:50 } });
    list.push(...rows(result));
    page++;
  } while (page < result.totalPages);
  return list;
}

function Option({ title, selected, onPress, disabled }) {
  return <Pressable accessibilityRole="button" accessibilityState={{ selected, disabled }} disabled={disabled} onPress={onPress}
    style={({ pressed }) => [S.chip,{ maxWidth:'100%', paddingHorizontal:12 },(selected || pressed) && S.chipSelected, disabled && { opacity:0.55 }]}>
    <Text style={[S.label, selected && { color:C.navyPressed }]}>{title}</Text>
  </Pressable>;
}

function Product({ product, variants, code, add, disabled }) {
  const [choice, choose] = useState(null);
  const [expanded, expand] = useState(false);
  const selected = variants.find(v => v.id === choice) || variants[0];
  const icon = { FOOD:'restaurant-outline', CLOTHING:'shirt-outline', CARE:'sparkles-outline' }[code];
  if (!selected) return null;
  return <View style={styles.divider}>
    <Pressable accessibilityRole="button" accessibilityState={{ expanded }} onPress={() => expand(!expanded)} style={S.row}>
      {product.imageUrl ? <Image style={styles.image} source={{ uri:product.imageUrl }} /> :
        <View style={[styles.image,code === 'FOOD' && { backgroundColor:C.peachLight }]}><Ionicons name={icon} color={C.navy} size={24} /></View>}
      <View style={{ flex:1 }}>
        <Text style={[S.label,{fontSize:16}]}>{product.name}</Text>
        <Text style={S.body}>{species[product.species]} · {money(selected.price)}</Text>
        <Text style={S.label}>{expanded ? 'Thu gọn' : 'Chi tiết và chọn loại'}</Text>
      </View>
      <Ionicons name={expanded ? 'chevron-up' : 'chevron-down'} color={C.navy} size={20} />
    </Pressable>
    {expanded && <>
      {!!product.description && <Text style={S.body}>{product.description}</Text>}
      {!!product.allergenTags && <Text style={S.body}>Thành phần cần lưu ý · {product.allergenTags}</Text>}
      <View style={styles.wrap}>{variants.map(v => <Option key={v.id}
        title={variantLabel(v)} selected={selected.id === v.id}
        onPress={() => choose(v.id)} />)}</View>
      <Button title={'Thêm vào giỏ · ' + money(selected.price)} secondary icon="bag-add-outline"
        disabled={disabled} onPress={() => add([selected.id])} />
    </>}
  </View>;
}

export default function Shop() {
  const { addon, view } = useLocalSearchParams();
  const { cart, setCart, storageError } = useShopCart();
  const [tab, setTab] = useState('catalog');
  const [data, setData] = useState(null);
  const [bookingId, setBooking] = useState('');
  const [category, setCategory] = useState('');
  const [search, setSearch] = useState('');
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);
  const [refreshing, setRefreshing] = useState(false);
  const submitting = useRef(false);

  useEffect(() => {
    if (view === 'cart') {
      setTab('cart'); setMessage('');
      router.setParams({ view:'' });
    } else if (addon) {
      setBooking(addon); setTab('catalog'); setCategory(''); setSearch(''); setMessage('');
      router.setParams({ addon:'' });
    }
  }, [addon,view]);

  useFocusEffect(useCallback(() => {
    if (tab === 'orders') return;
    let active = true;
    setError(''); setRefreshing(true);
    Promise.all([api.get('/shop/catalog'),all('/bookings')]).then(([catalog,bookings]) => {
      if (active) setData({ catalog, bookings:bookings.filter(b => canAddProducts(b)) });
    }).catch(err => { if (active) setError(err.message); })
      .finally(() => { if (active) setRefreshing(false); });
    return () => { active = false; };
  }, [tab,reload]));

  const booking = data?.bookings.find(b => b.id === bookingId);
  const invalidBooking = !!bookingId && !booking;
  const entries = Object.entries(cart || {});
  const count = entries.reduce((n,[,qty]) => n + qty,0);
  const products = (data?.catalog.products || []).filter(p => p.active);
  const variants = shopVariants(data?.catalog);
  const productName = id => products.find(p => p.id === variants.get(id)?.productId)?.name;
  const total = entries.reduce((sum,[id,qty]) => sum + (variants.get(id)?.price || 0)*qty,0);
  const visible = products.filter(p => (!category || category===p.categoryId) && p.name.toLowerCase().includes(search.trim().toLowerCase())
    && [...variants.values()].some(v => v.productId === p.id));

  function navigate(next) {
    setMessage(''); setError(''); setTab(next);
  }
  function add(ids) {
    try { setCart(addToCart(cart, ids, variants)); setError(''); }
    catch (err) { setError(err.message); }
  }
  function remove(id, one) {
    const next = { ...cart };
    if (one && next[id] > 1) next[id]--;
    else delete next[id];
    setCart(next); setError('');
  }
  async function checkout() {
    if (submitting.current) return;
    submitting.current = true; setBusy(true); setError('');
    try {
      const order = await api.post('/shop/orders', {
        bookingId:bookingId || null, items:orderLines(cart,variants),
      });
      setCart({}); setBooking('');
      navigate('orders'); setMessage('Đã đặt đơn ' + order.pickupCode + '.');
    } catch (err) { setError(err.message); }
    finally { submitting.current = false; setBusy(false); }
  }
  const footer = tab === 'catalog' && count > 0
    ? <Button title={'Giỏ hàng (' + count + ') · ' + money(total)} icon="bag-handle-outline" disabled={busy} onPress={() => navigate('cart')} />
    : tab === 'cart' && count > 0 ? <Button title={busy ? 'Đang đặt…' : 'Đặt hàng · ' + money(total)}
      disabled={busy || refreshing || !data || invalidBooking || entries.some(([id]) => !variants.has(id))} onPress={checkout} /> : null;

  return <Page title="Cửa hàng" scrollKey={tab + bookingId} footer={footer}
    refreshControl={tab !== 'orders' && data ? <RefreshControl refreshing={refreshing} onRefresh={() => !busy && setReload(n=>n+1)} tintColor={C.navy} /> : undefined}
    subtitle="Nhận tại quầy phòng khám. Thanh toán VietQR sau khi nhân viên xác nhận đơn.">
    <View style={styles.wrap}>
      {[['catalog','Sản phẩm'],['cart','Giỏ (' + count + ')'],['orders','Đơn của tôi']].map(([id,label]) =>
        <Option key={id} title={label} selected={tab===id} disabled={busy} onPress={() => navigate(id)} />)}
    </View>
    {!!message && <Text accessibilityLiveRegion="polite" style={S.label}>{message}</Text>}
    {tab === 'orders' ? <ShopOrders onBrowse={() => navigate('catalog')} /> : <>
      {!!storageError && <Text style={S.error}>{storageError}</Text>}
      <Message loading={!error && (!data || !cart)} error={error} retry={() => setReload(n => n+1)} />
      {data && cart && <>
        {tab === 'cart' ? <>
          {!count && <Message emptyTitle="Giỏ hàng đang trống" empty="Chọn sản phẩm để thêm vào giỏ." actionTitle="Chọn sản phẩm" onAction={() => navigate('catalog')} />}
          {!!count && (!!data.bookings.length || invalidBooking) && <View style={S.card}>
            <Text style={S.heading}>Mua riêng hoặc kèm lịch hẹn</Text>
            <View style={styles.wrap}>
              <Option title="Mua riêng" selected={!bookingId} disabled={busy} onPress={() => setBooking('')} />
              {data.bookings.map(b => <Option key={b.id} title={'BK-' + b.id.slice(0,8).toUpperCase() + ' · ' + dateLabel(appointmentTimeRange(b).start)}
                selected={bookingId===b.id} disabled={busy} onPress={() => setBooking(b.id)} />)}
            </View>
            {invalidBooking && <Text style={S.error}>Lịch này không còn nhận mua kèm. Hãy chọn mua riêng hoặc lịch khác.</Text>}
            {booking && <Text style={S.body}>Tiền dịch vụ {money(booking.totalAmount)} thanh toán riêng.</Text>}
          </View>}
          {entries.map(([id,qty]) => <View key={id} style={S.card}>
            <Text style={S.heading}>{productName(id) || 'Sản phẩm ngừng bán'}</Text>
            {variants.has(id) && <Text style={S.body}>{variantLabel(variants.get(id))} · {money(variants.get(id).price)}</Text>}
            {!variants.has(id) && <Text style={S.error}>Sản phẩm không còn bán. Hãy bỏ món này trước khi đặt.</Text>}
            <View style={S.row}>
              <Pressable accessibilityLabel="Giảm số lượng" accessibilityRole="button" style={styles.icon} disabled={busy} onPress={() => remove(id,true)}><Ionicons name="remove" color={C.navy} size={19} /></Pressable>
              <Text style={S.label}>{qty}</Text>
              <Pressable accessibilityLabel="Tăng số lượng" accessibilityRole="button" style={styles.icon} disabled={busy || qty>=99} onPress={() => add([id])}><Ionicons name="add" color={C.navy} size={19} /></Pressable>
              <Button title="Bỏ" secondary disabled={busy} onPress={() => remove(id,false)} />
            </View>
          </View>)}
        </> : <View style={S.card}>
          {booking && <Text style={S.label}>Mua kèm lịch BK-{booking.id.slice(0,8).toUpperCase()}</Text>}
          <View style={styles.wrap}>{[{id:'',name:'Tất cả'},...data.catalog.categories].map(c =>
            <Option key={c.id} title={c.name} selected={category===c.id} disabled={busy} onPress={() => setCategory(c.id)} />)}</View>
          <Field label="Tìm sản phẩm" value={search} onChangeText={setSearch} placeholder="Nhập tên sản phẩm" />
          {!visible.length && <Text style={S.body}>Không tìm thấy sản phẩm phù hợp.</Text>}
          {visible.map(p => <Product key={p.id} product={p} add={add} disabled={busy}
            code={data.catalog.categories.find(c => c.id===p.categoryId)?.code}
            variants={[...variants.values()].filter(v => v.productId === p.id)} />)}
        </View>}
      </>}
    </>}
  </Page>;
}
