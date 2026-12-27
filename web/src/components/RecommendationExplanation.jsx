import React, { useEffect, useState } from 'react';
import { ChevronDown, ChevronUp, Clock3, Wallet, CheckCircle2 } from 'lucide-react';
import { clinicApi } from '../api/clinic';
import { Modal } from '../design-system/components';
import { criteria, matchesOffer, planTracking } from './recommendation';

const number = new Intl.NumberFormat('vi-VN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const money = value => Math.abs(value).toLocaleString('vi-VN') + ' ₫';
const points = value => (value > 0 ? '+' : '') + number.format(value);
const scoreNote = 'Điểm dùng để xếp hạng gợi ý, không phải xác suất hài lòng. Các giá trị hiển thị được làm tròn riêng.';
const labels = [['needs', 'Đáp ứng nhu cầu'], ...criteria];
const byId = (data, id) => data.options.find(plan => plan.optionId === id);

function Difference({ data, pair }) {
  const { priceDelta, minutesDelta, higherId, lowerId, reason } = pair;
  const higher = byId(data, higherId);
  const lower = byId(data, lowerId);
  const cost = priceDelta === 0 ? 'cùng giá' : (priceDelta < 0 ? 'rẻ hơn ' : 'đắt hơn ') + money(priceDelta);
  const time = minutesDelta === 0 ? 'cùng thời lượng' :
    (minutesDelta < 0 ? 'nhanh hơn ' : 'lâu hơn ') + Math.abs(minutesDelta) + ' phút';
  return <div className="pc-difference">
    <p><strong>{higher.name}</strong> {time} {priceDelta * minutesDelta < 0 ? 'nhưng' : 'và'} {cost} so với {lower.name}.</p>
    {reason && <p>{reason}</p>}
  </div>;
}

function Details({ plan, weights }) {
  const [open, setOpen] = useState(false);
  const Chevron = open ? ChevronUp : ChevronDown;
  if (!labels.every(([key]) => Number.isFinite(plan.contributions?.[key]))) return null;
  return <div className="pc-evaluation">
    <button type="button" className="pc-text-button" aria-expanded={open} onClick={() => setOpen(!open)}>
      Xem cách PetCare đánh giá <Chevron size={16} aria-hidden="true" />
    </button>
    {open && <>
      <div className="pc-score-total">Điểm phù hợp <b>{number.format(plan.score)} / 100</b></div>
      {labels.map(([key, label]) => <div className="pc-score" key={key}>
        <span>{label}</span>
        <div aria-hidden="true"><i style={{ width: plan.contributions[key] + '%' }} /></div>
        <b>{number.format(plan.contributions[key])}</b>
      </div>)}
      {weights && criteria.every(([key]) => Number.isFinite(Number(weights[key]))) &&
        <p>Mức ảnh hưởng của từng tiêu chí là {criteria.map(([key, label]) =>
        label.toLowerCase() + ' ' + Number(weights[key]).toLocaleString('vi-VN', { style: 'percent', maximumFractionDigits: 2 })
      ).join(', ')}.</p>}
      <p className="pc-score-note">{scoreNote}</p>
    </>}
  </div>;
}

function PointDifference({ pair }) {
  return <div className="pc-point-diff">
    {criteria.map(([key, label]) => pair[key + 'Points'] != null &&
      <span key={key}>{label} <b>{points(pair[key + 'Points'])}</b></span>)}
    <span>Tổng điểm hiển thị <b>{points(pair.scoreDelta)}</b></span>
  </div>;
}

function Why({ data, plan }) {
  const other = data.options.find(o => o !== plan);
  const pair = data.comparisons.find(p => [p.higherId, p.lowerId].includes(plan.optionId) &&
    [p.higherId, p.lowerId].includes(other?.optionId));
  return <>
    <h3>{plan.name}</h3>
    <div className="pc-plan-facts">
      <Wallet size={17} />{money(plan.totalPrice)} <Clock3 size={17} />{plan.durationMinutes} phút
    </div>
    <p>{data.basis}</p>
    {!!data.needs.length && <div>
      <strong className="pc-met"><CheckCircle2 size={16} />Đáp ứng {data.needs.length}/{data.needs.length} nhu cầu</strong>
      <p>{data.needs.join(', ')}</p>
    </div>}
    {!!plan.extras.length && <p><strong>Dịch vụ bổ sung</strong><br />{plan.extras.join(', ')}</p>}
    <div>
      {Number.isFinite(plan.budgetLeft) && Number.isFinite(data.budget) &&
        <p>Còn {money(plan.budgetLeft)} trong ngân sách {money(data.budget)}.</p>}
      {Number.isFinite(plan.minutesLeft) && Number.isFinite(data.maxDurationMinutes) &&
        <p>Còn {plan.minutesLeft} phút so với giới hạn {data.maxDurationMinutes} phút của lượt gợi ý.</p>}
    </div>
    {pair && <Difference data={data} pair={pair} />}
    <Details plan={plan} weights={data.weights} />
  </>;
}

function Comparison({ data, onChoose }) {
  const [index, setIndex] = useState(0);
  const pair = data.comparisons[index];
  const plans = [byId(data, pair.higherId), byId(data, pair.lowerId)];
  const [open, setOpen] = useState(false);
  const Chevron = open ? ChevronUp : ChevronDown;
  const rows = [
    ['Chi phí', p => money(p.totalPrice)],
    ['Thời lượng', p => p.durationMinutes + ' phút'],
    ['Thành phần', p => p.components.join(', ') || 'Chưa có chi tiết'],
    ['Bổ sung', p => p.extras.join(', ') || 'Không có'],
    ['Điểm phù hợp', p => number.format(p.score) + ' / 100'],
  ];
  return <>
    {data.comparisons.length > 1 && <label className="pc-pair">Cặp so sánh
      <select value={index} onChange={e => setIndex(Number(e.target.value))}>
        {data.comparisons.map(({ higherId, lowerId }, i) =>
          <option key={i} value={i}>Hạng {byId(data, higherId).rank} và {byId(data, lowerId).rank}</option>)}
      </select>
    </label>}
    {!!data.needs.length && <p><strong>Cả hai đáp ứng {data.needs.length}/{data.needs.length} nhu cầu</strong><br />
      {data.needs.join(', ')}</p>}
    <table className="pc-compare">
      <thead><tr><td />{plans.map(plan => <th scope="col" key={plan.optionId}>
        <span>Hạng {plan.rank}</span>{plan.name}
      </th>)}</tr></thead>
      <tbody>{rows.map(([label, render]) => <tr key={label}>
        <th scope="row">{label}</th>{plans.map(plan => <td key={plan.optionId}>{render(plan)}</td>)}
      </tr>)}</tbody>
    </table>
    <Difference data={data} pair={pair} />
    <div className="pc-evaluation">
      <button type="button" className="pc-text-button" aria-expanded={open} onClick={() => setOpen(!open)}>
        Chênh lệch điểm theo tiêu chí <Chevron size={16} aria-hidden="true" />
      </button>
      {open && <>
        <p>Điểm của {plans[0].name} trừ điểm của {plans[1].name}</p>
        <PointDifference pair={pair} />
      </>}
      <p className="pc-score-note">{scoreNote}</p>
    </div>
    <div className="pc-compare-actions">
      {plans.map(plan => <button key={plan.optionId} type="button" className="pc-button pc-button--line"
        onClick={() => onChoose(plan)}>Chọn hạng {plan.rank}</button>)}
    </div>
  </>;
}

export default function RecommendationExplanation({ token, inspection, choices, onClose, onPlan }) {
  const { recommendationId, optionId } = inspection;
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState(null);
  useEffect(() => {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 12000);
    let active = true;
    // StrictMode can cancel its probe mount before any HTTP request leaves the page.
    queueMicrotask(async () => {
      if (!active) return;
      try {
        const data = await clinicApi.recommendationExplanation(token, recommendationId, controller.signal);
        if (active) setResult({ data });
      } catch {
        if (active) setResult({ failed: true });
      } finally { clearTimeout(timeout); }
    });
    return () => { active = false; clearTimeout(timeout); controller.abort(); };
  }, [token, recommendationId, attempt]);

  const data = result?.data;
  const valid = matchesOffer(data, recommendationId, choices);
  function choose(plan) {
    const choice = choices.find(c => c.optionId === plan.optionId);
    const tracking = choice && planTracking(choice, choices);
    if (!tracking?.optionId) return;
    onClose();
    onPlan(choice, tracking);
  }
  return <Modal open onClose={onClose} title={optionId ? 'Vì sao được gợi ý?' : 'So sánh phương án'}
    className="pc-light pc-work pc-work-dialog pc-workspace-dialog pc-explanation">
    <div className="pc-explanation-body">
      {!result ? <p role="status">Đang tải thông tin gợi ý…</p> :
        result.failed ? <div role="alert">
          <p>Chưa tải được thông tin. Bạn có thể thử lại hoặc đóng để tiếp tục đặt lịch.</p>
          <button className="pc-text-button" type="button" onClick={() => { setResult(null); setAttempt(n => n + 1); }}>Thử lại</button>
        </div> :
        !valid || !(optionId ? byId(data, optionId) : data.comparisons.length) ?
          <p role="status">Chưa đủ thông tin cho lần gợi ý này.</p> :
          optionId ? <Why data={data} plan={byId(data, optionId)} /> : <Comparison data={data} onChoose={choose} />}
    </div>
  </Modal>;
}
