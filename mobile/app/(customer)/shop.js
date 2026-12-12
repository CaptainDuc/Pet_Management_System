import { useCallback, useEffect, useRef, useState } from 'react';
import { Image, Pressable, RefreshControl, StyleSheet, Text, View } from 'react-native';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { Ionicons } from '@expo/vector-icons';
import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useAuthStore } from '../../src/store/authStore';
import api, { rows } from '../../src/api/client';
import { C, S, money } from '../../src/theme';
import { Button, Field, Message, Page } from '../../src/ui';
import ShopOrders from '../../src/ShopOrders';
import { canAddProducts, clothingNotice, orderLines, productBudget, sizeWarning, variantLabel } from '../../../web/src/utils/shop';

const species = { BOTH: 'Chó và mèo', DOG: 'Chó', CAT: 'Mèo' };
const styles = StyleSheet.create({
  wrap: { flexDirection:'row', flexWrap:'wrap', gap:8 },
  divider: { borderTopWidth:1, borderColor:C.border, paddingTop:15, gap:10 },
  note: { ...S.body, backgroundColor:C.peachLight, color:'#784214', padding:12, borderRadius:12 },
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

function Fit({ variant, pet }) {
  const warning = sizeWarning(variant,pet);
  return warning ? <Text accessibilityLiveRegion="polite" style={styles.note}>{warning}</Text> : null;
}

function Product({ product, variants, code, pet, add, disabled }) {
  const [choice, choose] = useState(null);
  const [expanded, expand] = useState(false);
  const selected = variants.find(v => v.id === choice) || variants.find(v => v.available) || variants[0];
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
        title={variantLabel(v) + (v.available ? '' : ' · Hết hàng')} selected={selected.id === v.id}
        disabled={!v.available} onPress={() => choose(v.id)} />)}</View>
      <Fit variant={selected} pet={pet} />
      <Button title={selected.available ? 'Thêm vào giỏ · ' + money(selected.price) : 'Hết hàng'} secondary icon="bag-add-outline"
        disabled={disabled || !selected.available} onPress={() => add([selected.id])} />
    </>}
  </View>;
}

export default function Shop() {
  const userId = useAuthStore(state => state.user?.id);
  return <CustomerShop key={userId} storageKey={'petcare.shop.cart.' + userId} />;
}

function CustomerShop({ storageKey }) {
  const { addon } = useLocalSearchParams();
  const [tab, setTab] = useState('catalog');
  const [data, setData] = useState(null);
  const [cart, setCart] = useState(null);
  const [petId, setPet] = useState('');
  const [bookingId, setBooking] = useState('');
  const [budget, setBudget] = useState('200000');
  const [category, setCategory] = useState('');
  const [search, setSearch] = useState('');
  const [result, setResult] = useState(null);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);
  const [refreshing, setRefreshing] = useState(false);
  const submitting = useRef(false);

  useEffect(() => {
    let active = true;
    AsyncStorage.getItem(storageKey).then(raw => {
      if (active) setCart(JSON.parse(raw || '{}') || {});
    }).catch(() => { if (active) setCart({}); });
    return () => { active = false; };
  }, [storageKey]);
  useEffect(() => {
    if (cart) AsyncStorage.setItem(storageKey, JSON.stringify(cart)).catch(() => setError('Không lưu được giỏ hàng trên thiết bị.'));
  }, [storageKey,cart]);

  useEffect(() => {
    if (!addon) return;
    setBooking(addon); setPet(''); setBudget(''); setTab('catalog'); setCategory(''); setSearch(''); setMessage('');
    router.setParams({ addon:'' });
  }, [addon]);

  useFocusEffect(useCallback(() => {
    if (tab === 'orders') return;
    let active = true;
    setError(''); setRefreshing(true); setResult(null);
    Promise.all([api.get('/shop/catalog'),all('/pets'),all('/bookings')]).then(([catalog,pets,bookings]) => {
      if (active) setData({ catalog, pets, bookings:bookings.filter(canAddProducts) });
    }).catch(err => { if (active) setError(err.message); })
      .finally(() => { if (active) setRefreshing(false); });
    return () => { active = false; };
  }, [tab,reload]));

  const booking = data?.bookings.find(b => b.id === bookingId);
  const pet = data?.pets.find(p => p.id === (booking?.petId || petId));
  const remaining = productBudget(budget,booking);
  const invalidBooking = !!bookingId && !booking;
  const entries = Object.entries(cart || {});
  const count = entries.reduce((n,[,qty]) => n + qty,0);
  const variants = new Map((data?.catalog.variants || []).filter(v => v.active).map(v => [v.id,v]));
  const products = (data?.catalog.products || []).filter(p => p.active);
  const productName = id => products.find(p => p.id === variants.get(id)?.productId)?.name;
  const total = entries.reduce((sum,[id,qty]) => sum + (variants.get(id)?.price || 0)*qty,0);
  const visible = products.filter(p => (!category || category===p.categoryId) && p.name.toLowerCase().includes(search.trim().toLowerCase())
    && [...variants.values()].some(v => v.productId === p.id));

  useEffect(() => { setResult(null); }, [petId,bookingId,budget,category,data]);

  function navigate(next) {
    setMessage(''); setError(''); setTab(next);
  }
  function add(ids) {
    const next = { ...cart };
    for (const id of ids) next[id] = (next[id] || 0) + 1;
    try { orderLines(next,variants); }
    catch (err) { setError(err.message); return; }
    setError(''); setCart(next);
  }
  function remove(id, one) {
    const next = { ...cart };
    if (one && next[id] > 1) next[id]--;
    else delete next[id];
    setCart(next); setError('');
  }
  async function request(action) {
    if (submitting.current) return;
    submitting.current = true; setBusy(true); setError('');
    try { await action(); }
    catch (err) { setError(err.message); }
    finally { submitting.current = false; setBusy(false); }
  }
  function recommend() {
    request(async () => {
      setResult(null);
      const plans = await api.post('/ai/recommendations/products', {
        petId:pet.id, budget:remaining, categoryIds:category ? [category] : [], bookingId:bookingId || null,
      });
      if (plans.recommendations.some(plan => plan.variantIds.some(id => !variants.get(id)?.available)
        || plan.variantIds.reduce((sum,id) => sum + variants.get(id).price,0) !== plan.totalPrice))
        throw new Error('Danh mục vừa thay đổi. Hãy tải lại trước khi chọn món.');
      setResult(plans);
    });
  }
  function checkout(selection, clear) {
    request(async () => {
      const order = await api.post('/shop/orders', {
        petId:pet?.id || null, bookingId:bookingId || null, items:orderLines(selection,variants),
      });
      if (clear) setCart({});
      navigate('orders'); setMessage('Đã đặt đơn ' + order.pickupCode + '.');
    });
  }
  const notice = result && clothingNotice(data.catalog,pet,category);
  const footer = tab === 'catalog' && count > 0
    ? <Button title={'Giỏ hàng (' + count + ') · ' + money(total)} icon="bag-handle-outline" disabled={busy} onPress={() => navigate('cart')} />
    : tab === 'cart' && count > 0 ? <Button title={busy ? 'Đang đặt…' : 'Đặt hàng · ' + money(total)}
      disabled={busy || refreshing || !data || invalidBooking || entries.some(([id]) => !variants.get(id)?.available)} onPress={() => checkout(cart,true)} /> : null;

  return <Page title="Cửa hàng" scrollKey={tab + bookingId} footer={footer}
    refreshControl={tab !== 'orders' && data ? <RefreshControl refreshing={refreshing} onRefresh={() => !busy && setReload(n=>n+1)} tintColor={C.navy} /> : undefined}
    subtitle="Nhận tại quầy phòng khám. Thanh toán VietQR sau khi nhân viên xác nhận đủ hàng.">
    <View style={styles.wrap}>
      {[['catalog','Sản phẩm'],['cart','Giỏ (' + count + ')'],['orders','Đơn của tôi']].map(([id,label]) =>
        <Option key={id} title={label} selected={tab===id} disabled={busy} onPress={() => navigate(id)} />)}
    </View>
    {!!message && <Text accessibilityLiveRegion="polite" style={S.label}>{message}</Text>}
    {tab === 'orders' ? <ShopOrders onBrowse={() => navigate('catalog')} /> : <>
      <Message loading={!error && (!data || !cart)} error={error} retry={() => setReload(n => n+1)} />
      {data && cart && <>
        <View style={S.card}>
          <Text style={S.heading}>{tab === 'catalog' ? 'Gợi ý theo túi tiền & hồ sơ bé' : 'Nhận hàng tại quầy'}</Text>
          <View style={styles.wrap}>
            <Option title="Mua riêng" selected={!bookingId} disabled={busy} onPress={() => { setBooking(''); setPet(pet?.id || ''); }} />
            {data.bookings.map(b => <Option key={b.id} title={'BK-' + b.id.slice(0,8).toUpperCase() + ' · ' + b.petName} selected={bookingId===b.id}
              disabled={busy} onPress={() => { setBooking(b.id); setBudget(''); }} />)}
          </View>
          {invalidBooking && <Text style={S.error}>Lịch này không còn nhận mua kèm. Hãy chọn mua riêng hoặc lịch khác.</Text>}
          {booking && <Text style={S.body}>Mua kèm lịch {booking.petName} · Tiền dịch vụ {money(booking.totalAmount)} thanh toán riêng.</Text>}
          {!bookingId && <View style={styles.wrap}>
            <Option title="Không chọn bé" selected={!pet} disabled={busy} onPress={() => setPet('')} />
            {data.pets.map(p => <Option title={p.name} key={p.id} selected={pet?.id===p.id} onPress={() => setPet(p.id)} disabled={busy} />)}
          </View>}
          {pet && <Text style={S.body}>{pet.name} · {species[pet.species]} · {pet.weight ? pet.weight + ' kg' : 'Chưa có cân nặng'}{'\n'}Dị ứng · {pet.allergies || 'Chưa khai báo'}</Text>}
          {tab === 'catalog' && <>
            {!pet && <Text style={S.body}>Chọn bé để nhận gợi ý. Bạn vẫn có thể mua mà không chọn bé.</Text>}
            <Pressable accessibilityRole="button" onPress={() => router.navigate({pathname:'/(customer)/pets',params:{petId:pet?.id || ''}})}
              style={{ minHeight:44, justifyContent:'center' }}><View style={[styles.wrap,{alignItems:'center'}]}><Text style={S.label}>Quản lý hồ sơ bé</Text><Ionicons name="arrow-forward" size={15} color={C.navy} /></View></Pressable>
            <Field label={booking ? 'Tổng ngân sách gồm dịch vụ (đ)' : 'Ngân sách sản phẩm (đ)'} keyboardType="number-pad"
              placeholder="Ví dụ 300000" value={budget} editable={!busy} onChangeText={s => setBudget(s.replace(/[^0-9]/g,''))} />
            {booking && !!budget && <Text style={S.label}>Còn lại để mua sản phẩm · {money(remaining)}</Text>}
            {!!budget && (!remaining || remaining>1e9) && <Text style={S.error}>Ngân sách sản phẩm cần từ 1 đến 1 tỷ đồng.</Text>}
            <View style={styles.wrap}>{[{id:'',name:'Tất cả'},...data.catalog.categories].map(c =>
              <Option key={c.id} title={c.name} selected={category===c.id} disabled={busy} onPress={() => setCategory(c.id)} />)}</View>
            <Button title={busy ? 'Đang xử lý…' : 'Xem gợi ý'} icon="sparkles-outline" disabled={busy || refreshing || !pet || !remaining || remaining>1e9} onPress={recommend} />
            {!!notice && <Text style={styles.note}>{notice}</Text>}
            {result && <Text style={S.body}>{result.message}</Text>}
            {result?.recommendations.map(plan => <View style={styles.divider} key={plan.variantIds.join()}>
              <Text style={S.heading}>{money(plan.totalPrice)}</Text>
              {plan.variantIds.map(id => <Text key={id} style={S.label}>{productName(id)} · {variants.get(id)?.label}</Text>)}
              {plan.reasons.map(reason => <Text key={reason} style={S.body}>{reason}</Text>)}
              <Button title="Thêm vào giỏ" secondary disabled={busy} onPress={() => add(plan.variantIds)} />
              <Button title="Đặt ngay" disabled={busy} onPress={() => checkout(Object.fromEntries(plan.variantIds.map(id => [id,1])),false)} />
            </View>)}
          </>}
        </View>
        {tab === 'cart' ? <>
          {!count && <Message emptyTitle="Giỏ hàng đang trống" empty="Chọn sản phẩm hoặc thêm một gợi ý cho bé." actionTitle="Chọn sản phẩm" onAction={() => navigate('catalog')} />}
          {entries.map(([id,qty]) => <View key={id} style={S.card}>
            <Text style={S.heading}>{productName(id) || 'Sản phẩm ngừng bán'}</Text>
            {variants.has(id) && <Text style={S.body}>{variantLabel(variants.get(id))} · {money(variants.get(id).price)}</Text>}
            <Fit variant={variants.get(id)} pet={pet} />
            {!variants.get(id)?.available && <Text style={S.error}>Sản phẩm không còn bán. Hãy bỏ món này trước khi đặt.</Text>}
            <View style={S.row}>
              <Pressable accessibilityLabel="Giảm số lượng" accessibilityRole="button" style={styles.icon} disabled={busy} onPress={() => remove(id,true)}><Ionicons name="remove" color={C.navy} size={19} /></Pressable>
              <Text style={S.label}>{qty}</Text>
              <Pressable accessibilityLabel="Tăng số lượng" accessibilityRole="button" style={styles.icon} disabled={busy || qty>=99} onPress={() => add([id])}><Ionicons name="add" color={C.navy} size={19} /></Pressable>
              <Button title="Bỏ" secondary disabled={busy} onPress={() => remove(id,false)} />
            </View>
          </View>)}
        </> : <View style={S.card}>
          <Field label="Tìm sản phẩm" value={search} onChangeText={setSearch} placeholder="Nhập tên sản phẩm" />
          {!visible.length && <Text style={S.body}>Không tìm thấy sản phẩm phù hợp.</Text>}
          {visible.map(p => <Product key={p.id} product={p} pet={pet} add={add} disabled={busy}
            code={data.catalog.categories.find(c => c.id===p.categoryId)?.code}
            variants={[...variants.values()].filter(v => v.productId === p.id)} />)}
        </View>}
      </>}
    </>}
  </Page>;
}
