import React, { useState } from 'react';
import { ArrowRight, CalendarClock, Lightbulb, ShoppingBag, SlidersHorizontal } from 'lucide-react';
import { planAvailability, planTracking, priorities, serviceScopes } from './recommendation';

export function RecommendationPriority({ disabled, onRequest }) {
  const [filters, setFilters] = useState(false);
  return <div className="pc-priorities" role="group" aria-label="Gợi ý lại theo ưu tiên">
    <strong>Gợi ý lại
      <button type="button" className="pc-text-button" aria-expanded={filters} onClick={() => setFilters(!filters)}>
        <SlidersHorizontal size={15} aria-hidden="true" />{filters ? 'Ẩn bộ lọc' : 'Lọc dịch vụ'}
      </button>
    </strong>
    {(filters ? [...serviceScopes, ...priorities] : priorities).map(([label, message]) => <button type="button" key={label} className="pc-button pc-button--line pc-button--small"
      disabled={disabled} onClick={() => onRequest(message)}>{label}</button>)}
  </div>;
}

export default function RecommendationCard({ choices, index, disabled, onPlan, onReload, onCart, onExplain }) {
  const choice = choices[index];
  const tracking = planTracking(choice, choices);
  const preview = tracking?.optionId && planAvailability(choice.availability);
  const reason = tracking?.optionId && choice.modelVersion === 'adaptive-v2' &&
    typeof choice.personalizationReason === 'string' && choice.personalizationReason.trim();

  return <article className="pc-plan" data-plan-index={index} aria-label={choice.label}>
    <div className="pc-plan-title">{onExplain && <span>#{choice.rank}</span>}<h3>{choice.label}</h3></div>
    {choice.detail && <p className="pc-plan-detail">{choice.detail}</p>}
    {preview && <div className="pc-plan-availability">
      <CalendarClock size={17} aria-hidden="true" />
      <div><strong>{preview.title}</strong><p>{preview.detail}</p></div>
    </div>}
    {reason && <div className="pc-plan-reason">
      {!onExplain && <strong><Lightbulb size={16} aria-hidden="true" />Vì sao đề xuất phương án này?</strong>}
      <p>{reason}</p>
    </div>}
    {!tracking && <p>Thông tin gợi ý chưa đầy đủ. Bạn tải lại hoặc nhắn để nhận gợi ý mới nhé.</p>}
    <div className="pc-plan-actions">
      {onExplain && <button type="button" className="pc-text-button pc-why" disabled={disabled}
        aria-haspopup="dialog" onClick={() => onExplain(tracking)}>
        <Lightbulb size={16} aria-hidden="true" />Vì sao được gợi ý?
      </button>}
      {!!choice.variantIds?.length && <button type="button" className="pc-button pc-button--soft pc-button--small"
        disabled={disabled} onClick={() => onCart(choice)}><ShoppingBag size={16} aria-hidden="true" />Thêm vào giỏ</button>}
      {tracking ? <button type="button" className="pc-button pc-button--small" disabled={disabled}
        onClick={() => onPlan(choice, tracking)}>Chọn phương án <ArrowRight size={16} aria-hidden="true" /></button>
        : <button type="button" className="pc-button pc-button--line pc-button--small"
          disabled={disabled} onClick={onReload}>Tải lại gợi ý</button>}
    </div>
  </article>;
}
