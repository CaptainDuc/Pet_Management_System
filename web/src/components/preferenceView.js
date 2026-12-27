import { criteria } from './recommendation.js';

export const resetNotice = 'Đưa trọng số về mặc định và bắt đầu học lại từ phản hồi mới. Lịch sử vẫn được giữ. Các gợi ý trước khi đặt lại sẽ không nhận thêm phản hồi.';
export const percent = value => value.toLocaleString('vi-VN', { maximumFractionDigits: 2 }) + '%';

export function profileSummary(profile) {
  if (!profile.available) return 'Hệ thống đang tắt tính năng học từ phản hồi.';
  if (profile.paused) return 'Đang tạm dừng. Các gợi ý dịch vụ mới dùng mức mặc định và không học từ phản hồi.';
  const learned = profile.feedbackCount - profile.resetRevision;
  return learned ? 'Mức ảnh hưởng hiện tại dựa trên ' + learned + ' phản hồi của bạn.'
    : 'Đang dùng mức mặc định. Bạn có thể gửi phản hồi sau khi chọn phương án trong Trợ lý PetCare.';
}

export function preferenceChange(entry) {
  const date = new Date(entry.createdAt).toLocaleString('vi-VN', { dateStyle: 'short', timeStyle: 'short' });
  const reasons = criteria.filter(([, , code]) => entry.reasons.includes(code)).map(([, label]) => label).join(', ');
  return { date, reasons, changes: criteria.map(([key, label]) =>
    label + ' · ' + percent(entry.before[key]) + ' → ' + percent(entry.after[key])) };
}

export function mergeProfile(petId, page, previous) {
  const percentages = weights => criteria.every(([key]) => Number.isFinite(weights?.[key]) &&
    weights[key] >= 0 && weights[key] <= 100);
  if (!page || page.petId !== petId || typeof page.paused !== 'boolean' || typeof page.available !== 'boolean' ||
      ![page.feedbackCount, page.resetRevision, page.version].every(n => Number.isSafeInteger(n) && n >= 0) ||
      page.resetRevision > page.feedbackCount || !percentages(page.weights) || !Array.isArray(page.history) ||
      !page.history.every(row => Array.isArray(row.reasons) && percentages(row.before) && percentages(row.after)))
    throw new Error('Invalid preference data');
  if (!previous) return page;
  if (page.version !== previous.version || page.feedbackCount !== previous.feedbackCount ||
      page.history.some(entry => entry.revision >= previous.nextBefore))
    throw Object.assign(new Error('Profile changed'), { status: 409 });
  return { ...page, history: [...previous.history, ...page.history] };
}

export const profileError = error => error.status === 409
  ? 'Sở thích đã thay đổi ở nơi khác. Tải lại để xem thông tin mới nhất.'
  : 'Chưa xác nhận được trạng thái sở thích. Bạn hãy tải lại để kiểm tra.';
