const uuid = value => typeof value === 'string' && /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i.test(value);
export const optionKey = ({ recommendationId, optionId }) => `${recommendationId}:${optionId}`;
export const sameOption = (response, option) =>
  response?.recommendationId === option.recommendationId && response?.optionId === option.optionId;

// Only fully legacy cards may omit tracking. A half-upgraded card cannot be selected safely.
export function planTracking(choice, choices) {
  if (choice.action !== 'PLAN' || !uuid(choice.id) || choices.some(other => other !== choice && other.id === choice.id)) return null;
  const { recommendationId, optionId, modelVersion, rank, personalizationReason, feedbackEligible } = choice;
  if ([recommendationId, optionId, modelVersion, rank, personalizationReason, feedbackEligible].every(v => v == null)) {
    return choices.some(c => c.action === 'PLAN' && (c.recommendationId || c.optionId)) ? null : {};
  }
  if (!uuid(recommendationId) || !uuid(optionId) || optionId === choice.id || recommendationId === optionId ||
      !Number.isInteger(rank) || rank < 1 || !modelVersion?.trim?.() || feedbackEligible === true ||
      choices.some(other => other !== choice && other.action === 'PLAN' &&
        (other.optionId === optionId || (other.recommendationId === recommendationId &&
          (other.rank === rank || other.modelVersion !== modelVersion))))) return null;
  return { recommendationId, optionId };
}

// A preview comes from the studio schedule in Vietnam. Never send it back as a booking.
export function planAvailability(value) {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value.date)) return null;
  const date = value.date.split('-').reverse().join('/');
  if (value.staffCount === 0 && !value.earliest)
    return { title: 'Chưa có giờ phù hợp · ' + date, detail: 'Bạn có thể chọn phương án rồi đổi giờ.' };
  if (!Number.isInteger(value.staffCount) || value.staffCount < 1 || typeof value.earliest !== 'string' ||
      !Number.isFinite(Date.parse(value.earliest)) || typeof value.staffName !== 'string' || !value.staffName.trim()) return null;
  const time = new Date(value.earliest).toLocaleTimeString('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit', hour12: false,
  });
  return { title: 'Sớm nhất ' + time + ' · ' + date,
    detail: value.staffName.trim() + ' · Chưa giữ chỗ' };
}

export const serviceScopes = [
  ['Chỉ đúng nhu cầu', 'Gợi ý lại, chỉ đúng nhu cầu'],
  ['Xem giá đặt lẻ', 'Gợi ý lại, chỉ đặt lẻ'],
  ['Xem cả combo', 'Gợi ý lại, xem cả combo'],
];

export const priorities = [
  ['Tự động', 'Gợi ý lại'],
  ['Giá tốt nhất', 'Gợi ý lại, ưu tiên giá thấp'],
  ['Nhanh nhất', 'Gợi ý lại, ưu tiên nhanh nhất'],
  ['Dịch vụ quen thuộc', 'Gợi ý lại, ưu tiên dịch vụ quen thuộc'],
];

// Chat reuses the last Advice only on a follow-up turn. Don't combine separate agent calls.
export function canRefine(reply) {
  const choices = reply?.choices;
  return reply?.stage === 'ADVICE' && !!reply.petId && !!choices?.length && !reply.tools?.includes('recommend_products') &&
    choices.every(c => !c.variantIds?.length && c.recommendationId === choices[0].recommendationId &&
      !!planTracking(c, choices)?.optionId);
}

export function displayed(response, option) {
  return sameOption(response, option) && response.eventType === 'DISPLAYED' &&
    typeof response.duplicate === 'boolean' && Number.isFinite(Date.parse(response.recordedAt));
}

export function feedbackReceived(response, item) {
  return sameOption(response, item) && typeof response.duplicate === 'boolean' &&
    response.preferenceUpdated === !response.duplicate && Array.isArray(response.reasons) &&
    response.reasons.length === item.reasons.length && item.reasons.every(reason => response.reasons.includes(reason));
}

export const criteria = [
  ['price', 'Giá cả', 'LOW_PRICE', 'giá cả phù hợp'],
  ['duration', 'Thời gian thực hiện', 'SHORT_DURATION', 'thời gian thực hiện ngắn'],
  ['history', 'Dịch vụ quen thuộc', 'FAMILIAR_SERVICE', 'dịch vụ quen thuộc'],
];

export function explainablePlans(reply) {
  const choices = reply?.choices || [];
  if (reply?.tools?.includes('recommend_products')) return [];
  return choices.filter(c => !c.variantIds?.length && c.productTotal == null &&
    ['adaptive-v2', 'knowledge-based-v1'].includes(c.modelVersion) && planTracking(c, choices)?.optionId);
}

// A restored chat can contain several agent calls. Bind every row to the visible offer.
export function matchesOffer(data, recommendationId, choices) {
  const texts = values => Array.isArray(values) && values.every(v => typeof v === 'string' && v.trim());
  if (data?.recommendationId !== recommendationId || !Array.isArray(data.options) ||
      data.rankingMode === 'MIXED_V1' || !texts(data.needs) || !Array.isArray(data.comparisons) ||
      typeof data.basis !== 'string') return false;
  const ids = new Set();
  for (const p of data.options) {
    const match = p && choices.some(c => c.recommendationId === recommendationId && c.modelVersion === data.modelVersion &&
      c.optionId === p.optionId && c.rank === p.rank);
    if (!match || ids.has(p.optionId) || !texts([p.name]) || !texts(p.components) || !texts(p.extras) ||
        ![p.totalPrice, p.durationMinutes, p.score].every(Number.isFinite)) return false;
    ids.add(p.optionId);
  }
  return data.comparisons.every(p => p && p.higherId !== p.lowerId && ids.has(p.higherId) && ids.has(p.lowerId) &&
    [p.priceDelta, p.minutesDelta, p.scoreDelta].every(Number.isFinite));
}

export function learningResult(response) {
  const summary = response.learningSummary;
  if (response.duplicate || !response.preferenceUpdated || !summary ||
      summary.currentRevision !== response.feedbackCount || !Number.isSafeInteger(summary.currentRevision) ||
      summary.previousRevision !== summary.currentRevision - 1 || summary.previousRevision < 0) return null;
  const percent = value => Number.isFinite(value) && value >= 0 && value <= 100;
  for (const [key] of criteria) {
    const row = summary[key];
    if (!row || !percent(row.beforePercent) || !percent(row.afterPercent) ||
        !Number.isFinite(row.deltaPoints) || Math.abs(row.deltaPoints) > 100 ||
        Math.sign(row.deltaPoints) !== Math.sign(row.afterPercent - row.beforePercent)) return null;
  }
  return { ...summary, reasons: response.reasons, optionId: response.optionId };
}

export function feedbackFailure({ status, message }) {
  if (status === 400) return { error: 'Dữ liệu phản hồi chưa hợp lệ. Bạn chọn lại lý do nhé.' };
  if (status === 401 || status === 403) return { clear: true, notice: 'Bạn cần đăng nhập lại để phản hồi.' };
  if (status === 404 || status === 422) return { notice: 'Lựa chọn này không còn nhận phản hồi.' };
  if (status === 410) return { notice: 'Thời hạn phản hồi đã kết thúc.' };
  if (status === 409) {
    const notices = {
      FEEDBACK_CONFLICT: 'Phản hồi cho lựa chọn này đã được ghi nhận trước đó.',
      OPTION_NOT_SELECTED: 'Phương án này chưa được chọn nên chưa thể nhận phản hồi.',
      ADAPTIVE_DISABLED: 'PetCare đang tạm ngừng nhận phản hồi cho gợi ý.',
    };
    return { clear: message === 'ADAPTIVE_DISABLED',
      notice: notices[message] || 'Lựa chọn đã thay đổi. Bạn có thể tiếp tục đặt lịch.' };
  }
  return { retry: true, error: 'Chưa gửi được phản hồi. Bạn vẫn có thể tiếp tục đặt lịch.' };
}

export function mergePrompts(previous, reply, dismissed, snapshot, now = Date.now()) {
  const items = new Map();
  function add(prompt, current) {
    if (!prompt || prompt.feedbackEligible !== true || !uuid(prompt.recommendationId) || !uuid(prompt.optionId) ||
        typeof prompt.feedbackDeadline !== 'string' || !/^\d{4}-\d\d-\d\dT/.test(prompt.feedbackDeadline)) return;
    const key = optionKey(prompt);
    const old = previous.find(item => item.key === key);
    const deadline = Math.min(old?.deadline ?? Infinity, Date.parse(prompt.feedbackDeadline));
    if (!(deadline > now) || dismissed[key] || items.has(key)) return;
    const { recommendationId, optionId, feedbackDeadline, feedbackEligible } = prompt;
    items.set(key, { reasons: [], ...old, recommendationId, optionId, feedbackDeadline, feedbackEligible,
      key, deadline, current });
  }
  add(reply.feedbackPrompt, true);
  if (Array.isArray(reply.pendingFeedback)) {
    for (const prompt of reply.pendingFeedback) add(prompt, false);
  }
  if (!snapshot) {
    for (const item of previous) {
      if (sameOption(reply.feedbackPrompt, item)) continue;
      add(item, false);
    }
  }
  return [...items.values()].slice(0, 5);
}
