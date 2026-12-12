import test from 'node:test';
import assert from 'node:assert/strict';
import { canAddProducts, clothingNotice, orderLines, productBudget, sizeWarning } from './shop.js';

const v = { id:'M', productId:'shirt', minWeightKg:3.01, maxWeightKg:6, label:'Size M', price:79000, active:true, available:true };
const pet = { name:'Milo', weight:32, species:'DOG' };
const catalog = {
  categories:[{id:'clothes',code:'CLOTHING'}],
  products:[{id:'shirt',categoryId:'clothes',species:'BOTH',active:true}],
  variants:[v],
};

test('Size bounds are inclusive and manual selection stays possible', () => {
  for (const weight of [3.01,6]) assert.equal(sizeWarning(v,{...pet,weight}),'');
  for (const weight of [3,6.01,32]) assert.match(sizeWarning(v,{...pet,weight}), /Milo.*Size M/);
  assert.match(sizeWarning(v,{...pet,weight:null}),/Chưa có cân nặng/);
  assert.equal(sizeWarning(v,null),'');
  assert.equal(sizeWarning({label:'500 g'},pet),'');
});

test('Size notice respects category, actual range, availability, and species', () => {
  assert.match(clothingNotice(catalog,pet,''),/32 kg/);
  assert.equal(clothingNotice(catalog,pet,'food'),'');
  const extra = { ...v,minWeightKg:31,maxWeightKg:40 };
  assert.equal(clothingNotice({...catalog,variants:[v,extra]},pet,''),'');
  assert.ok(clothingNotice({...catalog,variants:[{...extra,available:false}]},pet,'clothes'));
  assert.ok(clothingNotice({...catalog,products:[{...catalog.products[0],species:'CAT'}],variants:[extra]},pet,''));
});

test('Add-on budget subtracts the service fee once and excludes closed appointments', () => {
  assert.equal(productBudget('500000'),500000);
  assert.equal(productBudget('500000',{totalAmount:270000}),230000);
  assert.equal(productBudget('200000',{totalAmount:270000}),0);
  assert.equal(productBudget('2.5'),0);
  assert.ok(canAddProducts({status:'CONFIRMED'}));
  assert.ok(!canAddProducts({status:'COMPLETED'}));
  assert.ok(!canAddProducts({status:'CANCELLED'}));
});

test('Order includes variant price for stale catalog validation and rejects invalid lines', () => {
  const variants = new Map([[v.id,v]]);
  assert.deepEqual(orderLines({M:2},variants),[{variantId:'M',quantity:2,expectedPrice:79000}]);
  for (const cart of [{},{M:-1},{M:0},{M:100},{M:1.5},{unknown:1}]) assert.throws(() => orderLines(cart,variants));
  assert.throws(() => orderLines({M:1},new Map([[v.id,{...v,available:false}]])));
});
