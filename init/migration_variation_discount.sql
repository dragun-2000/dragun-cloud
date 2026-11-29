-- Copy the current product discount onto each variation that already has a list price.
-- Variations without retail_price keep the new columns null and checkout keeps using the product price.
-- Safe to skip rows that already have a variation discount set.

UPDATE variations v
SET discount = COALESCE(p.discount, 0),
    discount_price = ROUND(v.retail_price * COALESCE(p.discount, 0) / 100.0),
    final_price = v.retail_price - ROUND(v.retail_price * COALESCE(p.discount, 0) / 100.0)
FROM products p
WHERE p.product_pancake_id = v.pancake_product_id
  AND p.deleted IS NOT TRUE
  AND v.retail_price IS NOT NULL
  AND v.retail_price > 0
  AND v.discount IS NULL;
