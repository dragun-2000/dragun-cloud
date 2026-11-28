-- Chạy bằng psql -f (KHÔNG dùng -1/transaction) vì CREATE INDEX CONCURRENTLY.
-- GĐ1: chống trùng mã đơn / dòng order_sequence.
-- BƯỚC 1 — kiểm tra trùng TRƯỚC khi tạo index (phải trả về 0 dòng, nếu có thì xử lý tay):
--   select code, count(*) from orders group by code having count(*) > 1;
--   select date, count(*) from order_sequence group by date having count(*) > 1;
-- BƯỚC 2 — nếu order_sequence trùng date: giữ dòng max_order lớn nhất.
delete from order_sequence a using order_sequence b
 where a.date = b.date and (a.max_order < b.max_order or (a.max_order = b.max_order and a.id < b.id));

create unique index concurrently if not exists ux_order_sequence_date on order_sequence (date);
create unique index concurrently if not exists ux_orders_code on orders (code);
