-- GĐ2: giỏ hàng lưu DB cho cả khách (guest_token) và tài khoản.
-- Chạy bằng: psql -f init/migration_cart_db_source_of_truth.sql  (KHÔNG dùng -1 vì có CREATE INDEX CONCURRENTLY)
-- Chạy TRƯỚC khi deploy code GĐ2. Có thể chạy lại nhiều lần (idempotent).

-- 1) Khách không có tài khoản + token cookie.
alter table carts alter column account_id drop not null;
alter table carts add column if not exists guest_token varchar(64);

-- 2) Dòng giỏ chỉ còn (variation, quantity): giá/ảnh/option tính lại khi đọc.
alter table cart_items alter column total_price drop not null;

-- 3) Dọn dữ liệu trùng cũ trước khi tạo unique index.
--    3a) Mỗi (cart_id, variation_id) giữ 1 dòng (id lớn nhất = lần cập nhật gần nhất).
delete from cart_items a using cart_items b
 where a.cart_id = b.cart_id and a.variation_id = b.variation_id and a.id < b.id;

--    3b) Mỗi tài khoản giữ 1 giỏ: chuyển dòng của các giỏ cũ sang giỏ có cart_id nhỏ nhất
--        (nếu trùng variation thì giữ dòng đã có), rồi xóa giỏ thừa.
update cart_items ci
   set cart_id = k.keep_id
  from (select c.cart_id as old_id, m.keep_id
          from carts c
          join (select account_id, min(cart_id) as keep_id from carts
                 where account_id is not null group by account_id having count(*) > 1) m
            on m.account_id = c.account_id
         where c.cart_id <> m.keep_id) k
 where ci.cart_id = k.old_id
   and not exists (select 1 from cart_items x where x.cart_id = k.keep_id and x.variation_id = ci.variation_id);

delete from cart_items ci
 using carts c, (select account_id, min(cart_id) as keep_id from carts
                  where account_id is not null group by account_id having count(*) > 1) m
 where ci.cart_id = c.cart_id and c.account_id = m.account_id and c.cart_id <> m.keep_id;

delete from carts c
 using (select account_id, min(cart_id) as keep_id from carts
         where account_id is not null group by account_id having count(*) > 1) m
 where c.account_id = m.account_id and c.cart_id <> m.keep_id;

-- 4) Ràng buộc chống trùng (đảm bảo "một giỏ / chủ" và "một dòng / variation").
create unique index concurrently if not exists ux_carts_account on carts (account_id) where account_id is not null;
create unique index concurrently if not exists ux_carts_guest_token on carts (guest_token) where guest_token is not null;
create unique index concurrently if not exists ux_cart_items_cart_variation on cart_items (cart_id, variation_id);
create index concurrently if not exists ix_carts_guest_updated on carts (updated) where account_id is null;

-- Sau khi chạy ổn định (release sau) có thể bỏ các cột không còn dùng:
--   alter table cart_items drop column total_price, drop column option, drop column image;
