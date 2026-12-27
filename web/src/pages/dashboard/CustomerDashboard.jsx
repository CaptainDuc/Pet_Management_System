import React, { useEffect, useRef, useState } from 'react';
import PetPreferences from '../../components/PetPreferences';
import { SlidersHorizontal, PawPrint, Plus, CalendarDays, ArrowRight, ArrowUpRight, Clock3, Phone, AlertCircle, Check, Pencil, RefreshCw, MessageSquare, HeartPulse, Headphones, Scissors } from 'lucide-react';
import { studioPhone, studioPhoneUrl } from '../../utils/studioContact';
import { clinicApi } from '../../api/clinic';
import BookingReview from '../../components/BookingReview';
import { Avatar, Modal } from '../../design-system/components';
import BookingWizard, { formatMoney, formatTime, localDate } from '../../components/BookingWizard';
import { componentLabel, groupServices, rebookingDraft } from '../../components/bookingSelection';
import VietQrPaymentModal from '../../components/VietQrPaymentModal';
import RescheduleDialog from '../../components/RescheduleDialog';
import CustomerExtras from './CustomerExtras';
import CustomerRecords from '../../components/CustomerRecords';
import PaymentSummary from '../../components/PaymentSummary';
import CustomerPromotions from '../../components/CustomerPromotions';
import PhotoInput from '../../components/PhotoInput';
import { canPayBooking, paymentStatusLabel } from './bookingPayment';
import { appointmentProgressLabel } from '../../components/appointmentProgress';
import { appointmentTimeRange, canChangeAppointment, canChangeAppointmentItem, groupAppointments, isOverdueAppointment, showAppointmentPaymentStatus } from './appointmentLifecycle';
import { canAddProducts } from '../../utils/shop';
import { PET_SPECIES, speciesLabel, speciesValue } from '../../utils/petSpecies';

const Shop = React.lazy(() => import('../../components/shop/Shop'));

const emptyPet = { name: '', species: '', gender: 'Đực', dateOfBirth: '', weight: '', photoUrl: '', allergies: '', notes: '' };

function Status({ booking }) {
  return <span className={`pc-status ${['CONFIRMED', 'COMPLETED'].includes(booking.status) ? 'pc-status--ok' : ['CANCELLED', 'NO_SHOW'].includes(booking.status) ? 'pc-status--cancel' : ''}`}>{booking.status === 'CONFIRMED' && <Check size={13} />}{appointmentProgressLabel(booking)}</span>;
}

export default function CustomerDashboard({ user, token, activeTab, setActiveTab, onDataChange, target }) {
  const [preferencesPet, setPreferencesPet] = useState(null);
  const [pets, setPets] = useState([]);
  const [bookings, setBookings] = useState([]);
  const [services, setServices] = useState([]);
  const [categories, setCategories] = useState([]);
  const [serviceGroupId, setServiceGroupId] = useState('bang-gia');
  const serviceGroups = groupServices(services, categories);
  const visibleServices = serviceGroups.find(group => group.id === serviceGroupId).items;
  const [detailBooking, setDetailBooking] = useState(null);
  const [invoiceBookingId, setInvoiceBookingId] = useState('');
  const [loading, setLoading] = useState(true);
  const [bookingDataReady, setBookingDataReady] = useState(false);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState('');
  const [reload, setReload] = useState(0);
  const [petEditor, setPetEditor] = useState(null);
  const [petDraft, setPetDraft] = useState(emptyPet);
  const [savingPet, setSavingPet] = useState(false);
  const [deletingPet, setDeletingPet] = useState(false);
  const [confirmPetDelete, setConfirmPetDelete] = useState(false);
  const [deletePetError, setDeletePetError] = useState('');
  const [preparingPhoto, setPreparingPhoto] = useState(false);
  const [petError, setPetError] = useState('');
  const [bookingPet, setBookingPet] = useState(null);
  const [openCart, setOpenCart] = useState(false);
  const [shopBooking, setShopBooking] = useState(null);
  const [lastBooking, setLastBooking] = useState(null);
  useEffect(() => { if (activeTab !== 'shop') { setShopBooking(null); setOpenCart(false); } }, [activeTab]);
  function buyWith(booking) {
    setShopBooking(booking);
    setActiveTab('shop');
  }
  const [bookingSuggestion, setBookingSuggestion] = useState(null);
  const [repeatBooking, setRepeatBooking] = useState(null);
  const [paymentBooking, setPaymentBooking] = useState(null);
  const [moveBooking, setMoveBooking] = useState(null);
  const [cancelBooking, setCancelBooking] = useState(null);
  const [cancelReason, setCancelReason] = useState('');
  const [cancelError, setCancelError] = useState('');
  const [cancelling, setCancelling] = useState(false);
  const [reportBooking, setReportBooking] = useState(null);
  const [reportText, setReportText] = useState('');
  const [reportError, setReportError] = useState('');
  const [reporting, setReporting] = useState(false);
  const [healthPetId, setHealthPetId] = useState('');
  const [bookingFilter, setBookingFilter] = useState('upcoming');
  const [clock, setClock] = useState(Date.now());
  const handledTarget = useRef(null);
  const openedLandingBooking = useRef(false);
  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    if (loading || !bookingDataReady || openedLandingBooking.current || params.get('book') !== '1') return;
    openedLandingBooking.current = true;
    const name = params.get('service');
    const service = services.find(item => item.id === params.get('serviceId'))
      || services.find(item => item.name.toLocaleLowerCase('vi-VN') === name?.toLocaleLowerCase('vi-VN'));
    book(null, service ? { serviceId: service.id } : null);
    window.history.replaceState(null, '', '/dashboard');
  }, [loading, bookingDataReady, services]);

  useEffect(() => { if (!loading) onDataChange?.({ pets, bookings }); }, [pets, bookings, loading, onDataChange]);
  useEffect(() => {
    if (!target || loading || handledTarget.current === target) return;
    if (target?.petId) setHealthPetId(target.petId);
    if (target?.bookingId) {
      let active = true;
      setDetailBooking(null);
      clinicApi.getBooking(target.bookingId, token).then(booking => {
        if (active) { handledTarget.current = target; setDetailBooking(booking); setError(''); }
      }).catch(err => { if (active) { handledTarget.current = target; setError(err.status === 404 ? 'Lịch hẹn không còn tồn tại hoặc bạn không có quyền xem.' : err.message); } });
      return () => { active = false; };
    }
    handledTarget.current = target;
  }, [target, loading, token]);

  function openHealth(petId) { setHealthPetId(petId); setActiveTab('health'); }

  useEffect(() => {
    let alive = true;
    setLoading(true);
    setError('');
    Promise.allSettled([clinicApi.listAllPets(token), clinicApi.listAllBookings(token), clinicApi.listAllServices(token), clinicApi.serviceCategories(token)])
      .then(results => {
        if (!alive) return;
        [setPets, setBookings, setServices, setCategories].forEach((setter, index) => {
          if (results[index].status === 'fulfilled') setter(results[index].value);
        });
        const failed = results.find(result => result.status === 'rejected');
        setBookingDataReady(results[0].status === 'fulfilled' && results[2].status === 'fulfilled');
        if (failed) setError(failed.reason.message || 'Chưa tải được dữ liệu. Bạn vui lòng thử lại.');
        setLoading(false);
      });
    return () => { alive = false; };
  }, [token, reload]);

  useEffect(() => {
    setClock(Date.now());
    if (activeTab !== 'bookings') return;
    let active = true;
    async function refreshBookings() {
      try {
        const result = await clinicApi.listAllBookings(token);
        if (active) {
          setBookings(result); setClock(Date.now());
          setDetailBooking(current => current ? result.find(booking => booking.id === current.id) || null : null);
        }
      } catch (err) { if (active) setError(err.message); }
    }
    const timer = setInterval(() => { setClock(Date.now()); refreshBookings(); }, 10000);
    window.addEventListener('focus', refreshBookings);
    return () => { active = false; clearInterval(timer); window.removeEventListener('focus', refreshBookings); };
  }, [activeTab, token]);

  const { upcoming: upcomingBookings, ongoing: ongoingBookings, history: historyBookingsList } = groupAppointments(bookings, clock);
  const next = upcomingBookings.filter(booking => appointmentTimeRange(booking).start > clock).sort((a, b) => appointmentTimeRange(a).start - appointmentTimeRange(b).start)[0];

  function editPet(pet, bookingAfterSave = null) {
    setPetEditor(pet || { bookingAfterSave });
    setPetDraft(pet ? { ...emptyPet, ...pet, species: speciesValue(pet.species), weight: pet.weight ?? '', dateOfBirth: pet.dateOfBirth || '', photoUrl: pet.photoUrl || '', allergies: pet.allergies || '', notes: pet.notes || '' } : emptyPet);
    setPetError('');
    setDeletePetError('');
    setConfirmPetDelete(false);
  }

  function book(petId, suggestion = null) {
    setSuccess('');
    if (!bookingDataReady) { setActiveTab('services'); return; }
    if (!pets.length) {
      editPet(null, suggestion || {});
      return;
    }
    setBookingSuggestion(suggestion);
    setBookingPet(pets.some(pet => pet.id === petId) ? petId : pets[0].id);
  }

  useEffect(() => {
    if (!repeatBooking) return;
    let active = true;
    Promise.all([clinicApi.listAllPets(token), clinicApi.listAllServices(token)]).then(([ownPets, catalog]) => {
      if (!active) return;
      const activeServices = catalog.filter(service => service.isActive !== false);
      const draft = rebookingDraft(repeatBooking, ownPets, activeServices);
      setPets(ownPets); setServices(activeServices); setBookingDataReady(true);
      setDetailBooking(null); setError(''); setSuccess('');
      if (ownPets.length) {
        setBookingSuggestion(draft); setBookingPet(draft.petId);
      } else {
        editPet(null, draft);
      }
    }).catch(err => {
      if (active) { setDetailBooking(null); setError(err.message || 'Chưa tải được dịch vụ để đặt lại. Bạn vui lòng thử lại.'); }
    }).finally(() => { if (active) setRepeatBooking(null); });
    return () => { active = false; };
  }, [repeatBooking, token]);

  function repeatButton(booking) {
    return booking.status === 'COMPLETED' && <button type="button" className="pc-button pc-button--soft pc-button--small" disabled={Boolean(repeatBooking)} onClick={() => setRepeatBooking(booking)}>
      <RefreshCw size={15} />{repeatBooking?.id === booking.id ? 'Đang tải dịch vụ…' : 'Đặt lại dịch vụ'}
    </button>;
  }

  async function confirmCancellation(event) {
    event.preventDefault();
    if (cancelling) return;
    setCancelling(true);
    setCancelError('');
    try {
      await clinicApi.cancelBooking(cancelBooking.id, cancelReason.trim(), token);
      setCancelBooking(null);
      setSuccess('Đã hủy lịch hẹn.');
      setReload(value => value + 1);
    } catch (err) { setCancelError(err.message); }
    finally { setCancelling(false); }
  }

  async function savePet(event) {
    event.preventDefault();
    if (savingPet || preparingPhoto || !petDraft.name.trim()) return;
    const species = speciesValue(petDraft.species);
    if (!species) { setPetError('Vui lòng chọn loài Chó hoặc Mèo.'); return; }
    setSavingPet(true);
    setPetError('');
    const payload = {
      name: petDraft.name.trim(), species, gender: petDraft.gender,
      dateOfBirth: petDraft.dateOfBirth || null, weight: petDraft.weight === '' ? null : Number(petDraft.weight),
      photoUrl: petDraft.photoUrl.trim() || null, allergies: petDraft.allergies.trim(), notes: petDraft.notes.trim() || null,
      breedId: species === speciesValue(petEditor.species) ? petEditor.breedId || null : null,
    };
    try {
      const saved = petEditor.id ? await clinicApi.updatePet(petEditor.id, payload, token) : await clinicApi.createPet(payload, token);
      setPets(current => petEditor.id ? current.map(item => item.id === saved.id ? saved : item) : [saved, ...current]);
      setPetEditor(null);
      setSuccess(`Đã lưu hồ sơ của ${saved.name}.`);
      if (petEditor.bookingAfterSave) {
        setBookingSuggestion(petEditor.bookingAfterSave);
        setBookingPet(saved.id);
      }
    } catch (err) { setPetError(err.message || 'Chưa thể lưu hồ sơ. Bạn thử lại nhé.'); }
    finally { setSavingPet(false); }
  }

  async function deletePetProfile() {
    if (!petEditor?.id || deletingPet) return;
    const petId = petEditor.id;
    const petName = petEditor.name;
    setDeletingPet(true);
    setDeletePetError('');
    try {
      await clinicApi.deletePet(petId, token);
      setPets(current => current.filter(pet => pet.id !== petId));
      setPetEditor(null);
      setConfirmPetDelete(false);
      setSuccess(`Đã xóa hồ sơ của ${petName}.`);
    } catch (err) { setDeletePetError(err.message || 'Chưa thể xóa hồ sơ. Bạn thử lại nhé.'); }
    finally { setDeletingPet(false); }
  }

  async function sendReport(event) {
    event.preventDefault();
    if (reporting || !reportText.trim()) return;
    setReporting(true);
    setReportError('');
    try {
      await clinicApi.reportBookingIssue(reportBooking.id, reportText.trim(), token);
      setReportBooking(null);
      setSuccess('Đã gửi lời nhắn đến lễ tân.');
    } catch (err) { setReportError(err.message); }
    finally { setReporting(false); }
  }

  function petCard(pet) {
    const gender = { MALE: 'Đực', FEMALE: 'Cái' }[pet.gender] || pet.gender;
    return <article className="pc-pet" key={pet.id}>
      <div className="pc-pet-heading"><Avatar className="pc-pet-visual" shape="rounded" src={pet.photoUrl} name={pet.name} fallbackIcon={<PawPrint size={29} />} aria-label={`Ảnh của ${pet.name}`} /><div><h3>{pet.name}</h3><p>{pet.breedName || speciesLabel(pet.species)}{gender ? ` · ${gender}` : ''}</p></div></div>
      <div className="pc-pet-body">
        <div className="pc-pet-details"><span><small>Ngày sinh</small>{pet.dateOfBirth ? new Date(pet.dateOfBirth + 'T00:00:00').toLocaleDateString('vi-VN') : 'Chưa cập nhật'}</span><span><small>Cân nặng</small>{pet.weight != null ? `${Number(pet.weight)} kg` : 'Chưa cập nhật'}</span></div>
        {activeTab === 'pets' && pet.notes && <p className="pc-pet-note">{pet.notes}</p>}
        <div className="pc-pet-actions"><button type="button" className="pc-health-link" onClick={() => openHealth(pet.id)}><HeartPulse size={16} />Lịch sử chăm sóc</button><button type="button" className="pc-button pc-button--small" onClick={() => book(pet.id)}><CalendarDays />Đặt lịch</button></div>
        {activeTab === 'pets' && <div className="pc-pet-actions-secondary">
          <button type="button" className="pc-text-button" onClick={() => setPreferencesPet(pet)}><SlidersHorizontal size={14} />Sở thích gợi ý</button>
          <button type="button" className="pc-text-button" onClick={() => editPet(pet)}><Pencil size={14} />Sửa hồ sơ</button></div>}
      </div>
    </article>;
  }

  function renderBookingCard(booking) {
    const range = appointmentTimeRange(booking);
    const start = range.start !== null ? new Date(range.start) : null;
    const expired = isOverdueAppointment(booking, clock);
    const canCancel = canChangeAppointment(booking, clock);
    return <article className="pc-booking" key={booking.id}>
      <div className="pc-booking-date">{start ? start.toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', timeZone: 'Asia/Ho_Chi_Minh' }) : 'Chưa có ngày'}<strong>{start ? formatTime(start) : '—'}</strong></div>
      <div className="pc-booking-info"><h3>{pets.find(pet => pet.id === booking.petId)?.name || booking.petName || 'Thú cưng'} · {booking.items?.map(item => item.serviceName).join(', ')}</h3><p>Mã hẹn BK-{String(booking.id).slice(0, 8).toUpperCase()}</p>{booking.items?.length > 0 && <ul>{booking.items.map(item => <li key={item.id}>{item.serviceName} · {item.startTime ? new Date(item.startTime).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' }) : 'Chưa có giờ'}{item.endTime && ` – ${formatTime(item.endTime)}`}{item.staffName ? ' · Phụ trách: ' + item.staffName :
            bookingFilter !== 'history' && ' · Chờ phân công'}{item.preferredStaffName && ' · Mong muốn: ' + item.preferredStaffName}</li>)}</ul>}{expired ? <span className="pc-status">Đã qua giờ hẹn</span> : <Status booking={booking} />}{booking.staffNote && <p className="mt-2">PetCare Studio: {booking.staffNote}</p>}<button className="pc-text-button ml-3" onClick={() => setDetailBooking(booking)}>Xem chi tiết<ArrowRight size={14} /></button><button className="pc-text-button ml-3" onClick={() => { setReportBooking(booking); setReportText(''); setReportError(''); }}><MessageSquare size={14} />Nhắn lễ tân</button></div>
      <div className="pc-booking-end">{canAddProducts(booking) && <button className="pc-text-button" onClick={() => buyWith(booking)}>Mua kèm</button>}{repeatButton(booking)}{booking.status === 'COMPLETED' && <BookingReview booking={booking} token={token} />}<strong>{formatMoney(booking.totalAmount)}</strong>{Number(booking.discountAmount) > 0 && <small className="pc-muted">Đã giảm {formatMoney(booking.discountAmount)}{booking.promotionCode ? ` · ${booking.promotionCode}` : ''}</small>}{showAppointmentPaymentStatus(booking) && <span className={`pc-status ${booking.paymentStatus === 'PAID' ? 'pc-status--ok' : ''}`}>{booking.paymentStatus === 'PAID' && <Check size={13} />}{paymentStatusLabel(booking.paymentStatus)}</span>}{canPayBooking(booking.paymentStatus, booking.status) && !booking.payment?.reviewRequired && <button className="pc-button pc-button--soft pc-button--small" onClick={() => setPaymentBooking({ ...booking, rawAmount: Number(booking.totalAmount), petName: pets.find(pet => pet.id === booking.petId)?.name, code: `BK-${String(booking.id).slice(0, 8).toUpperCase()}` })}>Thanh toán</button>}{['PENDING', 'CONFIRMED'].includes(booking.status) && booking.items?.some(i => canChangeAppointmentItem(booking, i, clock)) && <button className="pc-text-button" onClick={() => setMoveBooking(booking)}>Đổi lịch hẹn</button>}{canCancel && <button className="pc-text-button" onClick={() => { setCancelBooking(booking); setCancelReason(''); setCancelError(''); }}>Hủy lịch hẹn</button>}{['PENDING', 'CONFIRMED'].includes(booking.status) && range.start && !expired && !canCancel && <small className="pc-muted">Cần hỗ trợ thay đổi? Vui lòng liên hệ lễ tân.</small>}</div>
    </article>;
  }

  const mainContent = activeTab === 'shop' ? (
    <Shop token={token} userId={user.id} bookings={bookings} initialBooking={shopBooking} initialCart={openCart} />
  ) : ['health', 'invoices'].includes(activeTab) ? (
    <CustomerRecords requestedBookingId={invoiceBookingId} tab={activeTab} pets={pets} token={token} requestedPetId={healthPetId} petsLoading={loading} petsError={error} onRetryPets={() => setReload(value => value + 1)} onBook={petId => book(petId)} onAddPet={() => editPet(null)} />
  ) : activeTab === 'promotions' ? (
    <CustomerPromotions token={token} onBook={promotion => book(null, promotion ? { promotionCode: promotion.code } : null)} />
  ) : ['loyalty', 'ai-chat'].includes(activeTab) ? (
    <CustomerExtras onCart={() => { setOpenCart(true); setActiveTab('shop'); }} onPetsLoaded={setPets} user={user} token={token} activeTab={activeTab} />
  ) : (
    <>
      <div className="pc-heading"><div><h1>{activeTab === 'overview' ? `Xin chào, ${user?.fullName?.split(' ').slice(-1)[0] || 'bạn'}!` : activeTab === 'pets' ? 'Thú cưng của tôi' : activeTab === 'services' ? 'Dịch vụ chăm sóc' : 'Lịch hẹn dịch vụ'}</h1><p>{activeTab === 'overview' ? 'Một nơi lưu giữ những điều quan trọng của bé.' : activeTab === 'pets' ? 'Hồ sơ cơ bản để đặt lịch và lưu ý chăm sóc cho từng bé.' : activeTab === 'services' ? 'Chọn dịch vụ phù hợp, xem giá và đặt lịch cho bé.' : 'Theo dõi các buổi chăm sóc, người phụ trách và thanh toán của bé.'}</p></div>{activeTab !== 'overview' && activeTab !== 'services' && <button className="pc-button" disabled={loading} onClick={() => activeTab === 'pets' ? editPet(null) : book()}>{activeTab === 'pets' ? <><Plus />Thêm thú cưng</> : <><Plus />Đặt lịch hẹn mới</>}</button>}</div>
      {error && <div className="pc-notice" role="alert"><AlertCircle size={18} /><span>{error}</span><button className="pc-text-button" onClick={() => setReload(value => value + 1)}><RefreshCw size={16} />Thử lại</button></div>}
      {success && <div className="pc-notice pc-notice--success" role="status"><Check size={18} />{success}{canAddProducts(lastBooking) && activeTab === 'bookings' && success.startsWith('Đã giữ giờ') && <button className="pc-text-button" onClick={() => buyWith(lastBooking)}>Mua kèm cho bé</button>}</div>}
      {loading ? (
        <div className="pc-empty" role="status"><RefreshCw /><p>Đang chuẩn bị không gian của bạn...</p></div>
      ) : (
        <>
          {activeTab === 'overview' && <section className="pc-welcome"><div className="pc-welcome-copy"><h2>Một buổi hẹn, thêm niềm vui cho bé.</h2><p>Tắm sấy, cắt tỉa và chăm sóc thường ngày. Chọn dịch vụ, xem giá và tìm giờ hẹn phù hợp cho bé.</p><div className="pc-form-actions"><button type="button" className="pc-button" onClick={() => book()}><Plus />Đặt lịch hẹn mới</button><button type="button" className="pc-button pc-button--soft" onClick={() => setActiveTab('services')}><Scissors />Khám phá dịch vụ</button></div></div><img src="/images/customer-clinic.jpg" alt="Không gian chăm sóc thú cưng" /></section>}
          {activeTab === 'services' && <>
            <div className="pc-segments" role="group" aria-label="Nhóm dịch vụ chăm sóc">
              {serviceGroups.map(group => <button type="button" key={group.id} aria-pressed={group.id === serviceGroupId} onClick={() => setServiceGroupId(group.id)}>
                {group.id === 'combo' ? 'Chăm sóc combo' : 'Chăm sóc cơ bản'} ({group.items.length})
              </button>)}
            </div>
            {visibleServices.length ? <div className="pc-service-grid">{visibleServices.map(service =>
              <article className="pc-service" key={service.id}>
                <Scissors size={25} /><h2>{service.name}</h2>
                {service.description && <p>{service.description}</p>}
                {service.includedServiceIds?.length > 0 && <p>{componentLabel(service, services)}</p>}
                {!service.description && !service.includedServiceIds?.length && <p>Liên hệ PetCare Studio để được tư vấn thêm về dịch vụ.</p>}
                {service.durationMinutes > 0 && <p><Clock3 size={14} className="inline" /> {service.durationMinutes} phút</p>}
                <div className="pc-service-footer"><strong>{formatMoney(service.basePrice)}</strong>
                  <button type="button" className="pc-button pc-button--small" onClick={() => book(null, { serviceId: service.id })}><CalendarDays />Đặt lịch</button>
                </div>
              </article>)}</div> : <div className="pc-empty"><Scissors /><h3>Chưa có dịch vụ trong nhóm này</h3></div>}
          </>}
          {['overview', 'pets'].includes(activeTab) && (
            <div className={activeTab === 'overview' ? 'pc-workspace' : ''}>
              <section><div className="pc-section-title"><h2>Thú cưng của tôi <span className="pc-count">({pets.length})</span></h2>{activeTab === 'overview' && <button className="pc-text-button" onClick={() => setActiveTab('pets')}>Xem tất cả<ArrowRight size={15} /></button>}</div>
              {pets.length === 0 ? <div className="pc-empty"><PawPrint /><h3>Chào đón người bạn nhỏ đầu tiên</h3><p>Thêm hồ sơ để lưu thông tin và đặt những buổi hẹn chăm sóc cho bé.</p><button className="pc-button pc-button--soft" onClick={() => editPet(null)}><Plus />Thêm thú cưng</button></div> : <div className="pc-pet-grid">{(activeTab === 'overview' ? pets.slice(0, 2) : pets).map(petCard)}<button className="pc-add-pet" onClick={() => editPet(null)}><span><Plus size={23} /></span><strong>Thêm một người bạn nhỏ</strong><span className="!bg-transparent !w-auto !h-auto">Tạo hồ sơ mới cho bé</span></button></div>}
              </section>
              {activeTab === 'overview' && <aside className="pc-overview-aside" aria-label="Lịch hẹn sắp tới và hỗ trợ">
                <section className="pc-panel pc-next"><h2>Buổi hẹn sắp tới</h2>{next ? <><Status booking={next} /><div className="pc-date"><CalendarDays size={19} />{new Date(appointmentTimeRange(next).start).toLocaleDateString('vi-VN')} · {formatTime(appointmentTimeRange(next).start)}</div><h3>{pets.find(pet => pet.id === next.petId)?.name || 'Thú cưng của bạn'}</h3><p className="pc-muted">{next.items.map(item => item.serviceName).join(', ')}</p><button className="pc-text-button" onClick={() => setDetailBooking(next)}>Chi tiết lịch hẹn<ArrowRight size={15} /></button></> : <><CalendarDays size={30} color="#6c9dc2" /><p className="pc-muted mt-4">{error ? 'Chưa tải được lịch hẹn. Vui lòng thử lại.' : 'Chưa có buổi hẹn nào sắp tới. Chọn một ngày phù hợp, phần còn lại để PetCare Studio chăm lo.'}</p><button className="pc-text-button" onClick={() => book()}>Tìm một buổi hẹn<ArrowRight size={15} /></button></>}</section>
                <section className="pc-panel pc-help"><Headphones size={25} /><h3>Cần một chút hỗ trợ?</h3><p>Bạn cần tư vấn dịch vụ hoặc chọn giờ hẹn? Lễ tân có thể hỗ trợ bạn qua điện thoại.</p><a href={studioPhoneUrl} className="pc-text-button"><Phone size={16} />{studioPhone}<ArrowUpRight size={15} /></a><div><button type="button" className="pc-text-button" onClick={() => setActiveTab('ai-chat')}><MessageSquare size={16} />Hỏi trợ lý PetCare<ArrowRight size={15} /></button></div></section>
              </aside>}
            </div>
          )}
          {activeTab === 'bookings' && <>
            <div className="pc-segments" aria-label="Lọc lịch hẹn">{[['upcoming', 'Sắp tới', upcomingBookings], ['ongoing', 'Đang diễn ra', ongoingBookings], ['history', 'Lịch sử', historyBookingsList]].map(([id, label, items]) => <button type="button" key={id} aria-pressed={bookingFilter === id} onClick={() => setBookingFilter(id)}>{label} ({items.length})</button>)}</div>
            <div className="pc-booking-list">{(bookingFilter === 'upcoming' ? upcomingBookings : bookingFilter === 'ongoing' ? ongoingBookings : historyBookingsList).length ? (bookingFilter === 'upcoming' ? upcomingBookings : bookingFilter === 'ongoing' ? ongoingBookings : historyBookingsList).map(renderBookingCard) : <div className="pc-empty"><CalendarDays /><h3>{bookingFilter === 'upcoming' ? 'Chưa có lịch hẹn sắp tới' : bookingFilter === 'ongoing' ? 'Không có buổi hẹn đang diễn ra' : 'Chưa có lịch sử hẹn'}</h3><p>{bookingFilter === 'history' ? 'Lịch đã qua giờ hẹn, đã hoàn thành, đã hủy hoặc vắng mặt sẽ xuất hiện tại đây.' : 'Chọn dịch vụ và thời gian phù hợp để đặt một buổi hẹn cho bé.'}</p>{bookingFilter === 'upcoming' && <button type="button" className="pc-button pc-button--soft" onClick={() => book()}><Plus />Đặt lịch cho bé</button>}</div>}</div>
          </>}
        </>
      )}</>
    );

  return (
    <>
      {mainContent}
      <Modal isOpen={Boolean(detailBooking)} onClose={() => setDetailBooking(null)} title="Chi tiết lịch hẹn" size="lg" className="pc-light pc-dialog pc-workspace-dialog">
        {detailBooking && <div className="pc-form">
          <dl className="pc-summary">
            <div><dt>Trạng thái lịch</dt><dd>{isOverdueAppointment(detailBooking, clock) && 'Đã qua giờ hẹn · Ghi nhận cuối cùng: '}{appointmentProgressLabel(detailBooking)}</dd></div>
            <div><dt>Thú cưng</dt><dd>{detailBooking.petName || pets.find(pet => pet.id === detailBooking.petId)?.name || 'Thú cưng'}</dd></div>
            <div><dt>Cơ sở chăm sóc</dt><dd>PetCare Studio</dd></div>
            {(detailBooking.items || []).map(item => <React.Fragment key={item.id}>
              <div><dt>Dịch vụ</dt><dd>{item.serviceName}</dd></div>
              {item.status && <div><dt>Tiến độ dịch vụ</dt><dd>{appointmentProgressLabel(item)}</dd></div>}
              <div><dt>Thời gian</dt><dd>{item.startTime ? new Date(item.startTime).toLocaleString('vi-VN', { dateStyle: 'full', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' }) : 'Chưa xác định'}{item.endTime && ` – ${formatTime(item.endTime)}`}</dd></div>
              <div><dt>Người phụ trách</dt><dd>{item.staffName || 'Chưa phân công'}</dd></div>
              {item.preferredStaffName && <div><dt>Người phụ trách mong muốn</dt><dd>{item.preferredStaffName}</dd></div>}
              <div><dt>Giá dịch vụ</dt><dd>{formatMoney(item.unitPrice)}</dd></div>
            </React.Fragment>)}
            {Number(detailBooking.discountAmount) > 0 && <div><dt>Tổng ưu đãi {detailBooking.promotionCode && `· ${detailBooking.promotionCode}`}</dt><dd>−{formatMoney(detailBooking.discountAmount)}</dd></div>}
            <div className="pc-summary-total"><dt>Tổng thanh toán</dt><dd>{formatMoney(detailBooking.totalAmount)}</dd></div>
            {showAppointmentPaymentStatus(detailBooking) && <div><dt>Thanh toán</dt><dd>{paymentStatusLabel(detailBooking.paymentStatus)}{detailBooking.paymentMethod && ` · ${detailBooking.paymentMethod === 'ONLINE' ? 'Chuyển khoản' : 'Tại quầy'}`}</dd></div>}
          </dl>
          <PaymentSummary source={detailBooking} />
          {repeatButton(detailBooking)}
          <button type="button" className="pc-button pc-button--soft" onClick={() => { setInvoiceBookingId(detailBooking.id); setDetailBooking(null); setActiveTab('invoices'); }}>Xem hóa đơn của lịch này</button>
          {detailBooking.notes && <p>Ghi chú của bạn: {detailBooking.notes}</p>}
          {detailBooking.staffNote && <p>PetCare Studio: {detailBooking.staffNote}</p>}
          <div className="pc-form-actions"><button type="button" className="pc-button pc-button--line" onClick={() => setDetailBooking(null)}>Đóng</button></div>
        </div>}
      </Modal>
      {preferencesPet && activeTab === 'pets' && pets.some(pet => pet.id === preferencesPet.id) &&
      <PetPreferences key={user.id + preferencesPet.id} pet={preferencesPet} token={token} onClose={() => setPreferencesPet(null)} />}
    <Modal isOpen={Boolean(petEditor) && !confirmPetDelete} onClose={savingPet || deletingPet || preparingPhoto ? undefined : () => { setPetEditor(null); setConfirmPetDelete(false); }} title={petEditor?.id ? `Hồ sơ của ${petEditor.name}` : petEditor?.bookingAfterSave ? 'Thêm thú cưng để đặt lịch' : 'Thêm một người bạn nhỏ'} size="lg" className="pc-light pc-dialog pc-workspace-dialog">
      <form className="pc-form" onSubmit={savePet}>
        {petError && <div className="pc-notice" role="alert">{petError}</div>}
        <label className="pc-field">Tên của bé<input name="petName" required maxLength={100} value={petDraft.name} placeholder="Ví dụ: Bông, Milo..." onChange={event => setPetDraft({ ...petDraft, name: event.target.value })} /></label>
        <div className="pc-form-grid"><label className="pc-field">Loài<select name="petSpecies" required value={petDraft.species} onChange={event => setPetDraft({ ...petDraft, species: event.target.value })}><option value="" disabled>Chọn Chó hoặc Mèo</option>{PET_SPECIES.map(item => <option key={item.value} value={item.value}>{item.label}</option>)}</select></label><label className="pc-field">Giới tính<select name="petGender" value={petDraft.gender || ''} onChange={event => setPetDraft({ ...petDraft, gender: event.target.value })}><option value="">Chưa cập nhật</option>{[...new Set(['Đực', 'Cái', petDraft.gender].filter(Boolean))].map(value => <option key={value}>{value}</option>)}</select></label></div>
        <div className="pc-form-grid"><label className="pc-field">Ngày sinh<input name="petBirthday" type="date" max={localDate()} value={petDraft.dateOfBirth} onChange={event => setPetDraft({ ...petDraft, dateOfBirth: event.target.value })} /></label><label className="pc-field">Cân nặng (kg)<input name="petWeight" type="number" min="0.01" step="0.01" placeholder="Ví dụ: 4.5" value={petDraft.weight} onChange={event => setPetDraft({ ...petDraft, weight: event.target.value })} /></label></div>
        <PhotoInput label="Ảnh của bé" emptyLabel="Kéo ảnh của bé vào đây" name="petPhoto" value={petDraft.photoUrl} onChange={photoUrl => setPetDraft(current => ({ ...current, photoUrl }))} disabled={savingPet} onBusyChange={setPreparingPhoto} />
        <label className="pc-field">Dị ứng thực phẩm (cách nhau bằng dấu phẩy)<input name="allergies" maxLength={500} value={petDraft.allergies} onChange={event => setPetDraft({ ...petDraft, allergies: event.target.value })} placeholder="Ví dụ gà, bò, hải sản" /></label>
        <label className="pc-field">Giống và điều cần lưu ý<textarea name="petNotes" maxLength={2000} value={petDraft.notes} onChange={event => setPetDraft({ ...petDraft, notes: event.target.value })} placeholder="Giống Poodle, thói quen chăm sóc..." /></label>
        <div className="pc-form-actions">{petEditor?.id && <button type="button" className="pc-text-button pc-text-button--danger" disabled={savingPet || preparingPhoto} aria-haspopup="dialog" onClick={() => { setConfirmPetDelete(true); setDeletePetError(''); }}>Xóa hồ sơ</button>}<span className="flex-1" /><button type="button" className="pc-button pc-button--line" disabled={savingPet || preparingPhoto} onClick={() => setPetEditor(null)}>Để sau</button><button type="submit" className="pc-button" disabled={savingPet || preparingPhoto}>{savingPet ? 'Đang lưu...' : preparingPhoto ? 'Đang chuẩn bị ảnh...' : <><Check />{petEditor?.bookingAfterSave ? 'Lưu và tiếp tục đặt lịch' : 'Lưu hồ sơ'}</>}</button></div>
      </form>
    </Modal>
    <Modal isOpen={confirmPetDelete} onClose={deletingPet ? undefined : () => setConfirmPetDelete(false)} title="Xóa hồ sơ thú cưng?" description={`Bạn có chắc muốn xóa hồ sơ của ${petEditor?.name}? Hồ sơ sẽ bị ẩn khỏi danh sách; lịch hẹn và lịch sử liên quan vẫn được giữ lại.`} variant="confirmation" loading={deletingPet} aria-busy={deletingPet} className="pc-light pc-dialog pc-workspace-dialog">
      <div className="pc-form">
        {deletePetError && <div className="pc-notice" role="alert">{deletePetError}</div>}
        <div className="pc-form-actions"><button type="button" className="pc-button pc-button--line" disabled={deletingPet} onClick={() => setConfirmPetDelete(false)}>Quay lại</button><button type="button" className="pc-button" disabled={deletingPet} onClick={deletePetProfile}>{deletingPet ? 'Đang xóa...' : 'Xóa hồ sơ'}</button></div>
      </div>
    </Modal>
    {bookingPet !== null && <BookingWizard pets={pets} services={services} initialPetId={bookingPet} suggestion={bookingSuggestion} token={token} onClose={() => setBookingPet(null)} onBooked={booking => { setLastBooking(booking); setBookingPet(null); setBookingFilter('upcoming'); setActiveTab('bookings'); setSuccess(`Đã giữ giờ hẹn. Tổng tiền được hệ thống xác nhận: ${formatMoney(booking.totalAmount)}. PetCare Studio sẽ thông báo khi phân công người phụ trách.`); setReload(value => value + 1); }} />}
    {moveBooking && <RescheduleDialog booking={moveBooking} token={token} customer onClose={() => setMoveBooking(null)} onSaved={() => {
      setMoveBooking(null); setSuccess('Đã cập nhật lịch hẹn.'); setReload(n => n + 1);
    }} />}
    <VietQrPaymentModal open={Boolean(paymentBooking)} booking={paymentBooking} onClose={() => setPaymentBooking(null)} onPaid={payment => { setPaymentBooking(null); setSuccess(`Đã nhận thanh toán ${formatMoney(payment.amount)}. Hóa đơn sẽ xuất hiện sau khi hoàn tất buổi khám.`); setReload(value => value + 1); }} />
    <Modal isOpen={Boolean(cancelBooking)} onClose={cancelling ? undefined : () => setCancelBooking(null)} title="Hủy lịch hẹn này?" className="pc-light pc-dialog pc-workspace-dialog"><form className="pc-form" onSubmit={confirmCancellation}><p className="pc-muted">Bạn có thể hủy khi còn ít nhất 30 phút trước giờ hẹn. Giờ hẹn sau khi hủy sẽ được mở lại cho khách khác.</p>{cancelBooking?.paymentStatus === 'PAID' && <p className="pc-notice">Lịch đã thanh toán sẽ không tự động được hoàn tiền. Vui lòng liên hệ lễ tân để được hỗ trợ.</p>}{cancelError && <p className="pc-notice" role="alert">{cancelError}</p>}<label className="pc-field">Lý do hủy<textarea maxLength={1000} value={cancelReason} onChange={event => setCancelReason(event.target.value)} placeholder="Bạn có thể cho lễ tân biết lý do..." /></label><div className="pc-form-actions"><button type="button" className="pc-button pc-button--line" disabled={cancelling} onClick={() => setCancelBooking(null)}>Giữ lịch hẹn</button><button className="pc-button" disabled={cancelling}>{cancelling ? 'Đang hủy...' : 'Xác nhận hủy lịch'}</button></div></form></Modal>
    <Modal isOpen={Boolean(reportBooking)} onClose={reporting ? undefined : () => setReportBooking(null)} title="Nhắn lễ tân" className="pc-light pc-dialog pc-workspace-dialog"><form className="pc-form" onSubmit={sendReport}>{reportError && <p className="pc-notice" role="alert">{reportError}</p>}<p>{reportBooking?.petName} · BK-{reportBooking?.id.slice(0, 8).toUpperCase()}</p><label className="pc-field">Lời nhắn của bạn<textarea required maxLength={2000} value={reportText} onChange={event => setReportText(event.target.value)} /></label><div className="pc-form-actions"><button className="pc-button" disabled={reporting || !reportText.trim()}>{reporting ? 'Đang gửi…' : 'Gửi lời nhắn'}</button></div></form></Modal>
    </>
  );
}
