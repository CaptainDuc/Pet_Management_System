const dateParts = value => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value || '')) return null;
  const [year, month, day] = value.split('-').map(Number);
  const date = new Date(year, month - 1, day);
  return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day ? [year, month, day] : null;
};

export function petAge(birthday, today = new Date()) {
  const birth = dateParts(birthday);
  if (!birth || new Date(birth[0], birth[1] - 1, birth[2]) > today) return 'Chưa có ngày sinh';
  const months = (today.getFullYear() - birth[0]) * 12 + today.getMonth() + 1 - birth[1] - (today.getDate() < birth[2] ? 1 : 0);
  if (months < 1) return 'Dưới 1 tháng';
  if (months < 12) return `${months} tháng`;
  return `${Math.floor(months / 12)} tuổi${months % 12 ? ` ${months % 12} tháng` : ''}`;
}

export function petGender(value) {
  const normalized = String(value || '').trim().toUpperCase();
  if (['MALE', 'ĐỰC'].includes(normalized)) return { label: 'Đực', icon: 'male' };
  if (['FEMALE', 'CÁI'].includes(normalized)) return { label: 'Cái', icon: 'female' };
  return null;
}

export function vaccinationSummary(records, today) {
  if (records === undefined) return { title: 'Đang tải hồ sơ tiêm', icon: 'time-outline', tone: 'muted' };
  if (records === null) return { title: 'Chưa tải được hồ sơ tiêm', icon: 'cloud-offline-outline', tone: 'muted' };
  const recorded = records.filter(item => dateParts(item.administeredDate) && item.administeredDate <= today);
  if (!recorded.length) return { title: 'Chưa có hồ sơ tiêm', icon: 'medical-outline', tone: 'muted' };
  const due = recorded.map(item => item.nextDueDate).filter(date => dateParts(date)).sort()[0];
  if (due && due <= today) return { title: 'Có lịch nhắc tiêm đến hạn', icon: 'calendar-outline', tone: 'warm' };
  if (due) return { title: `Nhắc tiêm ${due.slice(8)}/${due.slice(5, 7)}`, icon: 'calendar-outline', tone: 'blue' };
  return { title: `${recorded.length} lần tiêm đã ghi nhận`, icon: 'checkmark-circle-outline', tone: 'blue' };
}

export const bookingStatusLabel = value => ({ PENDING: 'Chờ xác nhận', CONFIRMED: 'Đã xác nhận', CHECKED_IN: 'Đã đến', IN_PROGRESS: 'Đang thực hiện', COMPLETED: 'Đã hoàn thành', CANCELLED: 'Đã hủy', NO_SHOW: 'Khách không đến' }[value] || 'Đang cập nhật');
export const paymentStatusLabel = value => ({ PAID: 'Đã thanh toán', UNPAID: 'Chưa thanh toán', PENDING: 'Chờ thanh toán', PARTIALLY_PAID: 'Thanh toán một phần', PARTIAL: 'Thanh toán một phần', CONFIRMING: 'Đang cập nhật thanh toán', REFUND_REVIEW: 'Chờ đối soát / hoàn tiền', REFUNDED: 'Đã hoàn tiền', FAILED: 'Chưa thành công', EXPIRED: 'Đã hết hạn', CANCELLED: 'Đã hủy' }[value] || 'Chưa thanh toán');
export const invoiceStatusLabel = value => ({ REFUNDED: 'Đã hoàn tiền', DRAFT: 'Bản nháp', ISSUED: 'Đã phát hành', PAID: 'Đã thanh toán', UNPAID: 'Chưa thanh toán', PARTIALLY_PAID: 'Thanh toán một phần', CANCELLED: 'Đã hủy', VOID: 'Đã hủy', OVERDUE: 'Quá hạn thanh toán' }[value] || 'Đang cập nhật');

// iOS decimal-pad uses the separator from the user's locale.
export function parsePetWeight(input) {
  const text = String(input ?? '').trim();
  if (!text) return null;
  const match = /^(\d+(?:[.,]\d*)?|[.,]\d+)\s*(?:kg)?$/i.exec(text);
  const kg = match ? Number(match[1].replace(',', '.')) : NaN;
  return Number.isFinite(kg) && kg > 0 ? kg : NaN;
}
