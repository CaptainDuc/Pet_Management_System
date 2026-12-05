import React, { useEffect, useState } from 'react';
import { clinicApi } from '../api/clinic';
import { localDate } from './BookingWizard';
import RescheduleDialog from './RescheduleDialog';

export default function ShiftManager({ token, rosterVersion }) {
  const [date, setDate] = useState(localDate());
  const [staff, setStaff] = useState([]);
  const [shifts, setShifts] = useState([]);
  const [expanded, setExpanded] = useState('');
  const [appointments, setAppointments] = useState(null);
  const [move, setMove] = useState(null);
  const [reload, setReload] = useState(0);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [detailsError, setDetailsError] = useState('');
  const [notice, setNotice] = useState('');
  const [creating, setCreating] = useState(false);
  const [editing, setEditing] = useState(null);
  const [closing, setClosing] = useState('');
  const [staffFilter, setStaffFilter] = useState('');

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError('');
    setShifts([]);
    Promise.all([clinicApi.shiftStaff(token), clinicApi.shifts(date, date, token)])
      .then(([team, rows]) => { if (active) { setStaff(team); setShifts(rows); } })
      .catch(err => { if (active) setError(err.message); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [date, token, reload, rosterVersion]);

  useEffect(() => {
    let active = true;
    setAppointments(null);
    setDetailsError('');
    if (expanded) clinicApi.shiftBookings(expanded, token)
      .then(rows => { if (active) setAppointments(rows); })
      .catch(err => { if (active) setDetailsError(err.message); });
    return () => { active = false; };
  }, [expanded, token, reload]);

  async function create(event) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setBusy(true);
    setError('');
    setNotice('');
    try {
      const hours = { startTime: form.get('start'), endTime: form.get('end'), slotDurationMinutes: Number(form.get('duration')) };
      if (editing) await clinicApi.updateShift(editing.id, hours, token);
      else await clinicApi.createShift({ staffId: form.get('staff'), workDate: date, ...hours }, token);
      setCreating(false); setEditing(null); setNotice(editing ? 'Đã cập nhật giờ làm và các khung giờ trống.' : 'Đã tạo ca làm việc.'); setReload(n => n + 1);
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  }

  async function toggle(shift) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await clinicApi.setShiftAvailability(shift.id, !shift.isAvailable, token);
      setClosing(''); setExpanded(shift.id); setReload(n => n + 1);
      setNotice(shift.isAvailable ? 'Đã ngừng nhận lịch mới. Kiểm tra các lịch đã đặt trong ca bên dưới.' : 'Ca đã mở nhận lịch.');
    } catch (err) { setError(err.message); }
    finally { setBusy(false); }
  }

  const freeStaff = staff.filter(person => person.active && !shifts.some(s => s.staffId === person.id));
  const visibleShifts = shifts.filter(shift => !staffFilter || shift.staffId === staffFilter);
  function changeDate(next) {
    if (!next) return;
    setDate(next); setExpanded(''); setClosing(''); setCreating(false); setEditing(null); setNotice('');
  }
  function shiftDate(days) {
    changeDate(new Date(Date.parse(`${date}T12:00:00Z`) + days * 86400000).toISOString().slice(0, 10));
  }
  const time = value => new Date(value).toLocaleTimeString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit' });
  return <section className="pc-light pc-panel space-y-4">
    <div><h2 className="text-xl font-bold">Ca làm việc</h2>
      <p className="pc-muted">Sắp xếp giờ làm và kiểm tra lịch hẹn trước khi cho nhân viên nghỉ ca.</p></div>
    <div className="flex flex-wrap items-end gap-3">
      <label className="pc-field">Ngày làm việc<input type="date" required value={date} disabled={busy}
        onChange={e => changeDate(e.target.value)} /></label>
      <div className="flex flex-wrap gap-2" role="group" aria-label="Chuyển ngày làm việc">
        <button type="button" className="pc-button pc-button--line" disabled={busy} onClick={() => shiftDate(-1)}>Ngày trước</button>
        <button type="button" className="pc-button pc-button--line" disabled={busy || date === localDate()} onClick={() => changeDate(localDate())}>Hôm nay</button>
        <button type="button" className="pc-button pc-button--line" disabled={busy} onClick={() => shiftDate(1)}>Ngày sau</button>
      </div>
      <label className="pc-field">Nhân viên<select value={staffFilter} disabled={busy || loading} onChange={e => { setStaffFilter(e.target.value); setExpanded(''); setClosing(''); }}>
        <option value="">Tất cả nhân viên</option>
        {staff.map(person => <option key={person.id} value={person.id}>{person.fullName}{person.active ? '' : ' (Ngừng hoạt động)'}</option>)}
      </select></label>
      <button type="button" className="pc-button pc-button--soft" disabled={busy || loading || date < localDate()}
        onClick={() => { setCreating(!creating); setEditing(null); setClosing(''); setError(''); }}>{creating ? 'Đóng biểu mẫu' : 'Thêm ca làm'}</button>
    </div>
    {!loading && !error && <p className="pc-muted">{visibleShifts.length} ca trong ngày · {visibleShifts.filter(s => s.isAvailable).length} ca nhận lịch</p>}
    {notice && <p role="status" className="pc-muted">{notice}</p>}
    {error && <div role="alert" className="pc-notice">{error} <button className="pc-text-button" onClick={() => setReload(n => n + 1)}>Tải lại</button></div>}
    {(creating || editing) && (editing || freeStaff.length ? <form key={editing?.id || 'new'} className="pc-form" onSubmit={create}>
      <h3 className="font-bold">{editing ? `Chỉnh giờ ca · ${staff.find(person => person.id === editing.staffId)?.fullName || 'Nhân viên'}` : 'Thêm ca làm việc'}</h3>
      <fieldset disabled={busy} className="space-y-3">
      {!editing && <label className="pc-field">Nhân viên<select name="staff" required defaultValue="">
        <option disabled value="">Chọn nhân viên</option>
        {freeStaff.map(person => <option key={person.id} value={person.id}>{person.fullName}</option>)}
      </select></label>}
      <div className="flex flex-wrap gap-3">
        <label className="pc-field">Bắt đầu<input type="time" name="start" required autoFocus={Boolean(editing)} defaultValue={editing?.startTime.slice(0, 5) || '08:00'} /></label>
        <label className="pc-field">Kết thúc<input type="time" name="end" required defaultValue={editing?.endTime.slice(0, 5) || '16:30'} /></label>
        <label className="pc-field">Mỗi khung giờ (phút)<input type="number" name="duration" min="5" max="480" step="1" required defaultValue="30" /></label>
      </div>
      <p className="pc-muted">{editing ? 'Chỉ sửa được ca chưa có lịch hẹn và chưa chấm công. ' : ''}Thời lượng ca cần chia hết cho mỗi khung giờ. Thời gian tính theo giờ Việt Nam.</p>
      <div className="flex flex-wrap gap-3"><button disabled={busy} className="pc-button">{busy ? 'Đang lưu…' : 'Lưu ca làm'}</button>
        <button type="button" className="pc-button pc-button--line" onClick={() => { setCreating(false); setEditing(null); }}>Hủy chỉnh sửa</button></div>
      </fieldset>
    </form> : <p>Không còn nhân viên có thể tạo ca trong ngày này.</p>)}
    {loading ? <p role="status">Đang tải ca làm…</p> : !visibleShifts.length && !error && <div className="rounded-xl border border-dashed border-slate-200 p-5"><p>Chưa có ca làm việc{staffFilter ? ' cho nhân viên này' : ''} trong ngày đã chọn.</p><p className="pc-muted">Chọn ngày khác hoặc thêm ca để mở giờ đặt lịch.</p></div>}
    {!loading && !error && visibleShifts.map(shift => <article key={shift.id} className="border-b border-slate-200 py-4 space-y-3">
      <div className="flex flex-wrap justify-between items-center gap-3">
        <div className="min-w-0"><strong>{staff.find(person => person.id === shift.staffId)?.fullName || 'Nhân viên'}</strong>
          <p>{shift.startTime.slice(0, 5)} – {shift.endTime.slice(0, 5)} · {shift.isAvailable ? 'Đang nhận lịch' : 'Đã ngừng nhận lịch'}</p></div>
        <div className="flex flex-wrap gap-3">
          <button className="pc-text-button" aria-expanded={expanded === shift.id} disabled={busy}
            onClick={() => { setExpanded(expanded === shift.id ? '' : shift.id); setClosing(''); }}>Lịch đã đặt</button>
          {date >= localDate() && <button className="pc-button pc-button--line pc-button--small" disabled={busy}
            onClick={() => { setEditing(shift); setCreating(false); setClosing(''); setError(''); }}>Chỉnh giờ ca</button>}
          {date >= localDate() && <button className="pc-button pc-button--line pc-button--small" disabled={busy}
            onClick={() => { if (shift.isAvailable) { setClosing(shift.id); setExpanded(shift.id); setEditing(null); setCreating(false); } else toggle(shift); }}>{shift.isAvailable ? 'Ngừng nhận lịch' : 'Mở lại ca'}</button>}
        </div>
      </div>
      {expanded === shift.id && <div>
        {detailsError ? <p role="alert">{detailsError} <button className="pc-text-button" disabled={busy} onClick={() => setReload(n => n + 1)}>Thử tải lại lịch hẹn</button></p> : !appointments ? <p role="status">Đang tải lịch hẹn…</p> :
          !appointments.length ? <p className="pc-muted">Ca này không có lịch đang chờ hoặc đã xác nhận.</p> :
          appointments.map(b => {
            const inShift = b.items.filter(i => i.scheduleId === shift.id);
            return <div key={b.id} className="flex flex-wrap items-center justify-between gap-2 py-2 border-t border-slate-100">
              <span>BK-{b.id.slice(0, 8).toUpperCase()} · {inShift.map(i => i.serviceName + ' ' + time(i.startTime)).join(', ')}</span>
              {inShift.some(i => new Date(i.startTime) > new Date()) && <button className="pc-text-button"
                onClick={() => setMove({ ...b, items: inShift })}>Đổi lịch hẹn</button>}
            </div>;
          })}
        {closing === shift.id && <div className="pc-notice space-y-3">
          <p>Ngừng nhận lịch mới cho ca này? Các lịch đã đặt vẫn được giữ nguyên. Hãy chuyển lịch hẹn còn chờ nếu nhân viên nghỉ ca.</p>
          <div className="flex flex-wrap gap-3"><button className="pc-button" disabled={busy || !appointments || Boolean(detailsError)} onClick={() => toggle(shift)}>{busy ? 'Đang cập nhật…' : 'Xác nhận ngừng nhận lịch'}</button>
            <button className="pc-button pc-button--line" disabled={busy} onClick={() => setClosing('')}>Giữ ca làm</button></div>
        </div>}
      </div>}
    </article>)}
    {move && <RescheduleDialog booking={move} token={token} onClose={() => setMove(null)}
      onSaved={() => { setMove(null); setNotice('Đã chuyển lịch hẹn.'); setReload(n => n + 1); }} />}
  </section>;
}
