INSERT INTO product_categories(code,name)
VALUES ('FOOD','Đồ ăn'), ('CLOTHING','Quần áo'), ('CARE','Vệ sinh & chăm sóc');

-- Giá và nhãn thành phần minh họa. Mỗi dòng có 2 hoặc 3 quy cách đóng gói.
WITH food(sku,name,species,tags,pack,price,large_pack,large_price,family_price) AS (VALUES
 ('DF01','Hạt gà bí đỏ','DOG','gà, lúa mì','500 g',75000,'1 kg',135000,250000),
 ('DF02','Hạt bò rau củ','DOG','bò','500 g',82000,'1 kg',145000,270000),
 ('DF03','Hạt cá hồi khoai lang','DOG','cá, hải sản','500 g',99000,'1 kg',185000,350000),
 ('DF04','Hạt thịt cừu','DOG','cừu','500 g',119000,'1 kg',220000,420000),
 ('DF05','Hạt vịt cho chó con','DOG','vịt','500 g',110000,'1 kg',205000,380000),
 ('DF06','Pate bò rau củ','DOG','bò','100 g',25000,'400 g',89000,NULL),
 ('DF07','Pate gà','DOG','gà','100 g',22000,'400 g',79000,NULL),
 ('DF08','Bánh thưởng vị sữa','DOG','sữa, lúa mì','150 g',55000,'300 g',99000,NULL),
 ('DF09','Thịt vịt sấy','DOG','vịt','100 g',69000,'200 g',129000,NULL),
 ('DF10','Thịt bò sấy','DOG','bò','100 g',79000,'200 g',145000,NULL),
 ('CF01','Hạt cá ngừ','CAT','cá, hải sản','500 g',85000,'1 kg',159000,300000),
 ('CF02','Hạt cá hồi','CAT','cá, hải sản','500 g',105000,'1 kg',195000,370000),
 ('CF03','Hạt thịt gà','CAT','gà','500 g',85000,'1 kg',155000,295000),
 ('CF04','Hạt vịt cho mèo con','CAT','vịt','500 g',120000,'1 kg',225000,410000),
 ('CF05','Hạt cá trắng','CAT','cá, hải sản','500 g',93000,'1 kg',168000,310000),
 ('CF06','Pate cá ngừ','CAT','cá, hải sản','85 g',25000,'400 g',95000,NULL),
 ('CF07','Pate bò','CAT','bò','85 g',32000,'400 g',115000,NULL),
 ('CF08','Súp thưởng cá hồi','CAT','cá, hải sản','4 thanh',45000,'8 thanh',82000,NULL),
 ('CF09','Súp thưởng thịt gà','CAT','gà','4 thanh',39000,'8 thanh',72000,NULL),
 ('CF10','Ức vịt sấy','CAT','vịt','80 g',49000,'160 g',91000,NULL)
), added AS (
 INSERT INTO products(category_id,name,species,allergen_tags)
 SELECT c.id,f.name,f.species,f.tags FROM food f JOIN product_categories c ON c.code='FOOD'
 RETURNING id,name
)
INSERT INTO product_variants(product_id,sku,label,price,is_available)
SELECT a.id,f.sku||packaging.suffix,packaging.label,packaging.price, f.sku||packaging.suffix <> 'DF03-3'
FROM added a JOIN food f USING(name)
CROSS JOIN LATERAL (VALUES ('-1',f.pack,f.price),('-2',f.large_pack,f.large_price),('-3','2 kg',f.family_price))
    packaging(suffix,label,price)
WHERE packaging.price IS NOT NULL;

WITH apparel(sku,name,species,price) AS (VALUES
 ('CL01','Áo thun sọc biển','BOTH',69000),
 ('CL02','Áo thun hình thú','BOTH',79000),
 ('CL03','Áo polo','DOG',99000),
 ('CL04','Áo hoodie tai gấu','BOTH',129000),
 ('CL05','Áo khoác màu mật ong','BOTH',139000),
 ('CL06','Váy hoa nhí','BOTH',109000),
 ('CL07','Áo mưa chống nước','DOG',149000),
 ('CL08','Đồ ngủ cotton','BOTH',99000),
 ('CL09','Áo bóng đá','DOG',89000),
 ('CL10','Áo len cổ tròn','BOTH',119000),
 ('CL11','Áo sơ mi caro','BOTH',99000),
 ('CL12','Áo dài ngày Tết','BOTH',159000)
), added AS (
 INSERT INTO products(category_id,name,species)
 SELECT c.id,a.name,a.species FROM apparel a JOIN product_categories c ON c.code='CLOTHING'
 RETURNING id,name
)
INSERT INTO product_variants(product_id,sku,label,min_weight_kg,max_weight_kg,price,is_available)
SELECT p.id,a.sku||'-'||v.size,'Size '||v.size,v.lo,v.hi,a.price+v.extra, a.sku||v.size <> 'CL04M'
FROM added p JOIN apparel a USING(name)
CROSS JOIN (VALUES ('XS',0.5,1.5,-10000),('S',1.51,3,0),('M',3.01,6,10000),('L',6.01,10,20000),('XL',10.01,15,30000)) v(size,lo,hi,extra);

WITH care(sku,name,species,label,price,alt,alt_price) AS (VALUES
 ('PC01','Sữa tắm cho chó','DOG','250 ml',95000,'500 ml',175000),
 ('PC02','Sữa tắm cho mèo','CAT','200 ml',89000,'400 ml',159000),
 ('PC03','Khăn lau chân','BOTH','30 tờ',35000,'60 tờ',59000),
 ('PC04','Lược chải lông','BOTH','Răng thưa',69000,'Răng dày',79000),
 ('PC05','Khăn tắm thấm hút','BOTH','40 × 60 cm',59000,'60 × 90 cm',95000),
 ('PC06','Bàn chải răng','BOTH','1 chiếc',39000,'2 chiếc',69000),
 ('PC07','Găng tay chải lông','BOTH','Tay phải',49000,'Một đôi',89000),
 ('PC08','Túi vệ sinh','DOG','3 cuộn',39000,'6 cuộn',69000)
), added AS (
 INSERT INTO products(category_id,name,species)
 SELECT c.id,a.name,a.species FROM care a JOIN product_categories c ON c.code='CARE'
 RETURNING id,name
)
INSERT INTO product_variants(product_id,sku,label,price)
SELECT p.id,a.sku||v.suffix,v.label,v.price FROM added p JOIN care a USING(name)
CROSS JOIN LATERAL (VALUES ('-1',a.label,a.price),('-2',a.alt,a.alt_price)) v(suffix,label,price);
