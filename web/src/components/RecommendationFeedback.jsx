import React, { useLayoutEffect, useRef } from 'react';
import { ChevronDown, ChevronUp, MessageSquareText } from 'lucide-react';

const reasons = [
  ['LOW_PRICE', 'Giá cả phù hợp'],
  ['SHORT_DURATION', 'Thời gian thực hiện ngắn'],
  ['FAMILIAR_SERVICE', 'Dịch vụ quen thuộc'],
];

export default function RecommendationFeedback({ feedback }) {
  const { active, expanded, count, setExpanded, notice, submit, skip, toggle } = feedback;
  const panel = useRef(null);
  useLayoutEffect(() => {
    if (expanded && panel.current) panel.current.scrollIntoView({ block: 'nearest', behavior: 'instant' });
  }, [expanded, active?.error, active?.key]);
  if (!active && !notice) return null;
  const deadline = active && new Date(active.deadline).toLocaleString('vi-VN', {
    day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit',
  });
  const Chevron = expanded ? ChevronUp : ChevronDown;

  return <section className="pc-feedback" aria-label="Phản hồi về gợi ý" ref={panel}>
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
