import React, { useEffect, useRef, useState } from 'react';
import { Modal } from '../design-system/components';
import { clinicApi } from '../api/clinic';
import cases from './studyCases.json';

const money = value => value.toLocaleString('vi-VN') + ' ₫';
const points = value => value.toLocaleString('vi-VN', { minimumFractionDigits: 2 });
const scale = [1, 2, 3, 4, 5];
const reason = [['PRICE', 'Giá'], ['TIME', 'Thời lượng'], ['HISTORY', 'Quen thuộc'], ['UNSURE', 'Chưa rõ']];

function Options({ name, label, values, selected, onChange }) {
  return <fieldset>
    <legend>{label}</legend>
    <div className="pc-study-options">
      {values.map(([value, text]) => <label key={value}>
        <input type="radio" required checked={selected === value} name={name} value={value}
          onChange={() => onChange(name, value)} />
        <span>{text}</span>
      </label>)}
    </div>
  </fieldset>;
}

function Scenario({ task, explained, step, answer, onChange }) {
  const { needs, budget, minutes, plans } = cases[task];
  const title = useRef(null);
  useEffect(() => {
    title.current.focus({ preventScroll: true });
    title.current.scrollIntoView({ block: 'start' });
  }, [step]);
  return <>
    <h3 ref={title} tabIndex={-1}>Tình huống {step} / 2</h3>
    <p>Bạn cần {needs.join(', ').toLocaleLowerCase('vi-VN')}. Ngân sách {money(budget)}, tối đa {minutes} phút.</p>
    <table className="pc-compare">
      <thead><tr><td />{plans.map((p, i) => <th key={p.name} scope="col"><span>Hạng {i+1}</span>{p.name}</th>)}</tr></thead>
      <tbody>{[
        ['Giá', p => money(p.price)], ['Thời lượng', p => p.minutes + ' phút'],
        ['Làm thêm', p => p.extra.join(', ') || 'Không có'],
        ['Điểm', p => points(p.score)],
      ].map(([key, render]) => <tr key={key}><th scope="row">{key}</th>
        {plans.map(p => <td key={p.name}>{render(p)}</td>)}</tr>)}</tbody>
    </table>
    {explained && <div className="pc-difference">
      <strong>Vì sao hạng 1 đứng trước?</strong>
      <p>{task === 'price'
        ? 'Hạng 1 rẻ hơn 40.000 ₫ dù lâu hơn 30 phút. Lợi thế về giá lớn hơn số điểm mất do thời lượng.'
        : 'Hạng 1 nhanh hơn 30 phút dù đắt hơn 50.000 ₫. Lợi thế về thời lượng lớn hơn số điểm mất do giá.'}</p>
      <p>Cả hai cùng đạt 40 điểm nhu cầu và 0 điểm quen thuộc. Điểm giá lần lượt là {plans.map(p => points(p.points.price)).join(' và ')}.
        Điểm thời lượng là {plans.map(p => points(p.points.duration)).join(' và ')}. Các điểm làm tròn riêng.</p>
    </div>}
    <Options label="Bạn sẽ chọn phương án nào?" name="choice" selected={answer.choice} onChange={onChange}
      values={[[1, 'Hạng 1'], [2, 'Hạng 2'], [0, 'Không chọn']]} />
    <Options label="Tiêu chí nào giúp hạng 1 đứng trước?" name="reason" selected={answer.reason} onChange={onChange}
      values={reason} />
    <Options label="Bạn hiểu cách xếp hạng đến mức nào?" name="clarity" selected={answer.clarity} onChange={onChange}
      values={scale.map(n => [n, n])} />
    <small>1 là không hiểu, 5 là hiểu rất rõ.</small>
    <Options label="Bạn hài lòng với gợi ý đến mức nào?" name="satisfaction" selected={answer.satisfaction} onChange={onChange}
      values={scale.map(n => [n, n])} />
    <small>1 là rất không hài lòng, 5 là rất hài lòng.</small>
  </>;
}

export default function RecommendationStudy({ token, onClose }) {
  const [status, setStatus] = useState(null);
  const [step, setStep] = useState(0);
  const [answers, setAnswers] = useState({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [withdraw, setWithdraw] = useState(false);
  const inflight = useRef(null);

  async function run(operation) {
    if (inflight.current) return;
    const controller = new AbortController();
    inflight.current = controller;
    const timer = setTimeout(() => controller.abort(), 12000);
    setBusy(true);
    setError('');
    try {
      const result = await operation(controller.signal);
      if (inflight.current !== controller) return;
      if (result?.protocol !== 1 || ![0,1,2,3].includes(result.arm) || typeof result.submitted !== 'boolean')
        throw new Error();
      setStatus(result);
      setWithdraw(false);
      setStep(0);
      setAnswers({});
    } catch {
      if (inflight.current === controller) setError('Chưa xác nhận được kết quả. Tải lại để kiểm tra trước khi gửi lại.');
    } finally {
      clearTimeout(timer);
      if (inflight.current === controller) { inflight.current = null; setBusy(false); }
    }
  }
  function refresh() { run(signal => clinicApi.studyStatus(token, signal)); }
  useEffect(() => {
    refresh();
    return () => { inflight.current?.abort(); inflight.current = null; };
  }, [token]);

  const task = (status?.arm % 2 === 0) === (step === 1) ? 'price' : 'time';
  function submit(event) {
    event.preventDefault();
    if (busy) return;
    if (step < 2) { setStep(step + 1); return; }
    run(signal => clinicApi.submitStudy(token, { consent: true, protocol: 1, arm: status.arm, ...answers }, signal));
  }
  return <Modal open onClose={onClose} title="Khảo sát gợi ý dịch vụ"
    className="pc-light pc-work pc-work-dialog pc-workspace-dialog pc-study">
    {error ? <div role="alert"><p>{error}</p><button type="button" className="pc-text-button" onClick={refresh}>Tải lại</button></div>
      : !status ? <p role="status">Đang tải khảo sát…</p>
      : status.submitted ? <div className="pc-pref-body">
        <p role="status">Đã ghi nhận cả hai câu trả lời. Cảm ơn bạn đã tham gia.</p>
        {withdraw && <p>Xóa cả hai câu trả lời khỏi kết quả khảo sát?</p>}
        <div className="pc-pref-actions">
          <button type="button" className="pc-button" onClick={withdraw ? () => setWithdraw(false) : onClose}>
            {withdraw ? 'Giữ câu trả lời' : 'Đóng khảo sát'}</button>
          <button type="button" disabled={busy} className="pc-text-button"
            onClick={() => withdraw ? run(signal => clinicApi.withdrawStudy(token, signal)) : setWithdraw(true)}>
            {withdraw ? 'Xác nhận xóa' : 'Rút câu trả lời'}</button>
        </div>
      </div> : <form className="pc-study-form" onSubmit={submit} key={step}>
        {step === 0 ? <>
          <p>Giúp PetCare kiểm tra cách giải thích thứ hạng qua hai tình huống giả định. Giá và dịch vụ trong khảo sát chỉ dùng làm ví dụ.</p>
          <p>Tham gia là tự nguyện. Lựa chọn ở đây không tạo lịch hay thay đổi sở thích của bé. Bạn có thể đóng trước khi gửi.</p>
          <p>PetCare lưu câu trả lời theo tài khoản để tránh trùng. Chủ cơ sở và quản trị viên xem số liệu tổng hợp. Bạn có thể mở lại khảo sát để rút câu trả lời.</p>
          <label className="pc-study-consent"><input type="checkbox" required />Tôi đồng ý tham gia và cho phép lưu câu trả lời.</label>
        </> : <Scenario step={step} task={task} explained={(status.arm < 2) === (task === 'price')}
          answer={answers[task] || {}} onChange={(key, value) => setAnswers(old =>
            ({ ...old, [task]: { ...old[task], [key]: value } }))} />}
        <div className="pc-pref-actions">
          <button className="pc-button" disabled={busy}>{busy ? 'Đang gửi…' : ['Bắt đầu khảo sát', 'Tiếp theo', 'Gửi khảo sát'][step]}</button>
          <button type="button" className="pc-text-button" onClick={onClose}>Đóng</button>
        </div>
      </form>}
  </Modal>;
}
