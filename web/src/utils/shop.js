export const canAddProducts = booking => ['PENDING', 'CONFIRMED', 'IN_PROGRESS'].includes(booking?.status);

const kg = value => Number(value).toLocaleString('vi-VN') + ' kg';
const fits = (v, weight) => v.minWeightKg != null && v.maxWeightKg != null
  && weight >= v.minWeightKg && weight <= v.maxWeightKg;

export function variantLabel(v) {
  return v.minWeightKg == null ? v.label : v.label + ' · ' + kg(v.minWeightKg) + ' – ' + kg(v.maxWeightKg);
}

export function sizeWarning(v, pet) {
  if (!pet || v?.minWeightKg == null || v.maxWeightKg == null) return '';
  if (!(pet.weight > 0)) return 'Chưa có cân nặng của ' + pet.name + '. Hãy kiểm tra bảng size trước khi mua.';
  if (fits(v, pet.weight)) return '';
  return pet.name + ' nặng ' + kg(pet.weight) + ', ngoài khoảng ' + kg(v.minWeightKg)
    + ' – ' + kg(v.maxWeightKg) + ' của ' + v.label + '. Hãy kiểm tra lại size.';
}

export function clothingNotice(catalog, pet, categoryId) {
  if (!pet || !(pet.weight > 0)) return '';
  const clothes = catalog.categories.find(c => c.code === 'CLOTHING');
  if (!clothes || (categoryId && categoryId !== clothes.id)) return '';
  const ids = new Set(catalog.products.filter(p => p.active && p.categoryId === clothes.id
    && ['BOTH', pet.species].includes(p.species)).map(p => p.id));
  if (catalog.variants.some(v => ids.has(v.productId) && v.active && v.available && fits(v, pet.weight))) return '';
  return 'Hiện chưa có size quần áo phù hợp với ' + pet.name + ' (' + kg(pet.weight) + ') còn bán.';
}

export function productBudget(amount, booking) {
  const total = Number(amount);
  if (!Number.isSafeInteger(total) || total <= 0) return 0;
  return Math.max(0, Math.floor(total - Number(booking?.totalAmount ?? 0)));
}

export function orderLines(cart, variants) {
  const lines = Object.entries(cart);
  if (!lines.length || lines.length > 30) throw new Error('Mỗi đơn cần có từ 1 đến 30 loại sản phẩm.');
  return lines.map(([variantId, quantity]) => {
    const variant = variants.get(variantId);
    if (!variant?.active || !variant.available) throw new Error('Có món đã hết hoặc ngừng bán. Hãy kiểm tra giỏ hàng.');
    if (!Number.isInteger(quantity) || quantity < 1 || quantity > 99) throw new Error('Mỗi loại đặt từ 1 đến 99 món.');
    return { variantId, quantity, expectedPrice: variant.price };
  });
}
