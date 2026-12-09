import React, { useEffect, useState } from 'react';
import { Modal } from '../design-system/components';
import { clinicApi } from '../api/clinic';

function AddEmployee({ candidates, token, onCreated, onClose }) {
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  async function submit(event) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true); setError('');
    try {
      const profile = await clinicApi.createStaffProfile({
        userId: form.get('userId'), position: form.get('position').trim() || 'Nhân viên chăm sóc',
      }, token);
      onCreated(profile);
    } catch (err) { setError(err.message); }
    finally { setSaving(false); }
  }

  return <Modal isOpen onClose={saving ? undefined : onClose} title="Thêm hồ sơ nhân viên" className="pc-light pc-dialog">
    {candidates.length ? <form onSubmit={submit} className="pc-form">
      <label className="pc-field">Tài khoản nhân viên<select name="userId" defaultValue="" required>
        <option value="" disabled>Chọn tài khoản</option>
        {candidates.map(d => <option key={d.userId} value={d.userId}>{d.fullName} · {d.email}</option>)}
      </select></label>
      <label className="pc-field">Chức danh<input name="position" maxLength={100} placeholder="Nhân viên chăm sóc" /></label>
      {error && <p role="alert" className="pc-notice">{error}</p>}
      <div className="pc-form-actions">
        <button type="button" className="pc-button pc-button--line" disabled={saving} onClick={onClose}>Đóng</button>
        <button className="pc-button" disabled={saving}>{saving ? 'Đang lưu…' : 'Tạo hồ sơ'}</button>
      </div>
    </form> : <p>Chưa có tài khoản nhân viên nào chờ tạo hồ sơ. Tài khoản cần có vai trò Lễ tân hoặc Nhân viên chăm sóc.</p>}
  </Modal>;
}

function StaffSkills({ person, token, onClose }) {
  const [services, setServices] = useState([]);
  const [skills, setSkills] = useState([]);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => {
    let active = true;
    Promise.all([clinicApi.listAllServices(token), clinicApi.staffSkills(person.staffId, token)])
      .then(([catalog, data]) => { if (active) { setServices(catalog); setSkills(data.skills); } })
      .catch(err => { if (active) setError(err.message); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [person.staffId, token]);
  async function toggle(serviceId, skill) {
    setSaving(true); setError('');
    try {
      if (skill) {
        await clinicApi.removeStaffSkill(person.staffId, skill.id, token);
        setSkills(rows => rows.filter(row => row.id !== skill.id));
      } else {
        const updated = await clinicApi.addStaffSkill(person.staffId, serviceId, token);
        setSkills(updated.skills);
      }
    } catch (err) { setError(err.message); }
    finally { setSaving(false); }
  }
  return <Modal isOpen onClose={saving ? undefined : onClose} title={'Dịch vụ phụ trách · ' + person.fullName} className="pc-light pc-dialog">
    {error && <p role="alert" className="pc-notice">{error}</p>}
    {loading ? <p role="status">Đang tải danh mục…</p> : person.veterinarian
      ? <p>Vai trò Nhân viên chăm sóc hiện có thể nhận tất cả dịch vụ trong ca làm việc.</p>
      : <fieldset disabled={saving} className="space-y-3"><legend>Chọn dịch vụ nhân viên có thể thực hiện</legend>
        {services.filter(service => !service.requiresVeterinarian).map(service => {
          const skill = skills.find(item => item.serviceId === service.id);
          return <label key={service.id} className="flex items-center gap-2"><input type="checkbox" checked={Boolean(skill)}
            onChange={() => toggle(service.id, skill)} />{service.name}</label>;
        })}
      </fieldset>}
  </Modal>;
}

export default function DoctorRoster({ token, onProfileCreated }) {
  const [team, setTeam] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [selected, setSelected] = useState(null);
  const [adding, setAdding] = useState(false);
  const [reload, setReload] = useState(0);
  useEffect(() => {
    let active = true;
    setLoading(true); setError('');
    clinicApi.staffRoster(token)
      .then(rows => { if (active) setTeam(rows); })
      .catch(err => { if (active) setError(err.message); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [token, reload]);

  const profiles = team.filter(d => d.staffId);
  const candidates = team.filter(d => !d.staffId && d.accountStatus === 'ACTIVE');
  return <section className="pc-light pc-panel space-y-3" aria-label="Đội ngũ nhân viên">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <h2>Đội ngũ nhân viên</h2><button className="pc-button" disabled={loading || Boolean(error)} onClick={() => setAdding(true)}>Thêm hồ sơ nhân viên</button>
    </div>

    {notice && <p role="status" className="pc-muted">{notice}</p>}
    {error ? <p role="alert" className="pc-notice">{error} <button className="pc-text-button" onClick={() => setReload(n => n + 1)}>Tải lại</button></p>
      : loading ? <p role="status">Đang tải đội ngũ…</p> : !profiles.length ? <p>Chưa có hồ sơ nhân viên.</p> :
        <ul className="divide-y divide-slate-100">{profiles.map(d => <li key={d.staffId} className="flex flex-wrap items-center justify-between gap-3 py-3">
          <div className="min-w-0"><strong>{d.fullName}</strong><p className="pc-muted break-all">{d.email}</p>
            <p className="text-sm">{d.position}</p></div>
          {d.staffActive && d.accountStatus === 'ACTIVE' && <button className="pc-button pc-button--line" onClick={() => setSelected(d)}>Dịch vụ phụ trách</button>}
          {(!d.staffActive || d.accountStatus !== 'ACTIVE') && <span className="pc-muted">Ngừng hoạt động</span>}
        </li>)}</ul>}
    {selected && <StaffSkills person={selected} token={token} onClose={() => setSelected(null)} />}
    {adding && <AddEmployee candidates={candidates} token={token} onClose={() => setAdding(false)}
      onCreated={profile => {
        const doctor = candidates.find(d => d.userId === profile.userId);
        setAdding(false); setNotice('Đã tạo hồ sơ cho ' + doctor.fullName + '.');
        setReload(n => n + 1); onProfileCreated();
      }} />}
  </section>;
}
