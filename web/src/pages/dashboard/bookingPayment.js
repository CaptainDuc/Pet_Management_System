const paymentLabels = {
  PARTIALLY_PAID: 'Thanh toán một phần',
  UNPAID: 'Chưa thanh toán',
  PAID: 'Đã thanh toán',
  REFUNDED: 'Đã hoàn tiền',
};

export function canPayBooking(paymentStatus, bookingStatus) {
  return ['UNPAID', 'PARTIALLY_PAID'].includes(paymentStatus) && !['CANCELLED', 'NO_SHOW'].includes(bookingStatus);
}

export function paymentStatusLabel(paymentStatus) {
  return paymentLabels[paymentStatus] || 'Chưa rõ trạng thái';
}
