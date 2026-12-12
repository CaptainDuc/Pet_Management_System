import React, { useEffect, useState } from 'react';
import { ShoppingBag, RefreshCw, Shirt, Sparkles, Utensils, Minus, Plus } from 'lucide-react';
import { clinicApi } from '../../api/clinic';
import { formatMoney } from '../BookingWizard';
import VietQrPaymentModal from '../VietQrPaymentModal';
import { canAddProducts, clothingNotice, orderLines, sizeWarning, variantLabel as size } from '../../utils/shop';
import CatalogEditor from './CatalogEditor';
import PickupOrders from './PickupOrders';
import './shop.css';

const species = { DOG: 'Chó', CAT: 'Mèo', BOTH: 'Chó và mèo' };
const bookingCode = id => 'BK-' + id.slice(0,8).toUpperCase();
function FitWarning({ variant, pet }) {
  const note = sizeWarning(variant, pet);
  return note ? <p className="shop-warning" role="status">{note}</p> : null;
}

function Product({ product, variants, add, category, pet }) {
  const [choice, setChoice] = useState('');
  const selected = variants.find(v => v.id === choice) || variants.find(v => v.available) || variants[0];
  const food = category === "FOOD";
  const Icon = food ? Utensils : category === "CARE" ? Sparkles : Shirt;
  if (!selected) return null;
  return <article className="shop-row">
    <div className={'shop-image ' + (food ? 'food' : '')}>{product.imageUrl
      ? <img alt="" src={product.imageUrl} loading="lazy" referrerPolicy="no-referrer" /> : <Icon size={27} />}</div>
    <div className="shop-grow"><h3>{product.name}</h3>
      <p>{species[product.species]}{product.description && ' · ' + product.description}</p>
      {product.allergenTags && <small>Thành phần cần lưu ý — {product.allergenTags}</small>}
      <FitWarning variant={selected} pet={pet} />
    </div>
    <label className="pc-field">{formatMoney(selected.price)}
      <select aria-label={'Chọn loại ' + product.name} value={selected.id} onChange={e => setChoice(e.target.value)}>
        {variants.map(v => <option key={v.id} value={v.id} disabled={!v.available}>{size(v)}{!v.available ? ' · Hết hàng' : ''}</option>)}
      </select>
    </label>
    <button className="pc-button pc-button--soft" disabled={!selected.available} onClick={() => add([selected.id])}>
      {selected.available ? <><Plus /> Thêm</> : 'Hết hàng'}
    </button>
  </article>;
}

export default function Shop({ token, userId, staff = false, owner = false, bookingFilter, pets = [], bookings = [], initialBooking, onPets }) {
  const [tab, setTab] = useState(staff && !owner ? 'orders' : 'catalog');
  const [catalog, setCatalog] = useState(null);
  const [orders, setOrders] = useState([]);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);
  const [payment, setPayment] = useState(null);
  const [petId, setPet] = useState(initialBooking?.petId || '');
  const [bookingId, setBooking] = useState(initialBooking?.id || '');
  const [search, setSearch] = useState('');
  const [category, setCategory] = useState('');
  const [budget, setBudget] = useState(initialBooking?.remaining ?? 200000);
  const [result, setResult] = useState(null);
  const key = 'shop.cart.' + userId;
  const [cart, setCart] = useState(() => {
    try { return staff ? {} : JSON.parse(sessionStorage.getItem(key) || '{}'); } catch { return {}; }
  });
  useEffect(() => { if (!staff) sessionStorage.setItem(key,JSON.stringify(cart)); }, [cart, key, staff]);
  useEffect(() => {
    let live = true;
    Promise.all([clinicApi.shopCatalog(token), clinicApi.shopOrders(token,!staff)]).then(([data,list]) => {
      if (live) { setCatalog(data); setOrders(list); }
    }).catch(err => { if (live) setError(err.message); });
    return () => { live = false; };
  }, [token, reload, staff]);
  useEffect(() => {
    if (tab !== 'orders' || payment) return;
    const timer = setInterval(() => setReload(n => n+1),15000);
    return () => clearInterval(timer);
  }, [tab,payment]);
  useEffect(() => { setResult(null); }, [budget, petId, bookingId, category, catalog]);
  useEffect(() => { window.scrollTo(0,0); }, [tab]);
  const pet = pets.find(p => p.id === petId);
  const upcoming = bookings.filter(canAddProducts);
  const refresh = () => { setError(''); setReload(n => n+1); };
  function navigate(next) { setTab(next); setNotice(''); setError(''); if (next === 'orders') refresh(); }
  async function run(action) {
    if (busy) return;
    setBusy(true); setError(''); setNotice('');
    try { await action(); } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  }
  if (!catalog) return error ? <div role="alert">{error} <button className="pc-button" onClick={refresh}>Thử lại</button></div>
    : <p role="status">Đang tải cửa hàng…</p>;
  const { products, categories, variants } = catalog;
  const index = new Map(variants.map(v => [v.id, v]));
  const name = id => products.find(p => p.id === index.get(id)?.productId)?.name;
  const visible = products.filter(p => p.active && (!category || category === p.categoryId)
    && p.name.toLowerCase().includes(search.trim().toLowerCase()) && variants.some(v => v.active && v.productId === p.id));
  const entries = Object.entries(cart);
  const total = entries.reduce((sum,[id,qty]) => sum + (index.get(id)?.price || 0)*qty,0);
  const invalid = entries.some(([id,qty]) => !index.get(id)?.available || qty > 99);
  const tabs = staff ? [...(owner ? [['catalog','Sản phẩm']] : []),['orders','Nhận hàng tại quầy']]
    : [['catalog','Sản phẩm'],['cart','Giỏ hàng (' + Object.values(cart).reduce((a,b) => a+b,0) + ')'],['orders','Đơn của tôi']];
  function add(ids) {
    const next = { ...cart };
    for (const id of ids) {
      next[id] = (next[id] || 0) + 1;
      if (next[id] > 99 || !index.get(id)?.available) {
        setNotice(''); setError('Mỗi loại đặt tối đa 99 món. Hãy kiểm tra lại giỏ hàng.'); return;
      }
    }
    if (Object.keys(next).length > 30) {
      setError('Mỗi đơn tối đa 30 loại sản phẩm.'); setNotice(''); return;
    }
    setCart(next); setError(''); setNotice('Đã thêm ' + ids.map(name).join(' và ') + ' vào giỏ.');
  }
  function checkout(selection, clear) {
    run(async () => {
      const items = orderLines(selection,index);
      const order = await clinicApi.createShopOrder({ petId: petId || null, bookingId: bookingId || null, items },token);
      if (clear) setCart({});
      navigate('orders'); setNotice('Đã đặt đơn ' + order.pickupCode + '.');
    });
  }
  return <div className="pet-shop">
    {!staff && <div className="pc-heading"><div><h1>Cửa hàng</h1>
      <p>Mua riêng hoặc mua kèm lịch hẹn. Nhận sản phẩm tại quầy phòng khám.</p></div></div>}
    {tabs.length > 1 && <nav className="shop-tabs" aria-label="Cửa hàng">{tabs.map(([id,label]) => <button key={id} disabled={busy}
      aria-current={tab === id ? 'page' : undefined} onClick={() => navigate(id)}>{id==='cart' && <ShoppingBag size={17} />}{label}</button>)}</nav>}
    {error && <div role="alert" className="pc-notice">{error}<button className="pc-text-button" onClick={refresh}>Tải lại</button></div>}
    {notice && <div role="status" className={'pc-notice pc-notice--success' + (tab==='catalog' && !staff ? ' shop-toast' : '')}>{notice}
      {tab==='catalog' && !staff && <button className="pc-text-button" onClick={() => navigate('cart')}>Xem giỏ</button>}</div>}
    {owner && tab==='catalog' && <CatalogEditor error={error} catalog={catalog} busy={busy} save={(type,body,done) => run(async () => {
      await clinicApi.saveShopItem(type,body,token); done(); refresh(); setNotice('Đã lưu thay đổi.');
    })} />}
    {tab==='orders' && <PickupOrders bookingFilter={bookingFilter} orders={orders} staff={staff} busy={busy} refresh={refresh} pay={setPayment}
      update={(id,action) => run(async () => { await clinicApi.changeShopOrder(id,action,token); refresh(); })} />}
    {!staff && tab!=='orders' && <section className="pc-panel shop-reco">
      <h2>{tab==='catalog' ? 'Gợi ý theo túi tiền & hồ sơ bé' : 'Thông tin nhận hàng'}</h2>
      <form onSubmit={e => { e.preventDefault(); if (tab==='catalog' && pet) run(async () => {
        const plans = await clinicApi.recommendProducts({ petId, budget: Number(budget), bookingId: bookingId || null,
          categoryIds: category ? [category] : [] },token);
        if (plans.recommendations.some(plan => plan.variantIds.some(id => !index.get(id)?.available)
          || plan.variantIds.reduce((sum,id) => sum + index.get(id).price,0) !== plan.totalPrice)) {
          throw new Error('Danh mục vừa thay đổi. Hãy tải lại để xem giá mới.');
        }
        setResult(plans);
      }); }}>
        <fieldset disabled={busy} className="shop-actions">
          <label className="pc-field shop-grow">Thú cưng<select value={petId} onChange={e => { setPet(e.target.value); setBooking(''); }}>
            <option value="">Chưa chọn bé</option>{pets.map(p => <option key={p.id} value={p.id}>{p.name} · {species[p.species]}{p.weight ? ' · ' + p.weight + ' kg' : ''}</option>)}
          </select></label>
          <label className="pc-field shop-grow">Nhận tại quầy<select value={bookingId} onChange={e => {
            setBooking(e.target.value); const b = upcoming.find(x => x.id === e.target.value); if (b) setPet(b.petId);
          }}><option value="">Mua riêng</option>{upcoming.map(b => <option key={b.id} value={b.id}>{bookingCode(b.id)} · {pets.find(p => p.id===b.petId)?.name}</option>)}</select></label>
          {tab === 'catalog' && <>
            <label className="pc-field shop-grow">Ngân sách sản phẩm (đ)<input type="number" min="1" max="1000000000" required value={budget} onChange={e => setBudget(e.target.value)} /></label>
            <button type="submit" className="pc-button" disabled={!pet}>{busy ? 'Đang xử lý…' : 'Xem gợi ý'}</button>
          </>}
        </fieldset>
      </form>
      {bookingId && <p>Tiền sản phẩm được thanh toán riêng.{initialBooking?.id===bookingId && initialBooking.remaining!=null && ' Ngân sách còn lại sau đặt lịch là ' + formatMoney(initialBooking.remaining) + '.'}</p>}
      {tab==='catalog' && <>
        <p>{pet ? 'Dị ứng đã khai báo — ' + (pet.allergies || 'Chưa có thông tin') : 'Chọn bé để xem gợi ý. Bạn vẫn có thể mua riêng khi chưa có hồ sơ.'} <button className="pc-text-button" onClick={onPets}>{pets.length ? 'Quản lý hồ sơ' : 'Thêm bé'}</button></p>
        <div className="shop-filters">{[{ id:'', name:'Tất cả' },...categories].map(c => <button key={c.id} aria-pressed={category===c.id}
          disabled={busy} onClick={() => setCategory(c.id)}>{c.name}</button>)}</div>
        {result && <div aria-live="polite"><p>{result.message}</p>
          {clothingNotice(catalog,pet,category) && <p className="shop-warning">{clothingNotice(catalog,pet,category)}</p>}
          {result.recommendations.map(plan => <article key={plan.variantIds.join()} className="shop-row">
            <div className="shop-grow"><h3>{plan.variantIds.map(id => name(id) + ' · ' + index.get(id)?.label).join(' + ')}</h3>
              {plan.reasons.map(reason => <p key={reason}>{reason}</p>)}</div>
            <div><strong>{formatMoney(plan.totalPrice)}</strong><div className="shop-actions">
              <button className="pc-text-button" disabled={busy} onClick={() => add(plan.variantIds)}>Thêm vào giỏ</button>
              <button className="pc-button" disabled={busy} onClick={() => checkout(Object.fromEntries(plan.variantIds.map(id => [id,1])),false)}>Đặt ngay</button>
            </div></div>
          </article>)}
        </div>}
      </>}
    </section>}
    {!staff && tab==='catalog' && <section className="pc-panel"><label className="pc-field shop-search">Tìm sản phẩm<input type="search" placeholder="Nhập tên sản phẩm" value={search} onChange={e => setSearch(e.target.value)} /></label><h2>{categories.find(c => c.id === category)?.name || 'Tất cả sản phẩm'}</h2>
      {!visible.length && <p>Không tìm thấy sản phẩm phù hợp.</p>}
      {visible.map(p => <Product key={p.id} product={p} add={add} pet={pet}
        variants={variants.filter(v => v.productId === p.id && v.active)} category={categories.find(c => c.id===p.categoryId)?.code} />)}
    </section>}
    {tab==='cart' && <section className="pc-panel"><h2>Giỏ hàng</h2>
      {!entries.length && <p>Giỏ hàng đang trống. <button className="pc-text-button" onClick={() => navigate('catalog')}>Chọn sản phẩm</button></p>}
      {entries.map(([id,qty]) => <article key={id} className="shop-row"><div className="shop-grow">
        <h3>{name(id) || 'Sản phẩm ngừng bán'}</h3>{index.has(id) && <p>{size(index.get(id))} · {formatMoney(index.get(id).price)}</p>}<FitWarning variant={index.get(id)} pet={pet} /></div>
        <div className="shop-actions"><button aria-label={'Giảm ' + name(id)} className="pc-button pc-button--line" disabled={busy} onClick={() => {
          const next = {...cart}; if (--next[id]===0) delete next[id]; setCart(next);
        }}><Minus /></button>{qty}<button className="pc-button pc-button--line" aria-label={'Tăng ' + name(id)} disabled={busy} onClick={() => add([id])}><Plus /></button>
        <button className="pc-text-button" disabled={busy} onClick={() => { const next={...cart}; delete next[id]; setCart(next); }}>Bỏ</button></div></article>)}
      {invalid && <p role="alert">Vui lòng giảm số lượng hoặc bỏ món không còn bán.</p>}
      {entries.length>0 && <div className="shop-row"><div className="shop-grow"><strong>Tổng cộng {formatMoney(total)}</strong><p>Thanh toán VietQR sau khi nhân viên xác nhận đủ hàng.</p></div>
        <button className="pc-button" disabled={busy || invalid} onClick={() => checkout(cart,true)}>Đặt hàng tại quầy</button></div>}
    </section>}
    {payment && <VietQrPaymentModal open productOrder={payment} onClose={() => { setPayment(null); refresh(); }}
      onPaid={() => { setPayment(null); refresh(); setNotice('Đã thanh toán. Hãy đưa mã nhận hàng cho nhân viên tại quầy.'); }} />}
  </div>;
}
