import React, { useEffect, useState } from 'react';
import { clinicApi } from '../api/clinic';
import { Modal } from '../design-system/components';
import AssignVisitDialog from './AssignVisitDialog';
import BookingWizard from './BookingWizard';
import StaffAppointmentDetail from './StaffAppointmentDetail';
import ReceptionInbox from './ReceptionInbox';
import PreviousCare from './PreviousCare';
import { groupPendingVisits, visitTime } from './visitAssignments';

const zone = 'Asia/Ho_Chi_Minh';
const clinicDate = () => new Intl.DateTimeFormat('sv-SE', { timeZone: zone }).format(new Date());
const clinicDateOf = value => new Intl.DateTimeFormat('sv-SE', { timeZone: zone }).format(new Date(value));
const time = new Intl.DateTimeFormat('vi-VN', { hour: '2-digit', minute: '2-digit', timeZone: zone });

function WalkIn({ token, onClose, onSaved }) {
  const [contact, setContact] = useState('');
  const [pets, setPets] = useState([]);
  const [services, setServices] = useState([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  async function find(event) {
    event.preventDefault();
    setError(''); setBusy(true);
    try {
      const [matches, catalog] = await Promise.all([
        clinicApi.findClientPets(contact.trim(), token), clinicApi.listAllServices(token),
      ]);
      if (!matches.length) { setError('Chưa tìm thấy thú cưng. Kiểm tra thông tin hoặc đề nghị khách đăng ký và thêm hồ sơ thú cưng.'); return; }
      setServices(catalog);
      setPets(matches);
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  }
  if (pets.length) return <BookingWizard pets={pets} initialPetId={pets[0].id} services={services} token={token}
    walkInCustomerId={pets[0].customerId} visitDate={clinicDate()} onClose={onClose} onBooked={onSaved} />;
  return <Modal isOpen onClose={busy ? undefined : onClose} title="Tiếp đón khách vãng lai" className="pc-light pc-dialog">
    <form className="pc-form" onSubmit={find}>
      <label className="pc-field">Email hoặc số điện thoại đã đăng ký<input required value={contact}
        onChange={e => setContact(e.target.value)} /></label>
      {error && <p className="pc-notice" role="alert">{error}</p>}
      <button className="pc-button" disabled={busy || !contact.trim()}>{busy ? 'Đang tìm…' : 'Tìm hồ sơ thú cưng'}</button>
    </form>
  </Modal>;
}

function PendingAssignments({ date, token, revision, busy, onAssign }) {
  const [rows, setRows] = useState(null);
  const [failed, setFailed] = useState(false);
  const [retry, setRetry] = useState(0);

  useEffect(() => {
    let active = true, loading = false;
    async function load() {
      if (loading) return;
      loading = true;
      try {
        const result = await clinicApi.pendingAssignments(token);
        if (active) { setRows(groupPendingVisits(result.filter(row => clinicDateOf(row.startTime) > date))); setFailed(false); }
      } catch {
        if (active) { setFailed(true); setRows(null); }
      } finally { loading = false; }
    }
    load();
    const timer = setInterval(load, 10000);
    window.addEventListener('focus', load);
    return () => { active = false; clearInterval(timer); window.removeEventListener('focus', load); };
  }, [date, token, revision, retry]);

  return <section className="space-y-2" aria-label="Sắp tới cần phân công">
    <h3 className="pc-section-title">Sắp tới cần phân công {rows && <span className="pc-count">({rows.length})</span>}</h3>
    {failed ? <p className="pc-notice" role="alert">Chưa tải được lịch chờ phân công. <button className="pc-text-button"
      onClick={() => { setFailed(false); setRetry(n => n + 1); }}>Thử lại</button></p>
      : rows === null ? <p className="pc-muted" role="status">Đang tải lịch chờ phân công…</p>
      : !rows.length && <p className="pc-muted">Không có lịch chờ phân công sau ngày đang xem.</p>}
    {rows?.map(row => <article key={row.itemId} className="rounded-xl border border-slate-200 p-4 flex flex-wrap items-center justify-between gap-3">
      <div><strong>{visitTime(row, true)} · {row.customerName} · {row.petName}</strong>
        <p>{row.serviceName} · Mong muốn: {row.preferredStaffName || 'Studio sắp xếp'}</p></div>
      <button className="pc-button pc-button--small" disabled={busy} onClick={() => onAssign(row)}>Phân công</button>
    </article>)}
  </section>;
}

export default function ClinicVisitQueue({ token, reception = false, onCashier, care = false }) {
  const [date, setDate] = useState(clinicDate);
  const mine = !reception;
  const pendingAssignments = false;
  const [assignment, setAssignment] = useState(null);
  const [resultVisit, setResultVisit] = useState(null);
  const [note, setNote] = useState('');
  const [noShowVisit, setNoShowVisit] = useState(null);
  const [visits, setVisits] = useState([]);
  const [search, setSearch] = useState('');
  const [detailBookingId, setDetailBookingId] = useState(null);
  const [lookupOpen, setLookupOpen] = useState(false);
  const [lookupText, setLookupText] = useState('');
  const [lookupRows, setLookupRows] = useState([]);
  const [lookupBusy, setLookupBusy] = useState(false);
  const [lookupError, setLookupError] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [feedback, setFeedback] = useState('');
  const [actionError, setActionError] = useState('');
  const [busy, setBusy] = useState(false);
  const [walkIn, setWalkIn] = useState(false);
  const [revision, setRevision] = useState(0);
  const refresh = () => setRevision(n => n + 1);

  useEffect(() => {
    let active = true;
    let pending = false;
    setVisits([]); setError(''); setLoading(true);
    async function load() {
      if (pending) return;
      pending = true;
      try {
        const today = await clinicApi.visitQueue(date, mine, token);
        if (active) {
          setVisits([...today].sort((a, b) => Date.parse(a.startTime) - Date.parse(b.startTime)));
          setNoShowVisit(current => today.some(row => row.bookingId === current?.bookingId && row.canMarkNoShow) ? current : null);
          setError('');
        }
      } catch (err) {
        if (active) { setVisits([]); setNoShowVisit(null); setError(err.message); }
      } finally { pending = false; if (active) setLoading(false); }
    }
    load();
    const timer = setInterval(load, 10000);
    window.addEventListener('focus', load);
    return () => { active = false; clearInterval(timer); window.removeEventListener('focus', load); };
  }, [date, mine, pendingAssignments, token, revision]);

  async function act(visit, action, body) {
    setBusy(true); setActionError(''); setFeedback('');
    try {
      if (action === 'no-show') await clinicApi.markNoShow(visit.bookingId, token);
      else await clinicApi.visitAction(visit, action, token, body);
      setFeedback(action === 'no-show' ? `Đã ghi nhận ${visit.petName} vắng mặt.`
        : ({ 'check-in': 'Đã tiếp đón', start: 'Đã bắt đầu dịch vụ cho', complete: 'Đã hoàn tất dịch vụ cho' })[action] + ' ' + visit.petName + '.');
      return true;
    } catch (err) {
      setActionError(err.message === 'BOOKING_CUSTOMER_ALREADY_CHECKED_IN' ? 'Lịch hẹn này đã được tiếp đón.' : err.message);
      return false;
    }
    finally { setBusy(false); refresh(); }
  }

  async function findCustomer(event) {
    event.preventDefault();
    if (!lookupText.trim()) return;
    setLookupBusy(true); setLookupError('');
    try { setLookupRows(await clinicApi.clients(lookupText.trim(), token)); }
    catch (err) { setLookupError(err.message || 'Không tìm được khách hàng.'); }
    finally { setLookupBusy(false); }
  }

  if (reception) {
    const matching = groupPendingVisits(visits).filter(row => `${row.customerName} ${row.petName} ${row.serviceName}`
      .toLocaleLowerCase('vi').includes(search.trim().toLocaleLowerCase('vi')));
    const groups = [
      { title: 'Sắp đến', rows: matching.filter(row => !row.checkedInAt && !['IN_PROGRESS', 'COMPLETED'].includes(row.status)) },
      { title: 'Đã đến · Chờ tiếp nhận', rows: matching.filter(row => row.checkedInAt && !['IN_PROGRESS', 'COMPLETED'].includes(row.status)) },
      { title: 'Đang thực hiện', rows: matching.filter(row => row.status === 'IN_PROGRESS') },
      { title: 'Hoàn tất', rows: matching.filter(row => row.status === 'COMPLETED') },
    ];
    const visitRow = row => <article key={row.itemId} className="rounded-xl border border-slate-200 p-4 flex flex-wrap items-center justify-between gap-3">
      <div><strong>{visitTime(row)} · {row.customerName} · {row.petName}</strong>
        <p>{row.serviceName} · Phụ trách: {row.staffName || 'Chờ phân công'}</p>
        {row.preferredStaffName && !row.staffName && <p className="pc-muted">Khách mong muốn: {row.preferredStaffName}</p>}
      </div>
      <div className="flex flex-wrap items-center gap-2">
        {!row.staffName && !['IN_PROGRESS', 'COMPLETED'].includes(row.status) && <button className="pc-button pc-button--small" disabled={busy} onClick={() => setAssignment(row)}>Phân công</button>}
        {row.staffName && !row.checkedInAt && ['PENDING', 'CONFIRMED'].includes(row.status) && <button className="pc-button pc-button--small" disabled={busy || clinicDateOf(row.startTime) !== clinicDate()} onClick={() => act(row, 'check-in')}>Xác nhận đã đến</button>}
        {row.canMarkNoShow && <button className="pc-button pc-button--line pc-button--small" disabled={busy} onClick={() => { setNoShowVisit(row); setActionError(''); }}>Khách không đến</button>}
        <button className="pc-text-button" onClick={() => setDetailBookingId(row.bookingId)}>Chi tiết</button>
        <button className="pc-text-button" onClick={() => onCashier(row.bookingId)}>Thu ngân</button>
      </div>
    </article>;
    return <section className="pc-light pc-panel space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3"><div><h2>Bàn tiếp đón</h2><p className="pc-muted">Lịch trong ngày, sắp theo giờ hẹn.</p></div><div className="flex flex-wrap gap-2"><button className="pc-button pc-button--soft" onClick={() => setLookupOpen(true)}>Tra khách hàng</button><button className="pc-button" onClick={() => setWalkIn(true)}>Tiếp đón khách vãng lai</button></div></div>
      <ReceptionInbox token={token} />
      <div className="flex flex-wrap items-end gap-3"><label className="pc-field">Ngày hẹn<input type="date" required value={date} onChange={event => { if (event.target.value) setDate(event.target.value); }} /></label><label className="pc-field">Tìm chủ nuôi, thú cưng hoặc dịch vụ<input value={search} onChange={event => setSearch(event.target.value)} placeholder="Nhập tên để lọc lịch" /></label><button className="pc-text-button" disabled={loading || busy} onClick={refresh}>Làm mới</button></div>
      {feedback && <p role="status">{feedback}</p>}
      {(error || actionError) && <p className="pc-notice" role="alert">{error || actionError}</p>}
      {loading && <p role="status">Đang tải lịch hẹn…</p>}
      {!loading && !error && groups.map(group => <section key={group.title} className="space-y-2"><h3 className="pc-section-title">{group.title} <span className="pc-count">({group.rows.length})</span></h3>{group.rows.length ? group.rows.map(visitRow) : <p className="pc-muted">Chưa có lịch trong nhóm này.</p>}</section>)}
      <PendingAssignments key={date} date={date} token={token} revision={revision} busy={busy} onAssign={setAssignment} />
      {assignment && <AssignVisitDialog visit={assignment} token={token} onClose={() => setAssignment(null)} onSaved={message => { setAssignment(null); setFeedback(message); refresh(); }} />}
      {walkIn && <WalkIn token={token} onClose={() => setWalkIn(false)} onSaved={() => { setWalkIn(false); setDate(clinicDate()); setFeedback('Đã tiếp đón khách tại quầy.'); refresh(); }} />}
      {detailBookingId && <StaffAppointmentDetail bookingId={detailBookingId} token={token} onClose={() => setDetailBookingId(null)} onCashier={id => { setDetailBookingId(null); onCashier(id); }} />}
      {noShowVisit && <Modal isOpen onClose={busy ? undefined : () => setNoShowVisit(null)} title="Xác nhận khách không đến" className="pc-light pc-dialog">
        <div className="pc-form"><p>BK-{noShowVisit.bookingId.slice(0, 8).toUpperCase()} · {noShowVisit.petName}</p><p>Chỉ xác nhận sau khi kiểm tra khách chưa đến. Toàn bộ dịch vụ trong lịch hẹn này sẽ được ghi nhận khách không đến. Giờ đã giữ được trả lại, thanh toán không tự động hoàn tiền.</p>
          {actionError && <p className="pc-notice" role="alert">{actionError}</p>}
          <div className="pc-form-actions"><button className="pc-button pc-button--line" disabled={busy} onClick={() => setNoShowVisit(null)}>Giữ lịch hẹn</button><button className="pc-button" disabled={busy} onClick={async () => { if (await act(noShowVisit, 'no-show')) setNoShowVisit(null); }}>{busy ? 'Đang cập nhật…' : 'Xác nhận khách không đến'}</button></div>
        </div>
      </Modal>}
      <Modal isOpen={lookupOpen} onClose={() => setLookupOpen(false)} title="Tra cứu khách hàng" size="lg" className="pc-light pc-dialog"><div className="pc-form"><form className="pc-form" onSubmit={findCustomer}><label className="pc-field">Tên chủ nuôi, số điện thoại hoặc tên thú cưng<input value={lookupText} onChange={event => setLookupText(event.target.value)} placeholder="Nhập thông tin cần tìm" required /></label><button className="pc-button" disabled={lookupBusy}>{lookupBusy ? 'Đang tìm…' : 'Tìm khách hàng'}</button></form>{lookupError && <p className="pc-notice" role="alert">{lookupError}</p>}{!lookupBusy && lookupText && !lookupError && !lookupRows.length && <p className="pc-muted">Chưa có kết quả. Nhập thông tin và nhấn tìm.</p>}{lookupRows.map(client => <article key={client.id} className="rounded-xl border border-slate-200 p-4"><strong>{client.fullName}</strong><p>{[client.phone, client.email].filter(Boolean).join(' · ')}</p><p className="pc-muted">Thú cưng: {client.pets || 'Chưa có hồ sơ'}</p></article>)}</div></Modal>
    </section>;
  }

  const activeVisit = visits.find(visit => visit.status === 'IN_PROGRESS');
  return <section className="pc-light pc-panel space-y-4">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <h2>Lịch dịch vụ được giao</h2>
      {reception && <button className="pc-button" onClick={() => setWalkIn(true)}>Tiếp đón khách vãng lai</button>}
    </div>
    <div className="flex flex-wrap items-end gap-3">
      {!pendingAssignments && <label className="pc-field">Ngày hẹn<input type="date" required value={date} disabled={busy}
        onChange={e => { if (e.target.value) { setDate(e.target.value); setFeedback(''); setActionError(''); } }} /></label>}
      <button className="pc-text-button" disabled={busy || loading} onClick={refresh}>Làm mới</button>
    </div>
    {feedback && <p role="status">{feedback}</p>}
    {(error || actionError) && <p className="pc-notice" role="alert">{error || actionError}</p>}
    {loading ? <p role="status">Đang tải lịch hẹn…</p> : !error && !visits.length &&
      <p className="pc-muted">{mine ? 'Bạn chưa được phân công dịch vụ nào trong ngày này.' : pendingAssignments ? 'Không có dịch vụ nào đang chờ phân công.' : 'Chưa có lịch hẹn trong ngày này.'}</p>}
    {visits.map(v => {
      const working = v.status === 'IN_PROGRESS';
      const done = v.status === 'COMPLETED';
      const status = done ? 'Đã hoàn tất' : working ? 'Đang thực hiện' : v.checkedInAt ? 'Đã đến · Chờ phục vụ' : v.staffName ? 'Chưa tiếp đón' : 'Chờ phân công';
      const careNotes = [...new Set([v.petNotes, v.bookingNotes, v.itemNotes].map(value => value?.trim()).filter(Boolean))];
      const due = Date.parse(v.startTime) <= Date.now();
      return <article key={v.itemId} className="rounded-xl border border-slate-200 p-4 flex flex-wrap items-center justify-between gap-3">
        <div><strong>{pendingAssignments && new Date(v.startTime).toLocaleDateString('vi-VN', { timeZone: zone }) + ' · '}{time.format(new Date(v.startTime))}{v.endTime && ` – ${time.format(new Date(v.endTime))}`} · {v.petName}</strong><p>{v.serviceName} · {v.customerName}</p>
          <p className="pc-muted">{v.staffName || ('Mong muốn: ' + (v.preferredStaffName || 'Để studio sắp xếp'))} · BK-{v.bookingId.slice(0, 8).toUpperCase()}</p>
          {careNotes.length > 0 && <div className="mt-2"><strong>Lưu ý chăm sóc</strong>{careNotes.map(note => <p key={note} className="whitespace-pre-wrap break-words">{note}</p>)}</div>}
          <PreviousCare visit={v} token={token} /></div>
        <div className="flex flex-wrap items-center gap-2"><span className="pc-status">{status}</span>
          {care && <button className="pc-text-button" disabled={busy} onClick={() => setDetailBookingId(v.bookingId)}>Chi tiết</button>}
          {/* Tác vụ của Lễ tân tiếp đón */}
          {reception && !v.staffName && !working && !done && (
            <button className="pc-button pc-button--small" disabled={busy} onClick={() => setAssignment(v)}>
              Phân công
            </button>
          )}

          {!reception && v.checkedInAt && !working && !done && (
            <button
              className="pc-button pc-button--small"
              disabled={busy || Boolean(activeVisit) || (!due && clinicDateOf(v.startTime) !== clinicDate())}
              onClick={() => act(v, 'start')}
            >
              {activeVisit ? 'Chờ hoàn tất dịch vụ đang làm' : due ? 'Bắt đầu dịch vụ' : 'Bắt đầu sớm'}
            </button>
          )}
          {(working || done) && (
            <button className={done ? 'pc-text-button' : 'pc-button pc-button--small'} disabled={busy}
              onClick={() => { setResultVisit(v); setNote(v.careResult || ''); setActionError(''); }}>
              {done ? 'Xem kết quả' : 'Ghi kết quả và hoàn tất'}
            </button>
          )}
        </div>
      </article>;
    })}
    {assignment && <AssignVisitDialog visit={assignment} token={token} onClose={() => setAssignment(null)}
      onSaved={message => { setAssignment(null); setActionError(''); setFeedback(message); refresh(); }} />}
    {walkIn && <WalkIn token={token} onClose={() => setWalkIn(false)} onSaved={() => {
      setWalkIn(false); setDate(clinicDate()); setFeedback('Đã tiếp đón khách tại quầy.'); setActionError(''); refresh();
    }} />}
    {care && detailBookingId && <StaffAppointmentDetail bookingId={detailBookingId} token={token} onClose={() => setDetailBookingId(null)} />}
    {resultVisit && <Modal isOpen onClose={busy ? undefined : () => setResultVisit(null)} title="Kết quả chăm sóc" className="pc-light pc-dialog">
      <form className="pc-form" onSubmit={async e => {
        e.preventDefault();
        if (await act(resultVisit, 'complete', { careResult: note.trim() })) setResultVisit(null);
      }}>
        <p><strong>{resultVisit.petName}</strong> · {resultVisit.serviceName}</p>
        {resultVisit.status === 'COMPLETED'
          ? <p className="whitespace-pre-wrap break-words">{resultVisit.careResult || 'Chưa có ghi chú cho dịch vụ này.'}</p>
          : <><label className="pc-field">Ghi chú cho chủ nuôi (tùy chọn)
              <textarea rows={4} maxLength={2000} value={note} onChange={e => setNote(e.target.value)}
                placeholder="Ghi công việc đã làm và lưu ý cho lần chăm sóc sau." /></label>
            {actionError && <p className="pc-notice" role="alert">{actionError}</p>}
            <div className="pc-form-actions"><button type="button" className="pc-button pc-button--line" disabled={busy} onClick={() => setResultVisit(null)}>Quay lại</button>
              <button className="pc-button" disabled={busy}>{busy ? 'Đang lưu…' : 'Hoàn tất dịch vụ'}</button></div></>}
      </form>
    </Modal>}
  </section>;
}
