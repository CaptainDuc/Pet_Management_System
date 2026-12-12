import React, { useEffect, useRef, useState } from 'react';
import { ArrowRight, Clock3, RefreshCw } from 'lucide-react';
import { clinicApi } from '../api/clinic';
import { formatMoney } from './BookingWizard';
import './serviceRecommendations.css';

export default function ServiceRecommendations({ pets, token, onBook, onAddPet }) {
  const [petId, setPetId] = useState(pets[0]?.id || '');
  const [options, setOptions] = useState([]);
  const [needs, setNeeds] = useState([]);
  const [budget, setBudget] = useState('');
  const [minutes, setMinutes] = useState('210');
  const [loadingOptions, setLoadingOptions] = useState(true);
  const [optionsError, setOptionsError] = useState('');
  const [retry, setRetry] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [result, setResult] = useState(null);
  const requestId = useRef(0);
  const resultHeading = useRef(null);
  const selectedPetId = pets.some(pet => pet.id === petId) ? petId : pets[0]?.id || '';
  const hasPets = pets.length > 0;

  useEffect(() => {
    if (!hasPets) return;
    let active = true;
    setLoadingOptions(true); setOptionsError('');
    clinicApi.recommendationOptions(token).then(items => {
      if (!active) return;
      setOptions(items); setNeeds(current => current.filter(id => items.some(item => item.id === id)));
    }).catch(err => { if (active) setOptionsError(err.message); })
      .finally(() => { if (active) setLoadingOptions(false); });
    return () => { active = false; };
  }, [token, retry, hasPets]);

  useEffect(() => {
    requestId.current += 1;
    setResult(null); setError(''); setBusy(false);
    return () => { requestId.current += 1; };
  }, [selectedPetId, needs, budget, minutes, token]);

  useEffect(() => {
    if (!result) return;
    resultHeading.current?.focus({ preventScroll: true });
    resultHeading.current?.scrollIntoView({ block: 'start' });
  }, [result]);

  async function recommend(event) {
    event.preventDefault();
    if (busy || !selectedPetId || !needs.length) return;
    const id = ++requestId.current;
    setBusy(true); setError(''); setResult(null);
    try {
      const response = await clinicApi.recommendServices(token, {
        petId: selectedPetId, serviceIds: needs,
        budget: budget === '' ? null : Number(budget), maxDurationMinutes: Number(minutes),
      });
      if (id === requestId.current) setResult(response);
    } catch (err) { if (id === requestId.current) setError(err.message); }
    finally { if (id === requestId.current) setBusy(false); }
  }

  return <section className="pc-panel pc-recommendations" aria-labelledby="recommendations-title">
    <h2 id="recommendations-title">Tìm dịch vụ cho bé</h2>
    <p className="pc-muted">Chọn nhu cầu để so sánh dịch vụ lẻ và combo theo giá, thời gian và lịch sử chăm sóc của bé.</p>
    {!hasPets ? <div className="pc-recommendation-start"><p>Thêm hồ sơ thú cưng để nhận gợi ý và tiếp tục đặt lịch.</p>
      <button type="button" className="pc-button pc-button--soft" onClick={onAddPet}>Thêm thú cưng<ArrowRight size={16} /></button></div>
      : <>
        {optionsError ? <div className="pc-notice" role="alert"><span>{optionsError}</span>
          <button type="button" className="pc-text-button" onClick={() => setRetry(value => value + 1)}><RefreshCw size={16} />Tải lại nhu cầu</button></div>
          : loadingOptions ? <p className="pc-muted" role="status">Đang tải nhu cầu chăm sóc...</p>
            : !options.length ? <p className="pc-muted">Chưa có dịch vụ lẻ đang nhận đặt để tạo gợi ý.</p>
              : <form onSubmit={recommend} aria-busy={busy}>
                <fieldset disabled={busy} className="pc-recommendation-fields">
                  <legend className="sr-only">Nhu cầu chăm sóc</legend>
                  <div className="pc-recommendation-controls">
                    <label className="pc-field" htmlFor="recommendation-pet">Thú cưng
                      <select id="recommendation-pet" value={selectedPetId} onChange={event => setPetId(event.target.value)}>
                        {pets.map(pet => <option value={pet.id} key={pet.id}>{pet.name}</option>)}
                      </select>
                    </label>
                    <label className="pc-field" htmlFor="recommendation-budget">Ngân sách tối đa (đ)
                      <input id="recommendation-budget" type="number" min="0" max="1000000000" step="1" inputMode="numeric"
                        placeholder="Không giới hạn" value={budget} onChange={event => setBudget(event.target.value)} />
                    </label>
                    <label className="pc-field" htmlFor="recommendation-duration">Thời gian tối đa
                      <select id="recommendation-duration" value={minutes} onChange={event => setMinutes(event.target.value)}>
                        {[30, 45, 60, 90, 120, 180, 210].map(value => <option value={value} key={value}>{value} phút</option>)}
                      </select>
                    </label>
                  </div>
                  <fieldset id="recommendation-needs" className="pc-recommendation-fields">
                    <legend>Bạn muốn chăm sóc gì cho bé? <span className="pc-muted">Chọn tối đa 6 nhu cầu</span></legend>
                    <div className="pc-recommendation-needs">
                      {options.map(item => <label key={item.id} className="pc-recommendation-need">
                        <input type="checkbox" value={item.id} checked={needs.includes(item.id)}
                          disabled={!needs.includes(item.id) && needs.length >= 6}
                          onChange={event => setNeeds(current => event.target.checked ? [...current, item.id] : current.filter(id => id !== item.id))} />
                        <span><strong>{item.name}</strong><small>{formatMoney(item.price)} · {item.durationMinutes} phút khi đặt lẻ</small></span>
                      </label>)}
                    </div>
                  </fieldset>
                  <div className="pc-recommendation-submit">
                    <p className="pc-muted">Giá niêm yết chưa trừ ưu đãi. Bạn sẽ chọn giờ trống ở bước đặt lịch.</p>
                    <button type="submit" className="pc-button" disabled={!needs.length || busy}>
                      {busy ? 'Đang so sánh...' : 'Xem gợi ý'}{!busy && <ArrowRight size={16} />}
                    </button>
                  </div>
                </fieldset>
              </form>}
        {error && <div role="alert" className="pc-notice"><span>{error} Bạn có thể bấm Xem gợi ý để thử lại.</span>
          <button type="button" className="pc-text-button" onClick={() => setRetry(value => value + 1)}><RefreshCw size={16} />Tải lại nhu cầu</button></div>}
        {busy && <p role="status" className="pc-muted">Đang tìm các phương án đáp ứng đủ nhu cầu...</p>}
        {result && <div className="pc-recommendation-results" aria-live="polite" aria-atomic="true">
          <h3 ref={resultHeading} tabIndex={-1}>{result.recommendations.length ? `Gợi ý cho ${result.petName}` : 'Chưa có phương án phù hợp'}</h3>
          <p className="pc-muted">{result.message}</p>
          {result.recommendations.map((option, index) => <article className="pc-recommendation-result" key={option.serviceIds.join(',')}>
            <div className="pc-recommendation-detail">
              <h4>{option.items.map(item => item.name).join(' + ')}</h4>
              <p className="pc-recommendation-duration"><Clock3 size={16} aria-hidden="true" />{option.durationMinutes} phút</p>
              <ul>{option.reasons.map(reason => <li key={reason}>{reason}</li>)}</ul>
              {option.extraServices.length > 0 && <p className="pc-muted">Combo có thêm: {option.extraServices.join(', ')}.</p>}
            </div>
            <div className="pc-recommendation-action">
              <strong>{formatMoney(option.totalPrice)}</strong>
              <button type="button" className={`pc-button${index ? ' pc-button--line' : ''}`}
                aria-label={`Chọn ${option.items.map(item => item.name).join(' và ')} để đặt lịch`}
                onClick={() => onBook(result.petId, { serviceIds: option.serviceIds, budget: budget === '' ? null : Number(budget) })}>Chọn và đặt lịch<ArrowRight size={16} /></button>
            </div>
          </article>)}
        </div>}
      </>}
  </section>;
}
