const escape = value => String(value ?? '').replace(/[&<>"']/g,
  c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);

// Use the issued lines, including any discount line. Never look up today's catalogue.
export function invoiceDocument(invoice, status, money) {
  const total = Number(invoice.totalAmount);
  const paid = invoice.payment?.paidAmount ?? (invoice.status === 'PAID' ? total : 0);
  const remaining = invoice.payment?.remainingAmount ?? Math.max(0, total - paid);
  const lines = invoice.items.map(item =>
    '<tr><td>' + escape(item.description) + '</td><td>' + escape(item.quantity) +
    '</td><td>' + escape(money(item.subtotal)) + '</td></tr>').join('');
  return '<!DOCTYPE html><html lang="vi"><head><meta charset="utf-8"><title>' +
    escape(invoice.invoiceNumber) + '</title><style>' +
    '@page{margin:14mm}body{font:14px/1.5 sans-serif;color:#273172;padding:12px}' +
    'table{width:100%;border-collapse:collapse}td,th{padding:8px;border-bottom:1px solid #ccd;text-align:right}' +
    'td:first-child,th:first-child{text-align:left;overflow-wrap:anywhere}td:last-child{white-space:nowrap}' +
    'tr,section{break-inside:avoid}thead{display:table-header-group}</style></head><body>' +
    '<h1>PetCare Studio · Hóa đơn ' + escape(invoice.invoiceNumber) + '</h1><p>Trạng thái: ' + escape(status) +
    '</p><table><thead><tr><th>Dịch vụ</th><th>Số lượng</th><th>Thành tiền</th></tr></thead><tbody>' + lines +
    '</tbody></table><section><h2>Tổng cộng: ' + escape(money(total)) + '</h2><p>Đã nhận (sau hoàn tiền): ' +
    escape(money(paid)) + '</p><p>Đã hoàn: ' + escape(money(invoice.payment?.refundedAmount ?? 0)) +
    '</p><p>Còn phải thanh toán: ' + escape(money(remaining)) + '</p>' +
    (invoice.payment?.reviewRequired ? '<p>Đang chờ đối soát / hoàn tiền.</p>' : '') +
    '</section></body></html>';
}
