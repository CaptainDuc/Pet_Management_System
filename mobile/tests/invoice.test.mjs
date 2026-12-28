import test from 'node:test';
import assert from 'node:assert/strict';
import { invoiceDocument } from '../src/invoiceDocument.mjs';

const invoice = { invoiceNumber: 'INV-TEST', totalAmount: 130000, status: 'ISSUED',
  items: [{ description: 'Tắm <b> & sấy', quantity: 1, subtotal: 150000 },
          { description: 'Ưu đãi', quantity: 1, subtotal: -20000 }] };
const render = data => invoiceDocument({ ...invoice, ...data }, 'Trạng thái', String);
test('Prints issued lines and exact outstanding amount, without injecting markup or customer details', () => {
  const html = render({ customerName: 'private-name', payment: { paidAmount: 30000, remainingAmount: 100000 } });
  assert.match(html, /Tắm &lt;b&gt; &amp; sấy/);
  assert.match(html, /Ưu đãi.*-20000/);
  assert.match(html, /Còn phải thanh toán: 100000/);
  assert.doesNotMatch(html, /<b>|private-name/);
});
test('Paid legacy invoices and refunds preserve zero balances', () => {
  assert.match(render({status:'PAID'}), /Đã nhận \(sau hoàn tiền\): 130000.*Còn phải thanh toán: 0/);
  assert.match(render({payment:{paidAmount:0, refundedAmount:130000, remainingAmount:0}}), /Đã hoàn: 130000.*Còn phải thanh toán: 0/);
});
