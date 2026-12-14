import test from 'node:test';
import assert from 'node:assert/strict';
import { canAddProducts, cartWithRecommendation, orderLines } from './shop.js';

const v = { id:'M', productId:'shirt', minWeightKg:3.01, maxWeightKg:6, label:'Size M', price:79000, active:true, available:true };
const catalog = {
  categories:[{id:'clothes',code:'CLOTHING'}],
  products:[{id:'shirt',categoryId:'clothes',species:'BOTH',active:true}],
  variants:[v],
};

test('Add-ons exclude closed appointments', () => {
  assert.ok(canAddProducts({status:'CONFIRMED'}));
  assert.ok(!canAddProducts({status:'COMPLETED'}));
  assert.ok(!canAddProducts({status:'CANCELLED'}));
});

test('Order includes variant price for stale catalog validation and rejects invalid lines', () => {
  const variants = new Map([[v.id,v]]);
  assert.deepEqual(orderLines({M:2},variants),[{variantId:'M',quantity:2,expectedPrice:79000}]);
  for (const cart of [{},{M:-1},{M:0},{M:100},{M:1.5},{unknown:1}]) assert.throws(() => orderLines(cart,variants));
  assert.throws(() => orderLines({M:1},new Map([[v.id,{...v,active:false}]])));
});

test('Active variants remain orderable regardless of the old inventory flag', () => {
  for (const available of [false, true, undefined]) {
    const item = {...v, available};
    assert.deepEqual(orderLines({M:1}, new Map([[v.id,item]])), [{variantId:'M', quantity:1, expectedPrice:79000}]);
    assert.deepEqual(cartWithRecommendation({}, {...catalog,variants:[item]}, ['M'],79000), {M:1});
  }
  assert.throws(() => cartWithRecommendation({}, {...catalog,products:[{...catalog.products[0],active:false}]}, ['M'],79000));
  assert.throws(() => cartWithRecommendation({}, {...catalog,variants:[{...v,active:false}]}, ['M'],79000));
});

test('Chat additions refresh listing status and price before merging the entire selection', () => {
  const cart = {M:2};
  assert.deepEqual(cartWithRecommendation(cart,catalog,['M'],79000),{M:3});
  assert.throws(() => cartWithRecommendation(cart,catalog,['M'],78000));
  assert.throws(() => cartWithRecommendation(cart,catalog,['M','gone'],79000));
  assert.throws(() => cartWithRecommendation(cart,{...catalog,products:[]},['M'],79000));
  assert.deepEqual(cart,{M:2});
  assert.equal(canAddProducts({status:'IN_PROGRESS',items:[{endTime:'2020-11-01T00:00:00Z'}]}),false);
});
