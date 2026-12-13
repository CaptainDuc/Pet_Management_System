import React, { useEffect, useState } from 'react';
import { ShoppingBag, Shirt, Sparkles, Utensils, Minus, Plus } from 'lucide-react';
import { clinicApi } from '../../api/clinic';
import { formatMoney } from '../BookingWizard';
import VietQrPaymentModal from '../VietQrPaymentModal';
import { addToCart, canAddProducts, orderLines, readCart, saveCart, shopVariants, variantLabel as size } from '../../utils/shop';
import { appointmentTimeRange } from '../../utils/appointmentLifecycle';
import CatalogEditor from './CatalogEditor';
import PickupOrders from './PickupOrders';
import './shop.css';

const species = { DOG: 'Chó', CAT: 'Mèo', BOTH: 'Chó và mèo' };
const bookingCode = id => 'BK-' + id.slice(0,8).toUpperCase();
const bookingDate = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh',
});
function bookingLabel(booking) {
  const { start } = appointmentTimeRange(booking);
  return bookingCode(booking.id) + (start == null ? '' : ' · ' + bookingDate.format(start));
}

function Product({ product, variants, add, category }) {
  const [choice, setChoice] = useState('');
  const selected = variants.find(v => v.id === choice) || variants[0];
  const food = category === "FOOD";
  const Icon = food ? Utensils : category === "CARE" ? Sparkles : Shirt;
  if (!selected) return null;
  return <article className="shop-row">
    <div className={'shop-image ' + (food ? 'food' : '')}>{product.imageUrl
      ? <img alt="" src={product.imageUrl} loading="lazy" referrerPolicy="no-referrer" /> : <Icon size={27} />}</div>
    <div className="shop-grow"><h3>{product.name}</h3>
      <p>{species[product.species]}{product.description && ' · ' + product.description}</p>
      {product.allergenTags && <small>Thành phần cần lưu ý — {product.allergenTags}</small>}
    </div>
    <label className="pc-field">{formatMoney(selected.price)}
      <select aria-label={'Chọn loại ' + product.name} value={selected.id} onChange={e => setChoice(e.target.value)}>
        {variants.map(v => <option key={v.id} value={v.id}>{size(v)}</option>)}
      </select>
    </label>
    <button className="pc-button pc-button--soft" onClick={() => add(selected.id)}>
      <Plus /> Thêm
    </button>
  </article>;
}

export default function Shop({ token, userId, staff = false, owner = false, bookingFilter, bookings = [], initialBooking, initialCart = false }) {
  const [tab, setTab] = useState(staff && !owner ? 'orders' : !staff && initialCart ? 'cart' : 'catalog');
  const [catalog, setCatalog] = useState(null);
  const [orders, setOrders] = useState([]);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const [reload, setReload] = useState(0);
  const [payment, setPayment] = useState(null);
  const [bookingId, setBooking] = useState(initialBooking?.id || '');
  const [search, setSearch] = useState('');
  const [category, setCategory] = useState('');
  const [cart, setCart] = useState(() => staff ? {} : readCart(userId));
  useEffect(() => { if (!staff) saveCart(userId, cart); }, [cart, userId, staff]);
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
  useEffect(() => { window.scrollTo(0,0); }, [tab]);
  const upcoming = bookings.filter(canAddProducts);
  const linkedBooking = upcoming.find(b => b.id === bookingId);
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
  const index = shopVariants(catalog);
  const name = id => products.find(p => p.id === index.get(id)?.productId)?.name;
  const visible = products.filter(p => p.active && (!category || category === p.categoryId)
    && p.name.toLowerCase().includes(search.trim().toLowerCase()) && variants.some(v => v.active && v.productId === p.id));
  const entries = Object.entries(cart);
  const total = entries.reduce((sum,[id,qty]) => sum + (index.get(id)?.price || 0)*qty,0);
  const invalid = entries.some(([id,qty]) => !index.has(id) || qty > 99);
  const tabs = staff ? [...(owner ? [['catalog','Sản phẩm']] : []),['orders','Nhận hàng tại quầy']]
    : [['catalog','Sản phẩm'],['cart','Giỏ hàng (' + Object.values(cart).reduce((a,b) => a+b,0) + ')'],['orders','Đơn của tôi']];
  function add(id) {
    try {
      setCart(addToCart(cart, [id], index));
      setError(''); setNotice('Đã thêm ' + name(id) + ' vào giỏ.');
    } catch (err) {
      setNotice(''); setError(err.message);
    }
  }
  function checkout() {
    run(async () => {
      if (bookingId && !canAddProducts(linkedBooking)) {
        setBooking('');
        throw new Error('Lịch đã qua hoặc đã đóng. Bạn có thể mua riêng hoặc chọn lịch khác.');
      }
      const items = orderLines(cart,index);
      const order = await clinicApi.createShopOrder({ bookingId: bookingId || null, items },token);
      setCart({}); setBooking('');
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
    {!staff && tab==='catalog' && <section className="pc-panel">
      <div className="shop-actions shop-browse">
        <div className="shop-filters" role="group" aria-label="Danh mục sản phẩm">
          {[{ id:'', name:'Tất cả' }, ...categories].map(c => <button key={c.id} aria-pressed={category===c.id}
            onClick={() => setCategory(c.id)}>{c.name}</button>)}
        </div>
        <label className="pc-field shop-search">Tìm sản phẩm
          <input type="search" placeholder="Nhập tên sản phẩm" value={search} onChange={e => setSearch(e.target.value)} />
        </label>
      </div>
      <h2>{categories.find(c => c.id === category)?.name || 'Tất cả sản phẩm'}</h2>
      {!visible.length && <p>Không tìm thấy sản phẩm phù hợp.</p>}
      {visible.map(p => <Product key={p.id} product={p} add={add}
        variants={variants.filter(v => v.productId === p.id && v.active)} category={categories.find(c => c.id===p.categoryId)?.code} />)}
    </section>}
    {tab==='cart' && <section className="pc-panel"><h2>Giỏ hàng</h2>
      {!entries.length && <p>Giỏ hàng đang trống. <button className="pc-text-button" onClick={() => navigate('catalog')}>Chọn sản phẩm</button></p>}
      {entries.map(([id,qty]) => <article key={id} className="shop-row"><div className="shop-grow">
        <h3>{name(id) || 'Sản phẩm ngừng bán'}</h3>{index.has(id) && <p>{size(index.get(id))} · {formatMoney(index.get(id).price)}</p>}</div>
        <div className="shop-actions"><button aria-label={'Giảm ' + name(id)} className="pc-button pc-button--line" disabled={busy} onClick={() => {
          const next = {...cart}; if (--next[id]===0) delete next[id]; setCart(next);
        }}><Minus /></button>{qty}<button className="pc-button pc-button--line" aria-label={'Tăng ' + name(id)} disabled={busy} onClick={() => add(id)}><Plus /></button>
        <button className="pc-text-button" disabled={busy} onClick={() => { const next={...cart}; delete next[id]; setCart(next); }}>Bỏ</button></div></article>)}
      {invalid && <p role="alert">Vui lòng giảm số lượng hoặc bỏ món không còn bán.</p>}
      {entries.length>0 && <div className="shop-row">
        {upcoming.length>0 && <label className="pc-field">Mua kèm lịch hẹn
          <select disabled={busy} value={linkedBooking?.id || ''} onChange={e => setBooking(e.target.value)}>
            <option value="">Mua riêng</option>
            {upcoming.map(b => <option key={b.id} value={b.id}>{bookingLabel(b)}</option>)}
          </select>
        </label>}
        <div className="shop-grow"><strong>Tổng cộng {formatMoney(total)}</strong>
          <p>Thanh toán VietQR sau khi nhân viên xác nhận đơn.</p>
          {linkedBooking && <p>Phí dịch vụ và tiền sản phẩm được thanh toán riêng.</p>}
        </div>
        <button className="pc-button" disabled={busy || invalid} onClick={checkout}>Đặt hàng tại quầy</button>
      </div>}
    </section>}
    {payment && <VietQrPaymentModal open productOrder={payment} onClose={() => { setPayment(null); refresh(); }}
      onPaid={() => { setPayment(null); refresh(); setNotice('Đã thanh toán. Hãy đưa mã nhận hàng cho nhân viên tại quầy.'); }} />}
  </div>;
}
