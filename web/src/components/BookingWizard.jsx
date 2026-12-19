import React, { useEffect, useState } from 'react';
import { ArrowLeft, ArrowRight, Check, CalendarDays, AlertCircle, RefreshCw, UserCheck, X } from 'lucide-react';
import { Modal } from '../design-system/components';
import { clinicApi, promotionApi } from '../api/clinic';
import { componentLabel, coveredServiceIds, groupServices, groupSlotTimes, slotGroupKey, toggleService, workConflict, matchesService } from './bookingSelection';
import { speciesLabel } from '../utils/petSpecies';

export const formatMoney = value => new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' }).format(Number(value || 0));
export const localDate = (date = new Date()) => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Ho_Chi_Minh' }).format(date);
export const formatTime = value => new Date(value).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Ho_Chi_Minh' });

export default function BookingWizard({ pets, services, initialPetId, suggestion, token, onClose, onBooked, walkInCustomerId, visitDate }) {
  const [step, setStep] = useState(0);
  const [petId, setPetId] = useState(initialPetId ?? pets[0]?.id ?? '');
  const [selectedIds, setSelectedIds] = useState(() => suggestion?.serviceIds ??
    (services.some(item => item.id === suggestion?.serviceId) ? [suggestion.serviceId] : []));
  const [search, setSearch] = useState('');
  const [categoryId, setCategoryId] = useState('');
  const [categories, setCategories] = useState([]);
  const [selectionNotice, setSelectionNotice] = useState(suggestion?.notice || '');
  const [date, setDate] = useState(visitDate || (/^\d{4}-\d{2}-\d{2}$/.test(suggestion?.date || '') && suggestion.date >= localDate() ? suggestion.date : localDate()));
  const [slots, setSlots] = useState([]);
  const [preference, setPreference] = useState('');
  const [slot, setSlot] = useState(null);
  const [loading, setLoading] = useState(false);
  const [slotLoadFailed, setSlotLoadFailed] = useState(false);
  const [doctorsLoading, setDoctorsLoading] = useState(false);
  const [doctorsLoadFailed, setDoctorsLoadFailed] = useState(false);
  const [doctorsRetry, setDoctorsRetry] = useState(0);
  const [availableDoctors, setAvailableDoctors] = useState([]);
  const [retry, setRetry] = useState(0);
  const [error, setError] = useState('');
  const [notes, setNotes] = useState(suggestion?.note || '');
  const [code, setCode] = useState(suggestion?.promotionCode || '');
  const [promotion, setPromotion] = useState(null);
  const [checking, setChecking] = useState(false);
  const [giftedPromotions, setGiftedPromotions] = useState([]);
  const [giftedError, setGiftedError] = useState('');
  const [saving, setSaving] = useState(false);
  const [member, setMember] = useState(null);
  const [memberError, setMemberError] = useState('');
  const selectedServices = selectedIds.map(id => services.find(item => item.id === id)).filter(Boolean);
  const serviceId = selectedServices.map(item => item.id).join(',');
  const service = selectedServices.length ? {
    name: selectedServices.map(item => item.name).join(' + '),
    durationMinutes: selectedServices.reduce((sum, item) => sum + item.durationMinutes, 0),
    basePrice: selectedServices.reduce((sum, item) => sum + Number(item.basePrice), 0),
  } : null;
  const includedIds = new Set(selectedServices.flatMap(coveredServiceIds));
  const visibleServices = services.filter(item => (!categoryId || item.categoryId === categoryId)
    && matchesService(item, search));
  function selectService(item) {
    const conflict = workConflict(item, selectedServices);
    if (conflict && !selectedIds.includes(item.id)) {
      setSelectionNotice(`“${item.name}” trùng công việc với “${conflict.name}”. Bỏ lựa chọn cũ nếu bạn muốn đổi dịch vụ.`);
      return;
    }
    const next = toggleService(selectedIds, item, services);
    const removed = selectedServices.filter(selected => selected.id !== item.id && !next.includes(selected.id));
    setSelectionNotice(removed.length ? `Đã bỏ ${removed.map(selected => selected.name).join(', ')} vì đã gồm trong gói vừa chọn.` : '');
    setSelectedIds(next);
    setPromotion(null);
    setSlot(null);
    setPreference('');
  }
  useEffect(() => {
    let alive = true;
    clinicApi.serviceCategories(token).then(rows => { if (alive) setCategories(rows || []); })
      .catch(() => { if (alive) setCategories([]); });
    return () => { alive = false; };
  }, [token]);
  const sameTime = (a, b) => a && b && slotGroupKey(a) === slotGroupKey(b);
  const doctors = slot ? slots.filter(s => sameTime(s, slot)) : [];
  const times = walkInCustomerId ? slots : groupSlotTimes(slots);
  const pet = pets.find(item => item.id === petId);
  const discount = promotion?.checkedCode === code.trim() && promotion.checkedServiceId === serviceId && promotion.valid ? promotion : null;
  const afterVoucher = Number(discount ? discount.finalAmount : service?.basePrice || 0);
  const memberReduction = Math.round(afterVoucher * Number(member?.discountPercent || 0) / 100);
  const estimate = Math.max(0, afterVoucher - memberReduction);

  useEffect(() => {
    let alive = true;
    // The first read can create a loyalty account. Skip a discarded StrictMode mount.
    Promise.resolve().then(() => alive && clinicApi.memberDiscount(token, walkInCustomerId))
      .then(data => { if (alive) { setMember(data); setMemberError(''); } })
      .catch(err => { if (alive) setMemberError(err.message || 'Không tải được ưu đãi thành viên.'); });
    return () => { alive = false; };
  }, [token, walkInCustomerId]);

  useEffect(() => {
    if (walkInCustomerId) return;
    let alive = true;
    promotionApi.mine(token).then(rows => { if (alive) setGiftedPromotions((rows || []).filter(item => item.active && (!item.startDate || item.startDate <= localDate()) && (item.maxUses == null || item.usedCount < item.maxUses))); })
      .catch(err => { if (alive) setGiftedError(err.message || 'Không tải được ưu đãi của bạn.'); });
    return () => { alive = false; };
  }, [token, walkInCustomerId]);

  // Load available time slots when date/service changes
  useEffect(() => {
    setSlot(null);
    setSlots([]);
    setPreference('');
    setAvailableDoctors([]);
    setSlotLoadFailed(false);
    setLoading(Boolean(serviceId && date && petId));
    if (!serviceId || !date || !petId) return;
    let alive = true;
    clinicApi.availableSlots({ date, serviceIds: serviceId, petId }, token).then(data => {
      if (alive) setSlots((data?.staff || []).flatMap(group => (group.slots || [])
        .filter(item => item.available && new Date(item.startTime) > new Date())
        .map(item => ({ ...item, branchId: item.branchId || group.branchId, branchName: item.branchName || group.branchName, staffId: group.staffId, staffName: group.staffName }))));
    }).catch(() => { if (alive) setSlotLoadFailed(true); })
      .finally(() => { if (alive) setLoading(false); });
    return () => { alive = false; };
  }, [date, serviceId, petId, token, retry]);

  // Load available doctors when slot is selected
  useEffect(() => {
    setAvailableDoctors([]);
    setPreference('');
    setDoctorsLoadFailed(false);
    if (!slot || !serviceId) return;
    let alive = true;
    setDoctorsLoading(true);
    const slotStart = new Date(slot.startTime).toISOString();
    const slotEnd = new Date(slot.endTime).toISOString();
    clinicApi.availableDoctors({ date, slotStart, slotEnd, serviceIds: serviceId, petId }, token).then(data => {
      if (alive) setAvailableDoctors(data || []);
    }).catch(() => { if (alive) setDoctorsLoadFailed(true); })
      .finally(() => { if (alive) setDoctorsLoading(false); });
    return () => { alive = false; };
  }, [slot && slotGroupKey(slot), serviceId, petId, date, token, doctorsRetry]);

  async function applyPromotion(selectedCode = code) {
    if (!selectedCode.trim() || checking) return;
    const checkedCode = selectedCode.trim();
    setCode(checkedCode);
    setChecking(true);
    setError('');
    try {
      const result = await clinicApi.validatePromotion(checkedCode, Number(service.basePrice), token, walkInCustomerId);
      setPromotion({ ...result, checkedCode, checkedServiceId: serviceId });
    } catch (err) { setError(err.message); }
    finally { setChecking(false); }
  }

  async function submit(event) {
    event.preventDefault();
    if (saving || checking) return;
    if (step === 0 && (!pet || !service)) { setError('Vui lòng chọn thú cưng và dịch vụ.'); return; }
    if (step === 1 && (!slot || loading)) { setError('Vui lòng chọn một giờ còn trống.'); return; }
    if (step < 2) { setError(''); setStep(step + 1); return; }
    if (!pet || !service || !slot || !member || (code.trim() && !discount)) return;
    setSaving(true);
    setError('');
    try {
      const payload = {
        petId, notes: notes.trim() || null, promotionCode: code.trim() || null,
        schedulingMode: 'SEQUENTIAL',
        items: selectedServices.map(item => ({ serviceId: item.id, timeSlotId: slot.slotId,
          slotStart: slot.startTime, resourceId: slot.resourceId ?? null, ...(walkInCustomerId
          ? { staffId: slot.staffId } : { preferredStaffId: preference || null }) })),
      };
      const booking = walkInCustomerId ? await clinicApi.walkIn(walkInCustomerId, payload, token)
        : await clinicApi.createBooking(payload, token);
      onBooked(booking);
    } catch (err) {
      if (err.status === 409) { setStep(1); setSlot(null); setRetry(n => n + 1); }
      if (err.message === 'PET_ALREADY_BOOKED') setError('Bé đã có lịch hẹn trùng giờ. Vui lòng chọn giờ khác.');
      else if (err.message === 'SLOT_CHANGED') setError('Ca làm việc đã thay đổi. Vui lòng chọn lại từ các giờ còn trống.');
      else setError(err.status === 409 ? 'Khung giờ vừa được đặt. Vui lòng chọn lại người và giờ còn trống.' : err.message || 'Chưa thể đặt lịch. Vui lòng thử lại.');
    }
    finally { setSaving(false); }
  }

  return <Modal isOpen onClose={saving ? undefined : onClose} title={walkInCustomerId ? "Tiếp nhận khách tại quầy" : "Đặt một buổi hẹn cho bé"} size="lg" className={`pc-light pc-dialog ${walkInCustomerId ? '' : 'pc-workspace-dialog'}`}>
    <div className="pc-steps" aria-label={`Bước ${step + 1} trên 3`}>
      {['Bé & dịch vụ', 'Ngày & giờ', 'Xác nhận'].map((label, index) => <div className="pc-step" key={label} aria-current={step === index ? 'step' : undefined}><span>{index < step ? <Check size={14} /> : index + 1}</span>{label}</div>)}
    </div>
    {error && <div className="pc-notice" role="alert"><AlertCircle size={18} />{error}</div>}
    <form onSubmit={submit} className="pc-form">
      {step === 0 && <>
        <label className="pc-field">Bạn muốn đặt lịch cho bé nào?<select name="bookingPet" value={petId} onChange={event => setPetId(event.target.value)} required><option value="">Chọn thú cưng</option>{pets.map(item => <option key={item.id} value={item.id}>{item.name} · {speciesLabel(item.species)}</option>)}</select></label>
        <div className="pc-form-grid">
          <label className="pc-field">Tìm dịch vụ<input type="search" value={search} onChange={event => setSearch(event.target.value)} placeholder="Tên dịch vụ hoặc Combo" /></label>
          <label className="pc-field">Danh mục<select value={categoryId} onChange={event => setCategoryId(event.target.value)}><option value="">Tất cả danh mục</option>{categories.filter(category => services.some(service => service.categoryId === category.id)).map(item => <option key={item.id} value={item.id}>{item.name}</option>)}</select></label>
        </div>
        <div><p className="pc-field mb-3">Chọn một hoặc nhiều dịch vụ</p>
          {selectionNotice && <p className="pc-muted mb-3" role="status">{selectionNotice}</p>}
          {services.length === 0 ? <div className="pc-empty"><CalendarDays /><h3>Chưa có dịch vụ khả dụng</h3><p>Vui lòng thử lại sau hoặc gọi studio để được hỗ trợ.</p></div>
            : !visibleServices.length ? <p className="pc-muted" role="status">Không tìm thấy dịch vụ phù hợp. Bạn thử đổi từ khóa hoặc danh mục nhé.</p>
            : groupServices(visibleServices, categories).filter(group => group.items.length > 0).map(group => <section key={group.id} className="mb-6" aria-label={group.title}>
              <h3 className="mb-3 text-lg font-bold">{group.title}</h3>
              <div className="pc-choice-grid">{group.items.map(item => {
              const selected = selectedIds.includes(item.id);
              const included = includedIds.has(item.id);
              return <button type="button" className="pc-choice pc-service-choice" aria-pressed={selected} disabled={included} key={item.id} onClick={() => selectService(item)}>
                <span className="pc-service-choice-title"><strong>{item.name}</strong>{selected && <Check size={20} aria-hidden="true" />}</span>
                <small>{item.durationMinutes} phút · {formatMoney(item.basePrice)}</small>
                {included && <small>Đã gồm trong Combo</small>}
                {item.description && <small>{item.description}</small>}
                {item.includedServiceIds?.length > 0 && <small>{componentLabel(item, services)}</small>}
              </button>;
              })}</div>
            </section>)}
        </div>
      </>}
      {step === 1 && <>
        <p className="pc-muted">{pet?.name} · {service?.name} · {service?.durationMinutes} phút</p>
        <label className="pc-field">Ngày bạn muốn đến<input type="date" name="bookingDate" disabled={Boolean(walkInCustomerId)} min={localDate()} required value={date} onChange={event => { setError(''); setDate(event.target.value); }} /></label>
        <div>
          <p className="pc-field mb-3">Chọn giờ phù hợp · 08:00–11:30, 13:00–16:30</p>
          {!date ? <p className="pc-muted">Chọn ngày để xem giờ trống.</p>
            : loading ? <p className="pc-muted" role="status">Đang tìm khung giờ trống...</p>
            : !times.length ? <div className={slotLoadFailed ? 'pc-notice' : 'pc-empty'}>
              {slotLoadFailed ? <p role="alert">Chưa tải được khung giờ trống.</p> : <>
                <CalendarDays /><h3>Ngày này chưa có giờ trống</h3><p>Bạn thử chọn ngày khác hoặc liên hệ studio để hỏi giờ chăm sóc.</p>
                {!walkInCustomerId && date === localDate() && <button type="button" className="pc-text-button" onClick={() => { const next = new Date(); next.setDate(next.getDate() + 1); setDate(localDate(next)); }}>Xem giờ sáng mai</button>}
              </>}
              <button type="button" className="pc-text-button" onClick={() => setRetry(value => value + 1)}><RefreshCw size={15} />Tải lại khung giờ</button>
            </div> : <div className="pc-slot-grid">{times.map(item => <button type="button" key={item.slotId} className="pc-choice" aria-pressed={walkInCustomerId ? slot?.slotId === item.slotId : Boolean(sameTime(slot, item))} onClick={() => { setPreference(''); setSlot(item); }}>{formatTime(item.startTime)} – {formatTime(item.endTime)}{item.branchName && <small>{item.branchName}</small>}{walkInCustomerId && item.staffName && <small>{item.staffName}</small>}</button>)}</div>}
        </div>

        {!walkInCustomerId && slot && (
          <div className="mt-4">
            <p className="pc-field mb-3 flex items-center gap-2">
              <UserCheck size={18} className="text-sky-600" />
              <strong>Chọn người phụ trách chăm sóc (tùy chọn)</strong>
            </p>
            {doctorsLoading ? (
              <p className="pc-muted" role="status">Đang tìm người phụ trách khả dụng...</p>
            ) : doctorsLoadFailed ? (
              <div className="pc-notice">
                <p role="alert">Chưa tải được danh sách người phụ trách. Bạn vẫn có thể tiếp tục để studio sắp xếp.</p>
                <button type="button" className="pc-text-button" onClick={() => setDoctorsRetry(value => value + 1)}>Tải lại danh sách</button>
              </div>
            ) : availableDoctors.length === 0 ? (
              <div className="pc-empty pc-empty--small">
                <UserCheck size={24} className="text-slate-300" />
                <h3 className="text-sm">Không có người phụ trách nào trống vào giờ này</h3>
                <p className="text-xs text-slate-500">Vui lòng chọn khung giờ khác hoặc để studio sắp xếp.</p>
              </div>
            ) : (
              <div className="pc-choice-grid">
                <button
                  type="button"
                  className={`pc-choice ${!preference ? 'ring-2 ring-sky-500' : ''}`}
                  aria-pressed={!preference}
                  onClick={() => setPreference('')}
                >
                  <div className="flex items-center gap-2">
                    <span className="w-8 h-8 rounded-full bg-sky-100 text-sky-700 flex items-center justify-center"><UserCheck size={18} aria-hidden="true" /></span>
                    <div>
                      <strong>Để studio sắp xếp</strong>
                      <div className="text-xs text-slate-500">Phân công người phù hợp còn trống</div>
                    </div>
                  </div>
                </button>
                {availableDoctors.filter(doc => doctors.some(item => item.staffId === doc.staffId && item.endTime === slot.endTime)).map(doc => (
                  <button
                    key={doc.staffId}
                    type="button"
                    className={`pc-choice ${preference === doc.staffId ? 'ring-2 ring-sky-500' : ''}`}
                    aria-pressed={preference === doc.staffId}
                    onClick={() => {
                      const doctorSlot = doctors.find(item => item.staffId === doc.staffId && item.endTime === slot.endTime);
                      if (doctorSlot) { setSlot(doctorSlot); setPreference(doc.staffId); }
                    }}
                  >
                    <div className="flex items-center gap-2">
                      <span className="w-8 h-8 rounded-full bg-emerald-100 text-emerald-700 flex items-center justify-center text-sm font-bold">
                        <UserCheck size={14} />
                      </span>
                      <div>
                        <strong>{doc.staffName}</strong>
                        <div className="text-xs text-slate-400">Ca: {doc.shiftStart?.slice(0, 5)} – {doc.shiftEnd?.slice(0, 5)}</div>
                      </div>
                    </div>
                  </button>
                ))}
              </div>
            )}
          </div>
        )}
      </>}
      {step === 2 && <>
        <dl className="pc-summary">
          <div><dt>Thú cưng</dt><dd>{pet?.name}</dd></div><div><dt>Dịch vụ</dt><dd>{service?.name}</dd></div>
          <div><dt>Buổi hẹn</dt><dd>{slot && new Date(slot.startTime).toLocaleDateString('vi-VN')} · {slot && formatTime(slot.startTime)}</dd></div>
          {!walkInCustomerId && <div><dt>Người phụ trách mong muốn</dt><dd>{preference ? slot?.staffName : 'Để studio sắp xếp'}</dd></div>}
          <div><dt>Thời lượng</dt><dd>{service?.durationMinutes} phút</dd></div><div><dt>Giá dịch vụ</dt><dd>{formatMoney(service?.basePrice)}</dd></div>
          {discount && <div><dt>Ưu đãi</dt><dd>−{formatMoney(discount.discountAmount)}</dd></div>}
          {memberReduction > 0 && <div><dt>Ưu đãi thành viên {member.tier} ({member.discountPercent}%)</dt><dd>−{formatMoney(memberReduction)}</dd></div>}
          <div className="pc-summary-total"><dt>Tổng tạm tính</dt><dd>{member ? formatMoney(estimate) : 'Đang tải...'}</dd></div>
        </dl>
        {memberError && <p className="pc-notice" role="alert">{memberError}<button type="button" className="pc-text-button" onClick={() => clinicApi.memberDiscount(token, walkInCustomerId).then(data => { setMember(data); setMemberError(''); }).catch(err => setMemberError(err.message))}>Thử lại</button></p>}
        {!walkInCustomerId && giftedPromotions.length > 0 && <div className="space-y-2"><strong className="text-sm">Ưu đãi của bạn</strong><div className="flex flex-wrap gap-2">{giftedPromotions.map(item => <button key={item.id} type="button" className="pc-button pc-button--soft pc-button--small" disabled={checking} onClick={() => applyPromotion(item.code)}>{item.name} · {item.code}</button>)}</div></div>}
        {giftedError && <p className="pc-notice" role="alert">{giftedError}</p>}
        <div className="pc-promo"><label className="pc-field">Mã ưu đãi (nếu có)<input name="promotionCode" placeholder="Nhập mã của bạn" value={code} onChange={event => { setCode(event.target.value); setPromotion(null); }} /></label><button type="button" className="pc-button pc-button--soft" disabled={checking || !code.trim()} onClick={() => applyPromotion()}>{checking ? 'Đang kiểm tra...' : 'Áp dụng'}</button></div>
        {promotion?.checkedCode === code.trim() && promotion.checkedServiceId === serviceId && <p className="pc-muted" role="status">{promotion.valid ? 'Mã ưu đãi đã được áp dụng.' : promotion.message || promotion.reason || 'Mã ưu đãi không khả dụng.'}</p>}
        {code.trim() && !checking && !discount && <p className="pc-muted">Hãy áp dụng mã ưu đãi trước khi xác nhận, hoặc xóa mã để tiếp tục.</p>}
        <label className="pc-field">Điều gì bạn muốn studio lưu ý?<textarea name="bookingNotes" maxLength={2000} value={notes} onChange={event => setNotes(event.target.value)} placeholder="Thói quen, dị ứng hoặc yêu cầu chăm sóc của bé..." /></label>
        <p className="pc-muted">{walkInCustomerId ? 'Khách sẽ được ghi nhận đã đến và xuất hiện trong lịch của nhân viên phụ trách.' : preference ? 'Studio sẽ ưu tiên người bạn chọn; lễ tân sẽ trao đổi nếu cần thay đổi.' : 'Lễ tân sẽ chọn người phù hợp còn trống và thông báo cho bạn sau khi phân công.'}</p>
      </>}
      <div className="pc-form-actions pc-booking-actions">
        {service && <div className="pc-booking-selection" aria-live="polite">
          <strong>{selectedServices.length} dịch vụ · {service.durationMinutes} phút · {formatMoney(service.basePrice)}</strong>
          <div className="pc-booking-chips">{selectedServices.map(item => <button type="button" className="pc-booking-chip" key={item.id} disabled={saving || checking} aria-label={`Bỏ ${item.name}`} onClick={() => { selectService(item); setStep(0); }}>{item.name}<X size={14} aria-hidden="true" /></button>)}</div>
        </div>}
        <button type="button" className="pc-button pc-button--line" disabled={saving} onClick={step ? () => setStep(step - 1) : onClose}>{step ? <><ArrowLeft />Quay lại</> : 'Để sau'}</button>
        <button className="pc-button" type="submit" disabled={saving || checking || (step === 0 && (!pet || !service)) || (step === 1 && (!slot || loading)) || (step === 2 && (!member || Boolean(code.trim() && !discount)))}>{saving ? 'Đang đặt lịch...' : step === 2 ? <><Check />Xác nhận đặt lịch</> : <>Tiếp tục<ArrowRight /></>}</button>
      </div>
    </form>
  </Modal>;
}
