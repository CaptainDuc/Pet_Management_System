import React, { useLayoutEffect, useRef, useState } from 'react';
import { ArrowDown, ArrowRight, ArrowUp, CheckCircle2, ChevronDown, ChevronUp, MessageSquareText, Minus, X } from 'lucide-react';
import { criteria } from './recommendation';

const percent = new Intl.NumberFormat('vi-VN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const reasons = criteria.map(([, , value, text]) => [value, text[0].toUpperCase() + text.slice(1)]);

function LearningSummary({ summary, onClose }) {
  const [open, setOpen] = useState(false);
  const panel = useRef(null);
  const toggle = useRef(null);
  const changed = criteria.some(([key]) => summary[key].deltaPoints !== 0);
  const showRoundingNote = ['beforePercent', 'afterPercent'].some(phase =>
    criteria.reduce((sum, [key]) => sum + Math.round(summary[key][phase] * 100), 0) !== 10000);
  const selected = criteria.filter(([, , value]) => summary.reasons.includes(value)).map(([, , , text]) => text);
  const name = typeof summary.petName === 'string' && summary.petName.trim();
  useLayoutEffect(() => {
    if (document.activeElement === document.body) toggle.current.focus({ preventScroll: true });
  }, []);
  useLayoutEffect(() => {
    // A late response must not pull the user away from the date, slot or message they are editing.
    if (!panel.current.contains(document.activeElement) && document.activeElement !== document.body) return;
    const target = open && window.matchMedia('(max-width: 760px)').matches
      ? panel.current.querySelector('.pc-learning-chart') : panel.current;
    target.scrollIntoView({ block: 'nearest', behavior: 'instant' });
  }, [open]);
  function dismiss() {
    panel.current.closest('.pc-chat')?.querySelector('textarea')?.focus({ preventScroll: true });
    onClose();
  }
  return <section className="pc-learning" ref={panel} aria-label="Sở thích vừa ghi nhận" onKeyDown={event => {
    if (event.key === 'Escape') {
      if (open) { setOpen(false); toggle.current.focus(); }
      else dismiss();
    }
  }}>
    <div className="pc-learning-title">
      <CheckCircle2 size={20} aria-hidden="true" />
      <strong role="status">Đã ghi nhận phản hồi của bạn.</strong>
      <button type="button" onClick={dismiss} aria-label="Đóng thẻ sở thích"><X size={18} /></button>
    </div>
    <p>Bạn chọn {new Intl.ListFormat('vi-VN').format(selected)}. {changed
      ? <>PetCare đã điều chỉnh cách sắp xếp gợi ý{name ? ` cho ${name}` : ''} trong những lần tới.</>
      : 'Các tỷ lệ hiển thị không thay đổi ở mức hai chữ số thập phân.'}</p>
    <button type="button" ref={toggle} className="pc-text-button" aria-expanded={open} onClick={() => setOpen(!open)}>
      {open ? 'Thu gọn' : 'Xem thay đổi sở thích'}
      {open ? <ChevronUp size={16} /> : <ChevronDown size={16} />}
    </button>
    {open && <div className="pc-learning-chart">
      <p>Các tỷ lệ thể hiện mức ảnh hưởng của từng tiêu chí trong cách PetCare sắp xếp gợi ý.</p>
      {criteria.map(([key, label]) => {
        const { beforePercent, afterPercent, deltaPoints } = summary[key];
        const Icon = deltaPoints > 0 ? ArrowUp : deltaPoints < 0 ? ArrowDown : Minus;
        return <div key={key} className="pc-weight">
          <strong>{label}</strong>
          <div className="pc-weight-values">
            <span>Trước {percent.format(beforePercent)}%</span><ArrowRight size={14} aria-hidden="true" />
            <b>Sau {percent.format(afterPercent)}%</b>
          </div>
          <div className="pc-weight-bars" aria-hidden="true">
            <div><i style={{ width: beforePercent + '%' }} /></div>
            <div><i style={{ width: afterPercent + '%', '--before': beforePercent + '%' }} /></div>
          </div>
          <span><Icon size={15} aria-hidden="true" />{deltaPoints === 0 ? 'Không đổi' :
            `${deltaPoints > 0 ? 'Tăng' : 'Giảm'} ${percent.format(Math.abs(deltaPoints))} điểm phần trăm`}</span>
        </div>;
      })}
      {showRoundingNote && <p className="pc-score-note">Tổng tỷ lệ có thể chênh lệch nhẹ do làm tròn.</p>}
    </div>}
  </section>;
}

export default function RecommendationFeedback({ feedback }) {
  const { active, expanded, count, setExpanded, notice, submit, skip, toggle } = feedback;
  const panel = useRef(null);
  useLayoutEffect(() => {
    if (expanded && panel.current) panel.current.scrollIntoView({ block: 'nearest', behavior: 'instant' });
  }, [expanded, active?.error, active?.key]);
  if (!active && !notice && !feedback.learning) return null;
  const deadline = active && new Date(active.deadline).toLocaleString('vi-VN', {
    day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit',
  });
  const Chevron = expanded ? ChevronUp : ChevronDown;

  return <section className="pc-feedback" aria-label="Phản hồi về gợi ý" ref={panel}>
    {feedback.learning && <LearningSummary key={feedback.learning.optionId} summary={feedback.learning}
      onClose={feedback.closeLearning} />}
    {notice && <p role="status" className="pc-feedback-notice">{notice}</p>}
    {active && <>
      <button type="button" className="pc-feedback-toggle" aria-expanded={expanded}
        onClick={() => setExpanded(!expanded)}>
        <MessageSquareText size={18} aria-hidden="true" />
        <span>{active.current ? 'Phản hồi tùy chọn' : 'Phản hồi cho lựa chọn trước'}
          {count > 1 && ` (${count})`}
          {!expanded && active.error && ' · Chưa gửi được'}
          {active.sending && ' · Đang gửi…'}
        </span>
        <Chevron size={17} aria-hidden="true" />
      </button>
      {expanded && <div className="pc-feedback-body">
        <fieldset disabled={active.sending || active.retry}>
          <legend>Điều gì khiến bạn chọn phương án này?</legend>
          <p>Phản hồi giúp PetCare gợi ý phù hợp hơn trong lần sau. Bạn có thể chọn nhiều lý do.</p>
          <div className="pc-feedback-reasons">
            {reasons.map(([value, label]) => <label key={value}>
              <input type="checkbox" checked={active.reasons.includes(value)} onChange={() => toggle(value)} />
              {label}
            </label>)}
          </div>
        </fieldset>
        {active.error && <p role="alert" className="pc-feedback-error">{active.error}</p>}
        <div className="pc-feedback-actions">
          <button type="button" className="pc-button pc-button--small" onClick={submit}
            disabled={active.sending || !active.reasons.length}>
            {active.sending ? 'Đang gửi…' : active.retry ? 'Thử lại' : 'Gửi phản hồi'}
          </button>
          <button type="button" className="pc-text-button" disabled={active.sending} onClick={skip}>Bỏ qua</button>
          {count > 1 && <button type="button" className="pc-text-button" disabled={active.sending}
            onClick={feedback.next}>Xem lựa chọn khác</button>}
          <small>Hạn phản hồi {deadline}</small>
        </div>
      </div>}
    </>}
  </section>;
}
