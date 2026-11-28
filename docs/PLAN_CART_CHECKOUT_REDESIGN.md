# Plan thiết kế lại luồng Giỏ hàng + Đặt hàng (guest có giỏ, bắt buộc login để thanh toán)

Liên quan: [CART_ORDER_ROOT_CAUSE_ANALYSIS.md](CART_ORDER_ROOT_CAUSE_ANALYSIS.md) (mã lỗi A1–A8, B1–B6).


## 0. Quyết định đã chốt (cập nhật)

1. **Phải login mới vào màn thanh toán.** Guest chỉ duyệt và có giỏ (cookie `cart_token`). Chưa login mà bấm đặt hàng → chuyển sang trang login, login xong quay lại `/payment-detail` (không về trang chủ). **Đã code** (xem `CartController.paymentDetail`, `UserSuccessHandler.resolvePostLoginPath`).
2. Cộng dồn khi thêm món trùng; giỏ guest 30 ngày; giá đổi thì chặn và hỏi lại; COD trừ kho ngay khi đặt.
3. Hệ quả: **bỏ guest checkout** → không cần §7 "claim đơn guest" và `/order-lookup`; `orders.account_id` giữ NOT NULL; checkout chỉ cần merge giỏ lúc login (§5).

## 1. Mục tiêu và bất biến (invariants)

1. **Một nguồn sự thật duy nhất cho giỏ: DB.** Guest cũng có giỏ trong DB, định danh bằng cookie `cart_token`. Session chỉ là cache đọc, không bao giờ là nơi ghi chính.
2. **Mọi thao tác giỏ là thao tác theo dòng, idempotent** (`set qty = n`, `remove`), kèm `version` của giỏ. Không còn "gửi nguyên giỏ lên ghi đè".
3. **Server tự tính giá, tổng tiền, phí ship, kiểm tồn.** Client chỉ gửi `variationId` + `quantity`.
4. **Đặt hàng = một lệnh duy nhất, idempotent**, chốt giỏ thành snapshot bất biến rồi tạo đơn. Bấm 2 lần / retry / 2 tab đều ra đúng 1 đơn.
5. **Giữ kho và tạo đơn commit xong mới gọi hệ thống ngoài** (VietQR, VNPAY, Pancake, mail). Không gọi ngoài trong transaction, không giữ khóa DB khi chờ mạng.
6. **Login không làm mất gì**: giỏ guest được hợp nhất vào giỏ user theo quy tắc xác định; đơn guest đã đặt được gắn vào tài khoản theo SĐT/email đã xác minh.
7. Mọi lỗi nghiệp vụ trả mã lỗi chuẩn (409 hết hàng, 422 giá đổi, 401 cần đăng nhập…), không bao giờ 500 vì rollback-only.

## 2. Mô hình dữ liệu

```
carts
  id, owner_type (GUEST|USER), account_id NULL, guest_token NULL (uuid, unique),
  status (ACTIVE|CHECKED_OUT|MERGED|ABANDONED), version bigint (optimistic lock),
  merged_into_cart_id NULL, expires_at, created/updated
  UNIQUE (account_id) WHERE status='ACTIVE'
  UNIQUE (guest_token)
cart_items
  id, cart_id, variation_id, quantity, added_at
  UNIQUE (cart_id, variation_id)       -- hết trùng dòng
  CHECK (quantity BETWEEN 1 AND 30)
orders (bổ sung)
  account_id NULL cho guest, guest_token NULL, contact_phone, contact_email,
  idempotency_key unique, cart_snapshot_json, code UNIQUE, claimed_at NULL
order_code_seq  -- Postgres SEQUENCE theo ngày (hoặc bảng + SELECT FOR UPDATE)
checkout_requests (idempotency)
  idempotency_key PK, cart_id, order_id NULL, status, response_json, created
```

Giá không lưu ở `cart_items` (tránh stale); chỉ tính khi đọc và khi chốt. Đơn lưu giá chốt trong `order_items`.

## 3. Danh tính giỏ

- Request đến: nếu có session user → giỏ USER; nếu không → đọc cookie `cart_token` (HttpOnly, Secure, SameSite=Lax, 30 ngày); chưa có thì tạo giỏ GUEST + cookie.
- Cookie chạy qua Cloudflare bình thường; **không dùng HttpSession làm nơi lưu giỏ** nên restart/deploy không mất giỏ.
- Header cart count lấy từ server render hoặc `GET /api/cart/summary` (`Cache-Control: no-store`).

## 4. API giỏ hàng (thay `/add-to-cart`, `/update-to-cart`, `/cart/sync-session`)

| Method | Path | Ý nghĩa |
|---|---|---|
| GET | `/api/cart` | giỏ + giá + tồn + cảnh báo, kèm `version` |
| POST | `/api/cart/items` `{variationId, qty}` | thêm: cộng dồn (quy tắc cần chốt, xem §9) |
| PUT | `/api/cart/items/{variationId}` `{qty}` | đặt số lượng (0 = xóa) |
| DELETE | `/api/cart/items/{variationId}` | xóa |
| POST | `/api/cart/validate` | kiểm tồn/giá trước khi sang thanh toán |

- Thực thi bằng `UPSERT ... ON CONFLICT (cart_id, variation_id)` + tăng `version`. Hai request song song không gây trùng dòng; client gửi `If-Match: version`, lệch → 409 kèm giỏ mới để UI cập nhật, không ghi đè.
- UI: debounce 300 ms, gửi tuần tự (hàng đợi 1 request/lần), render theo response của server.
- Validate server: variation tồn tại, chưa xóa, qty 1–30, ≤ tồn khả dụng (trả cảnh báo, không chặn thêm giỏ).

## 5. Hợp nhất khi login (merge)

Thực hiện trong **một transaction** ở `UserSuccessHandler` (và remember-me/đăng ký xong):

1. Khóa giỏ USER ACTIVE của tài khoản (tạo mới nếu chưa có) và giỏ GUEST theo `guest_token`.
2. Với từng dòng guest: nếu variation đã có ở giỏ user → `qty = min(30, qty_user + qty_guest)`; chưa có → chuyển sang.
3. Đánh dấu giỏ guest `MERGED`, `merged_into_cart_id`, xóa cookie `cart_token`.
4. Idempotent: chạy lại không đổi kết quả (giỏ guest đã MERGED thì bỏ qua).
5. Nếu guest đang giữ một checkout dở (đã tạo đơn AWAITING_PAYMENT), không merge giỏ đó; đơn được claim theo §7.

Quy tắc merge được ghi vào test để không đổi ngầm.

## 6. Luồng đặt hàng (guest + user dùng chung)

```
POST /api/checkout            Header: Idempotency-Key (uuid tạo ở client khi mở trang thanh toán)
Body: {contact{name,phone,email}, address{...}, paymentMethod, voucher, note, cartVersion}
```

**Pha 1 – Chốt đơn (1 transaction ngắn, rollbackFor=Exception):**
1. Chèn `checkout_requests(idempotency_key)`; trùng key → trả lại kết quả đã có (idempotent).
2. `SELECT cart FOR UPDATE` (chặn đặt song song cùng giỏ). Kiểm `cartVersion` khớp, không thì 409.
3. Tính giá/ship/voucher phía server; so với tổng client đã thấy, lệch → 422 kèm tổng mới.
4. Khóa dòng variation theo thứ tự id, kiểm và trừ kho (HELD), tạo reservation.
5. Sinh mã đơn bằng SEQUENCE; tạo `orders` + `order_items` (snapshot giá); đánh dấu giỏ `CHECKED_OUT` (xóa giỏ **trong cùng transaction**).
6. COD: trạng thái `NEW`. Online: `AWAITING_PAYMENT`, `expires_at`.
7. Ghi `outbox` các việc hậu kỳ (sync Pancake, mail xác nhận). Commit.

**Pha 2 – Gọi hệ thống ngoài (ngoài transaction):**
- Online: gọi VietQR/VNPAY (timeout connect 5s/read 10s). Lỗi → transaction riêng release kho + `CANCELLED`, trả lỗi rõ ràng, khách thử lại với key mới.
- Worker outbox (nền, retry + backoff) xử lý Pancake và email; không phụ thuộc request web.

**Pha 3 – Xác nhận thanh toán (webhook/IPN/polling):** `SELECT order FOR UPDATE` → kiểm trạng thái → chuyển PAID/CONFIRM kho. Job hết hạn dùng cùng khóa nên không đua với webhook. Mỗi đơn một transaction.

Ma trận trạng thái đơn viết thành enum + hàm `transition(from,to)` duy nhất, không set status rải rác.

## 7. Đơn guest và quy tắc gắn vào tài khoản

- Guest bắt buộc nhập SĐT + email. Đơn lưu `guest_token`, `contact_phone`, `contact_email`.
- Tra cứu đơn guest: trang `/order-lookup` bằng mã đơn + SĐT (có rate limit), và link trong email.
- **Claim**: khi tài khoản có SĐT/email **đã xác minh** (OTP đã có sẵn trong đăng ký) khớp `contact_*` của đơn guest, hoặc cùng `guest_token` với lúc login → gán `account_id`, set `claimed_at`. Làm bằng transaction idempotent lúc login/đăng ký và có job đối soát hằng đêm.
- Lịch sử đơn: tra theo `account_id` (không còn theo SĐT tự khai như hiện nay, tránh lộ đơn).
- Khách bắt đầu guest, giữa chừng login: giỏ được merge (§5), form thanh toán giữ thông tin đã nhập (lưu client), `Idempotency-Key` mới nên không trùng đơn.

## 8. Hạ tầng đi kèm (bắt buộc để "luôn chính xác")

1. **Session bền vững**: Spring Session JDBC (Postgres đang có) + hạ timeout; `USER_SESSION` nạp lại từ remember-me. Deploy/restart không đăng xuất.
2. `spring.task.scheduling.pool.size=4`; Pancake sync chuyển sang outbox worker; `/order-history` đọc DB trả ngay.
3. `forward-headers-strategy=framework`, `SPRING_PROFILES_ACTIVE=production`, `thymeleaf.cache=true`, `Cache-Control: no-store` cho `/cart*`, `/api/cart*`, `/api/checkout*`, `/payment-detail`; Cloudflare bypass cache các path này, allow webhook VietQR/VNPAY trong WAF.
4. Observability: log có `checkoutId/orderCode/idempotencyKey`, metric đơn thành công/lỗi theo mã, cảnh báo khi pool Hikari > 80% hoặc outbox tồn đọng.
5. Đưa secret ra biến môi trường, đổi khóa đã lộ trong repo.

## 9. Quyết định cần bạn chốt

1. Cho phép **guest checkout đầy đủ** cả COD lẫn VietQR/VNPAY, hay guest chỉ COD? (đề xuất: cả hai, bắt buộc SĐT + email).
2. Bấm "Thêm vào giỏ" món đã có: **cộng dồn** (đề xuất) hay đặt lại = 1 như hiện tại?
3. Giỏ guest giữ bao lâu (đề xuất 30 ngày); giỏ user giữ vô hạn hay 90 ngày?
4. Giá đổi giữa lúc xem và lúc đặt: chặn và hỏi lại (đề xuất) hay chấp nhận giá mới?
5. Trừ kho lúc nào cho COD: ngay khi đặt (như hiện tại, đề xuất giữ).

## 10. Lộ trình triển khai (mỗi bước deploy độc lập, có rollback)

| Giai đoạn | Nội dung | Sửa lỗi | Rủi ro |
|---|---|---|---|
| 0. Chuẩn bị | Test tích hợp (Testcontainers Postgres) mô tả hành vi mong muốn: đặt đồng thời, hết hàng, double-submit, merge, webhook lặp. Sao lưu DB, dọn dữ liệu trùng `carts/cart_items/orders.code` | – | thấp |
| 1. Hotfix an toàn | `rollbackFor`, kiểm kho trước khi save, timeout RestTemplate VietQR, SEQUENCE + unique mã đơn, scheduler pool, profile/cache/forward-headers | A3–A5, B2, B4, B5 | thấp |
| 2. Giỏ mới | Migration bảng giỏ + unique, API `/api/cart`, UI cart-detail/product-detail dùng API, giỏ guest bằng cookie, bỏ ghi session. Giữ API cũ trả về 410 sau 1 release | A1, A2, A7 | trung bình |
| 3. Login/merge | Merge transaction, xóa cookie, test các kịch bản login giữa chừng, Spring Session JDBC | B1 | trung bình |
| 4. Checkout mới | `/api/checkout` idempotent 3 pha, `checkout_requests`, outbox + worker (Pancake/mail), guest checkout, trang tra cứu đơn | A6, B3 | cao nhất, chạy song song feature flag `checkout.v2` bật dần 10% → 100% |
| 5. Thanh toán online | Chuyển VietQR/VNPAY sang pha 2/3, khóa webhook/expire, đối soát | A5, A8 | cao |
| 6. Claim + dọn | Claim đơn guest, job đối soát, bỏ code cũ (`CartController` cart logic, `CodCheckoutService` cũ), cập nhật tài liệu | – | thấp |

Mỗi giai đoạn: feature flag, migration tương thích ngược (expand → migrate → contract), kế hoạch rollback ghi sẵn, deploy ngoài giờ cao điểm.

## 11. Tiêu chí hoàn thành (test bắt buộc xanh)

- 50 request đặt đồng thời cùng variation tồn 10 → đúng 10 đơn thành công, tồn không âm, mã đơn không trùng.
- Cùng `Idempotency-Key` gửi 5 lần song song → đúng 1 đơn.
- Guest thêm 3 món, login (đã có giỏ user 2 món trùng 1) → giỏ gồm đúng tập hợp quy tắc §5, không mất/nhân đôi; chạy merge 2 lần cho cùng kết quả.
- Restart ứng dụng giữa lúc giỏ/checkout → giỏ còn, đăng nhập còn.
- Hết hàng, giá đổi, VietQR timeout → thông báo đúng, không còn đơn rác, kho hoàn đúng.
- Webhook gửi lặp + trùng thời điểm hết hạn → một trạng thái cuối nhất quán, tiền khớp kho.
