import { appointmentSection } from './appointmentLifecycle.js';

export const canAddProducts = booking => ['PENDING', 'CONFIRMED', 'IN_PROGRESS'].includes(booking?.status)
  && appointmentSection(booking) !== 'history';

const kg = value => Number(value).toLocaleString('vi-VN') + ' kg';

export function variantLabel(v) {
  return v.minWeightKg == null ? v.label : v.label + ' · ' + kg(v.minWeightKg) + ' – ' + kg(v.maxWeightKg);
}

export function orderLines(cart, variants) {
  const lines = Object.entries(cart);
  if (!lines.length || lines.length > 30) throw new Error('Mỗi đơn cần có từ 1 đến 30 loại sản phẩm.');
  return lines.map(([variantId, quantity]) => {
    const variant = variants.get(variantId);
    if (!variant?.active) throw new Error('Có sản phẩm đã ngừng bán. Hãy kiểm tra giỏ hàng.');
    if (!Number.isInteger(quantity) || quantity < 1 || quantity > 99) throw new Error('Mỗi loại đặt từ 1 đến 99 món.');
    return { variantId, quantity, expectedPrice: variant.price };
  });
}

export function readCart(userId) {
  try {
    return JSON.parse(sessionStorage.getItem('shop.cart.' + userId) || '{}') ?? {};
  } catch {
    return {};
  }
}

export function saveCart(userId, cart) {
  sessionStorage.setItem('shop.cart.' + userId, JSON.stringify(cart));
}

export function addToCart(cart, variantIds, variants) {
  const next = { ...cart };
  for (const id of variantIds) next[id] = (next[id] || 0) + 1;
  orderLines(next, variants);
  return next;
}

export function shopVariants(catalog) {
  if (!catalog) return new Map();
  const active = new Set(catalog.products.filter(p => p.active).map(p => p.id));
  return new Map(catalog.variants.filter(v => v.active && active.has(v.productId)).map(v => [v.id, v]));
}

export function cartWithRecommendation(cart, catalog, variantIds, totalPrice) {
  const variants = shopVariants(catalog);
  const next = addToCart(cart, variantIds, variants);
  if (!variantIds.length || variantIds.reduce((sum, id) => sum + variants.get(id).price, 0) !== totalPrice) {
    throw new Error('Giá đã thay đổi. Hãy yêu cầu Trợ lý PetCare cập nhật gợi ý.');
  }
  return next;
}
