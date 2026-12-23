const currency = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' });
export const formatMoney = value => currency.format(Number(value || 0));
