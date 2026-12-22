import React, { useEffect, useRef, useState } from 'react';
import { clinicApi } from '../api/clinic';
import { Modal } from '../design-system/components';
import { criteria } from './recommendation';
import { mergeProfile, percent, preferenceChange, profileError, profileSummary, resetNotice } from './preferenceView';

export default function PetPreferences({ pet, token, onClose }) {
  const [profile, setProfile] = useState(null);
  const [busy, setBusy] = useState(true);
  const [confirm, setConfirm] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const current = useRef(null);

  async function load(action, more = false) {
    if (current.current) return;
    const controller = new AbortController();
    current.current = controller;
    const timer = setTimeout(() => controller.abort(), 12000);
    setBusy(true);
    setError('');
    setNotice('');
    setConfirm(false);
    try {
      const page = action
        ? await clinicApi.updatePetPreferences(token, pet.id,
          { action, version: profile.version, feedbackCount: profile.feedbackCount }, controller.signal)
        : await clinicApi.petPreferences(token, pet.id, more ? profile.nextBefore : null, controller.signal);
      if (current.current !== controller) return;
      setProfile(mergeProfile(pet.id, page, more ? profile : null));
      if (action) setNotice(action === 'RESET' ? 'Đã đặt lại sở thích.' : 'Đã lưu thay đổi.');
    } catch (err) {
      if (current.current === controller) setError(profileError(err));
    } finally {
      clearTimeout(timer);
      if (current.current === controller) { current.current = null; setBusy(false); }
    }
  }
  useEffect(() => {
    load();
    return () => { current.current?.abort(); current.current = null; };
  }, [pet.id, token]);

  return <Modal open title={'Sở thích của ' + pet.name} onClose={onClose}
    className="pc-light pc-work pc-work-dialog pc-workspace-dialog pc-preferences">
    <div className="pc-pref-body" aria-busy={busy}>
      {error && <div role="alert"><p>{error}</p>
        <button type="button" className="pc-text-button" onClick={() => load()}>Tải lại</button></div>}
      {busy && <p role="status">Đang cập nhật sở thích…</p>}
      {notice && <p role="status">{notice}</p>}
      {profile && !error && <>
        <p>{profileSummary(profile)}</p>
        <div className="pc-pref-weights">
          {criteria.map(([key, label]) => <div key={key}>
            <span>{label}</span><b>{percent(profile.weights[key])}</b>
            <div aria-hidden="true"><i style={{ width: profile.weights[key] + '%' }} /></div>
          </div>)}
        </div>
        <p className="pc-pref-note">Các tỷ lệ thể hiện mức ảnh hưởng khi so sánh dịch vụ, làm tròn riêng từng tiêu chí.</p>
        {confirm ? <div className="pc-pref-confirm">
          <strong>Đặt lại sở thích của {pet.name}?</strong><p>{resetNotice}</p>
          <div className="pc-pref-actions">
            <button type="button" autoFocus className="pc-button pc-button--line" onClick={() => setConfirm(false)}>Giữ sở thích</button>
            <button type="button" className="pc-button" onClick={() => load('RESET')}>Xác nhận đặt lại</button>
          </div>
        </div> : <div className="pc-pref-actions">
          <button type="button" className="pc-button pc-button--small" disabled={busy || !profile.available}
            onClick={() => load(profile.paused ? 'RESUME' : 'PAUSE')}>
            {profile.paused ? 'Tiếp tục cá nhân hóa' : 'Tạm dừng cá nhân hóa'}
          </button>
          <button type="button" className="pc-text-button" disabled={busy || profile.feedbackCount === profile.resetRevision}
            onClick={() => setConfirm(true)}>Đặt lại sở thích</button>
        </div>}
        <section>
          <h3>Lịch sử phản hồi</h3>
          {!profile.history.length && <p>Chưa có phản hồi nào cho bé.</p>}
          {profile.history.map(entry => {
            const { date, reasons, changes } = preferenceChange(entry);
            return <React.Fragment key={entry.revision}>
              {entry.revision === profile.resetRevision && <p className="pc-pref-note">Các phản hồi bên dưới có trước lần đặt lại gần nhất.</p>}
              <details><summary>{reasons} <time dateTime={entry.createdAt}>{date}</time></summary>
                {changes.map(line => <p key={line}>{line}</p>)}</details>
            </React.Fragment>;
          })}
          {profile.nextBefore && <button type="button" disabled={busy} className="pc-text-button"
            onClick={() => load(null, true)}>Xem thêm phản hồi</button>}
        </section>
      </>}
    </div>
  </Modal>;
}
