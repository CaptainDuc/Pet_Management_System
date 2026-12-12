import React, { useState } from 'react';
import { Plus } from 'lucide-react';
import { Modal } from '../../design-system/components';
import { formatMoney } from '../BookingWizard';

const species = { BOTH: 'Chó và mèo', DOG: 'Chó', CAT: 'Mèo' };

export default function CatalogEditor({ catalog, busy, save, error }) {
  const { categories, products, variants } = catalog;
  const [draft, setDraft] = useState(null);
  const [query, setQuery] = useState('');
  const [category, setCategory] = useState('');
  const parent = products.find(p => p.id === draft?.productId);
  const clothing = categories.find(c => c.id === parent?.categoryId)?.code === 'CLOTHING';
  const filtered = products.filter(p => (!category || p.categoryId === category)
    && [p.name, ...variants.filter(v => v.productId===p.id).map(v => v.sku)]
      .some(s => s.toLowerCase().includes(query.trim().toLowerCase())));

  function field(name) {
    return { value: draft[name] ?? '', onChange: e => setDraft({ ...draft, [name]: e.target.value }) };
  }
  function submit(e) {
    e.preventDefault();
    const body = parent ? { ...draft, price: Number(draft.price),
      minWeightKg: clothing ? Number(draft.minWeightKg) : null,
      maxWeightKg: clothing ? Number(draft.maxWeightKg) : null } : draft;
    save(parent ? 'variants' : 'products', body, () => {
      setDraft(null);
      if (!parent && !body.id) { setCategory(''); setQuery(body.name.trim()); }
    });
  }

  return <section className="pc-panel">
    <div className="shop-actions">
      <label className="pc-field shop-grow">Tìm sản phẩm<input type="search" value={query} onChange={e => setQuery(e.target.value)} placeholder="Tên hoặc mã SKU" /></label>
      <label className="pc-field">Danh mục<select value={category} onChange={e => setCategory(e.target.value)}>
        <option value="">Tất cả</option>{categories.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
      </select></label>
      <button className="pc-button" onClick={() => setDraft({ categoryId: category || categories[0].id, species:'BOTH', active:true })}><Plus />Thêm sản phẩm</button>
    </div>
    {!filtered.length && <p className="shop-empty">Chưa có sản phẩm phù hợp.</p>}
    {filtered.map(p => {
      const children = variants.filter(v => v.productId === p.id);
      return <article key={p.id} className="shop-owner">
        <div className="shop-row">
          <div className="shop-grow"><h3>{p.name}{!p.active && ' · Ngừng bán'}</h3>
            <p>{categories.find(c => c.id===p.categoryId)?.name} · {species[p.species]}</p></div>
          <button className="pc-text-button" onClick={() => setDraft(p)}>Sửa sản phẩm</button>
          <button className="pc-button pc-button--soft" onClick={() => setDraft({ productId:p.id, active:true, available:true })}><Plus />Thêm biến thể</button>
        </div>
        {!children.length && <p>Thêm ít nhất một biến thể để mở bán.</p>}
        {children.map(v => <div className="shop-row shop-variant" key={v.id}>
          <div className="shop-grow"><b>{v.label}</b> · {v.sku}{v.minWeightKg != null && ' · ' + v.minWeightKg + '–' + v.maxWeightKg + ' kg'}</div>
          <strong>{formatMoney(v.price)}</strong>
          <span>{!v.active || !p.active ? 'Ngừng bán' : v.available ? 'Còn hàng' : 'Hết hàng'}</span>
          <button className="pc-text-button" onClick={() => setDraft(v)}>Sửa biến thể</button>
        </div>)}
      </article>;
    })}
    {draft && <Modal open className="pc-light pc-workspace-dialog" onClose={() => !busy && setDraft(null)}
      title={(draft.id ? 'Sửa ' : 'Thêm ') + (parent ? 'biến thể · ' + parent.name : 'sản phẩm')}>
      <form onSubmit={submit} className="shop-editor">
        {parent ? <>
          <label className="pc-field">Mã SKU<input {...field('sku')} maxLength={60} required /></label>
          <label className="pc-field">Tên biến thể<input {...field('label')} maxLength={100} placeholder={clothing ? 'Size M' : '500 g'} required /></label>
          <label className="pc-field">Giá bán (đ)<input {...field('price')} type="number" min="1" max="1000000000" required /></label>
          {clothing && <div className="pc-form-grid">
            <label className="pc-field">Từ (kg)<input {...field('minWeightKg')} type="number" min="0" max="9999.99" step=".01" required /></label>
            <label className="pc-field">Đến (kg)<input {...field('maxWeightKg')} type="number" min={draft.minWeightKg || '0.01'} max="9999.99" step=".01" required /></label>
          </div>}
          <label><input type="checkbox" checked={draft.available} onChange={e => setDraft({...draft,available:e.target.checked})} /> Còn hàng</label>
        </> : <>
          <label className="pc-field">Tên sản phẩm<input {...field('name')} maxLength={150} required /></label>
          <label className="pc-field">Danh mục<select {...field('categoryId')}>{categories.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}</select></label>
          <label className="pc-field">Dành cho<select {...field('species')}>{Object.entries(species).map(([id,name]) => <option key={id} value={id}>{name}</option>)}</select></label>
          <label className="pc-field">Mô tả<textarea {...field('description')} maxLength={2000} /></label>
          <label className="pc-field">Thành phần dễ gây dị ứng<input {...field('allergenTags')} maxLength={500} placeholder="Ví dụ gà, sữa" /></label>
          <label className="pc-field">Đường dẫn ảnh<input {...field('imageUrl')} type="url" pattern="https?://.+" maxLength={1000} /></label>
        </>}
        <label><input type="checkbox" checked={draft.active} onChange={e => setDraft({...draft,active:e.target.checked})} /> Đang kinh doanh</label>
        {error && <p role="alert" className="pc-notice">{error}</p>}
        <div className="shop-actions"><button disabled={busy} className="pc-button">Lưu thay đổi</button>
          <button type="button" className="pc-text-button" disabled={busy} onClick={() => setDraft(null)}>Hủy</button></div>
      </form>
    </Modal>}
  </section>;
}
