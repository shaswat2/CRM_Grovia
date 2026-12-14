INSERT INTO products (sku,name,category,unit,cost_price,sell_price,stock,reorder_level)
SELECT 'GRO-001','Basmati Rice 5kg','Groceries','bag',420,499,34,10 WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku='GRO-001');
INSERT INTO products (sku,name,category,unit,cost_price,sell_price,stock,reorder_level)
SELECT 'DAI-001','Full Cream Milk 1L','Dairy','pack',54,62,48,12 WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku='DAI-001');
INSERT INTO products (sku,name,category,unit,cost_price,sell_price,stock,reorder_level)
SELECT 'FRU-001','Apples','Produce','kg',105,145,18,8 WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku='FRU-001');
INSERT INTO products (sku,name,category,unit,cost_price,sell_price,stock,reorder_level)
SELECT 'HOU-001','Dishwashing Liquid 500ml','Household','bottle',68,89,7,10 WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku='HOU-001');
INSERT INTO products (sku,name,category,unit,cost_price,sell_price,stock,reorder_level)
SELECT 'SNK-001','Potato Chips 100g','Snacks','pack',18,25,62,15 WHERE NOT EXISTS (SELECT 1 FROM products WHERE sku='SNK-001');
INSERT INTO customers (name,phone,email,loyalty_points)
SELECT 'Walk-in Customer','','',0 WHERE NOT EXISTS (SELECT 1 FROM customers WHERE name='Walk-in Customer');
INSERT INTO suppliers (name,contact_name,phone,email,notes)
SELECT 'Fresh Foods Distribution','Amit','+91 98765 43210','orders@freshfoods.example','Produce and dairy'
WHERE NOT EXISTS (SELECT 1 FROM suppliers WHERE name='Fresh Foods Distribution');
