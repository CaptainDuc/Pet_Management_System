const labels = {
  PENDING: 'Chờ xác nhận',
  CONFIRMED: 'Chờ tiếp đón',
  IN_PROGRESS: 'Đang chăm sóc',
  COMPLETED: 'Đã hoàn thành',
  CANCELLED: 'Đã hủy',
  NO_SHOW: 'Khách không đến',
};

export function appointmentProgressLabel(visit) {
  if (visit.status === 'CONFIRMED' && (visit.checkedInAt || visit.items?.some(item => item.checkedInAt))) {
    return 'Đã đến · Chờ chăm sóc';
  }
  return labels[visit.status] || 'Đang cập nhật';
}
