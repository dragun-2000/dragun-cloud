# Phân tích nguyên nhân gốc: lỗi chập chờn khi cập nhật giỏ hàng / đặt hàng

Phạm vi: luồng `cart → payment-detail → /api/payment/create (COD, VietQR) → reserve kho → sync Pancake`.
Đây là kết quả đọc code tĩnh (chưa chạy, chưa có log production). Mức độ chắc chắn ghi riêng từng mục:
**[Chắc]** = đọc code là thấy lỗi; **[Cần xác minh]** = phụ thuộc cấu hình thật trên server.

---

## A. Lỗi code chắc chắn (giải thích vì sao "không phải lúc nào cũng bị")

### A1. [Chắc] Sửa số lượng / xóa món trong giỏ chỉ ghi vào session, không ghi DB
- `CartController.updateToCart` ([CartController.java:167](../src/main/java/vn/co/cake/controller/store/CartController.java)) chỉ gọi `cartForm.setOrderItems(newOrderItems)`.
- `cart-detail.js` (nút +/-, ô nhập, nút Xóa) chỉ gọi `/update-to-cart`.
- Mở lại `/cart-detail`, `syncCartFormWithDatabase(..., true)` (dòng 502) thấy DB còn dòng cũ → **ghi đè session bằng dữ liệu DB cũ**.
- Hệ quả: khách xóa món/đổi số lượng, sang trang khác quay lại thì món cũ hiện lại; session hết hạn hay restart thì quay về số lượng cũ.
  Chỉ lúc `add-to-cart` mới "vô tình" ghi DB (vì truyền cả `cartForm` vào `cartService.create`).
- Đây là nguyên nhân số 1 của "update item vào cart lúc được lúc không".

### A2. [Chắc] `/update-to-cart` tin hoàn toàn dữ liệu client, last-write-wins
- Mỗi lần bấm +/- bắn 1 POST thay toàn bộ giỏ trong session. Nhiều request chạy gần nhau (qua Cloudflare/HTTP2 có thể đến sai thứ tự) → request cũ đến sau ghi đè request mới.
- `sessionStorage` là theo từng tab: tab cũ stale ghi đè giỏ của tab mới.
- Không validate server: số lượng âm/lớn, `variationId` bất kỳ, không giới hạn 30 như UI.
- `CartForm.orderItems` là `ArrayList` thường trong session, bị nhiều request sửa song song (`updateCartGuest` dòng 534: `removeAll` + `addAll`) → có thể mất/nhân đôi dòng.

### A3. [Chắc] Order code sinh bằng read-modify-write, không khóa → trùng mã đơn
- `OrderServiceImpl.getCodeMaxOrder` ([OrderServiceImpl.java:295](../src/main/java/vn/co/cake/service/impl/OrderServiceImpl.java)): `findFirstByDate` → `+1` → `save`. Không `FOR UPDATE`, không `@Version`, không unique index (`init.sql` không có unique cho `orders.code` / `order_sequence.date`).
- Hai khách đặt cùng lúc (READ COMMITTED của Postgres) cùng đọc `maxOrder=5`, cùng ghi `6` → **trùng mã đơn**. Đơn đầu tiên trong ngày: có thể tạo 2 dòng `order_sequence` cùng ngày.
- VietQR: `checkout_pending.vietqr_order_id` có UNIQUE → lần đặt thứ hai nổ `DataIntegrityViolation` → HTTP 500 "Đã xảy ra lỗi khi tạo đơn hàng". COD: không có unique → trùng mã im lặng; `findFirstByCode` trả đơn của người khác; Pancake `customId` trùng.
- Chỉ xảy ra khi 2 đơn rơi vào cùng ~vài trăm ms → đúng kiểu "không phải lúc nào cũng bị", nặng hơn khi chạy quảng cáo/flash sale.

### A4. [Chắc] `@Transactional` không có `rollbackFor` + `CommonServletException` là checked → đơn "ma" và lỗi 500 khó hiểu
- `CommonServletException extends ServletException` (checked). Spring mặc định **không rollback** với checked exception.
- `OrderServiceImpl` (class-level `@Transactional`), `CodCheckoutService.placeOrder` (dòng 96), `VietQrCheckoutService.startCheckout` (dòng 71) đều thiếu `rollbackFor`.
- `persistNewOrder` lưu `orders` rồi mới kiểm kho trong vòng lặp ([OrderServiceImpl.java:193 → 205](../src/main/java/vn/co/cake/service/impl/OrderServiceImpl.java)). Hết hàng → ném exception → **commit** → còn lại đơn `NEW` không có item, mã đơn đã bị tiêu. Đơn này hiện trong "Lịch sử đơn" (`findVisibleOrderHistoryByPhone` chỉ lọc `AWAITING_PAYMENT`/`CANCELLED`).
- Nhánh `reserve()` có `rollbackFor=Exception`: hết hàng ở đây đánh dấu transaction rollback-only, nhưng transaction ngoài lại commit → `UnexpectedRollbackException` (RuntimeException) → controller trả 500 với thông điệp kỹ thuật "Transaction silently rolled back..." thay vì "hết hàng".
- Khách thấy: lúc thì báo "hết hàng" đúng, lúc thì báo lỗi lạ, đơn thì còn rác trong DB.

### A5. [Chắc] VietQR gọi API ngoài **bên trong transaction giữ khóa dòng kho**, không timeout
- `startCheckout` giữ transaction DB và (qua `reserve` → `findAllByIdInForUpdate`) **khóa dòng `variations`**, rồi gọi `vietQrApiClient.generateCustomerQr` ([VietQrCheckoutService.java:114](../src/main/java/vn/co/cake/payment/service/VietQrCheckoutService.java)).
- `VietQrRestTemplateConfig` là `new RestTemplate()` — **không connect/read timeout**. `getAccessToken` còn `synchronized` và cũng gọi HTTP không timeout.
- VietQR chậm/treo 1 lần → request treo, giữ 1 connection Hikari (pool chỉ 10) + khóa kho; khách khác đặt cùng sản phẩm bị chặn; vài request là cạn pool → `Unable to acquire JDBC Connection` cho toàn site. Rồi tự hết khi VietQR hồi phục — đúng hiện tượng chập chờn.

### A6. [Chắc] Không có chống đặt trùng (idempotency)
- Không có khóa theo tài khoản/giỏ, không idempotency key. Bấm 2 lần, hoặc retry sau khi Cloudflare cắt (524) → 2 đơn từ cùng 1 giỏ (cả hai đọc cùng `cartForm` trước khi `clearCart`), trừ kho 2 lần.
- UI có disable nút nhưng đó là chống ở client, không chống được 2 tab / mạng chậm / retry.

### A7. [Chắc] Race trên bảng giỏ hàng
- Không có unique `carts(account_id)` và `cart_items(cart_id, variation_id)`. `CartServiceImpl.create` kiểu "xóa rồi thêm" không khóa → 2 request `add-to-cart` song song tạo 2 `Cart` hoặc trùng dòng; `findFirstCartByAccountId` không có `ORDER BY` nên lúc trả cart này lúc cart kia.
- `groupingBy(OrderItem::getVariationId)` (dòng 111) ném NPE nếu `variationId` null, trước cả đoạn kiểm tra null ở dòng 114.
- `@Data` Lombok trên `Cart` ↔ `CartItem` (2 chiều) → `hashCode/equals/toString` đệ quy; đang chạy được chỉ vì `PersistentBag` dùng identity hash. Đổi kiểu collection là `StackOverflowError`.
- `add-to-cart` thay dòng cùng variation bằng `quantity: 1` thay vì cộng dồn (cần chốt đúng nghiệp vụ).

### A8. [Chắc] Webhook VietQR vs Job004 hết hạn: không khóa
- `confirmPayment` đọc `checkout_pending` rồi kiểm tra "đã PAID" **không khóa dòng**; webhook gửi lặp song song đều lọt qua. Job004 (mỗi phút) `release()` kho + hủy đơn trong lúc webhook xác nhận đúng lúc hết hạn → đơn PAID nhưng kho đã hoàn / đơn CANCELLED mà tiền đã nhận. Hiếm, nhưng hậu quả là tiền thật.

---

## B. Lỗi vận hành / cấu hình (dễ làm "lúc được lúc không")

### B1. [Chắc] Mất đăng nhập + giỏ khách mỗi lần deploy hoặc restart
- Session Tomcat in-memory; `ContextRepository` (security context) cũng `ConcurrentHashMap` trong RAM. Trạng thái đăng nhập dựa vào `session.getAttribute(USER_SESSION)` (`BaseController.getLoginInfo`).
- `Jenkinsfile` deploy bằng `docker compose up -d --build` → mọi user bị đăng xuất, giỏ khách mất. Remember-me không khôi phục `USER_SESSION` (chỉ `UserSuccessHandler` set) nên vẫn báo "Vui lòng đăng nhập trước khi đặt hàng" dù còn cookie.
- Session timeout production `15d` + RAM `-Xmx512m` + bot/crawler tạo session → phình heap, GC dài, chậm/timeout.

### B2. [Chắc] Scheduler 1 thread, job nặng chặn job quan trọng
- `@EnableScheduling` mặc định **1 thread** (không có `spring.task.scheduling.pool.size`). `Job01.syncPancakeData` (05:00, phân trang Pancake, timeout 60s/lần), `Job002` (mỗi 30 phút, gọi Pancake tuần tự), `Job003` chạy trên cùng thread với `Job004` (nhả kho VietQR hết hạn mỗi phút) và `VnpayExpireJob`.
- Một lần Pancake chậm → kho VietQR không được nhả đúng hạn → sản phẩm "hết hàng ảo".
- `Job004` còn gom toàn bộ vào **một** `@Transactional`: 1 đơn lỗi là rollback cả lô.

### B3. [Chắc] Trang lịch sử đơn gọi Pancake đồng bộ trong request
- `GET /order-history` gọi `pancakePosService.syncOrdersForCustomer` ngay trong request ([CartController.java:301](../src/main/java/vn/co/cake/controller/store/CartController.java)), mỗi đơn 1 call, timeout connect 45s / read 60s. Pancake chậm → trang treo; **Cloudflare cắt ở 100s → 524**.

### B4. [Cần xác minh] Profile chạy thật là `development`?
- `application.properties` đặt `spring.profiles.active=development`; `docker-compose.yml`/`Dockerfile` không thấy `SPRING_PROFILES_ACTIVE`. Nếu server không set env này thì production đang chạy profile dev (`ddl-auto=update`, cấu hình dev…). Kiểm tra: log dòng "The following profiles are active".
- `spring.thymeleaf.cache=false` ở file chung, production không override → render lại template mỗi request.

### B5. [Cần xác minh] Cloudflare / reverse proxy
- `server.use-forward-headers` đã bị Spring Boot 2.5 bỏ; dùng `server.forward-headers-strategy=framework` (hoặc `native`). Nếu `X-Forwarded-Proto` không được tin (proxy không nằm trong `internal-proxies` của Tomcat) thì `request.getRequestURL()` ra `http://` → redirect/cookie/callback sai (đặc biệt VNPAY return URL, VietQR webhook).
- Kiểm tra Cloudflare: Cache Rules/Page Rules "Cache Everything" có đang áp cho HTML (`/cart-detail`, `/payment-detail`, `/api/**`) không. Nếu có, khách thấy giỏ/thông tin của người khác. Kiểm header `CF-Cache-Status` trên các URL đó. Các trang cửa hàng nằm ngoài security chain nên không có `Cache-Control: no-store` tự động.
- Kiểm tra "Always Use HTTPS", WAF/Bot Fight Mode có chặn POST JSON `/add-to-cart`, `/api/payment/create`, và webhook VietQR/VNPAY (IP Cloudflare/captcha). Rule chặn chập chờn rất giống "lúc được lúc không".
- Cloudflare timeout proxy 100s: mọi API đặt hàng phải trả lời nhanh (xem A5, B3).

### B6. [Chắc] Bảo mật phát hiện thêm (nên xử lý song song)
- Mật khẩu DB (`Picachu@123`), API key tingting, bank account nằm trong repo (`docker-compose.yml`, `application.properties`, `application-production.properties`). Cần đổi khóa và chuyển ra env/secret.

---

## C. Đề xuất refactor (theo thứ tự ưu tiên)

| # | Việc | Giải quyết | Công sức |
|---|------|-----------|----------|
| 1 | Đặt `rollbackFor = Exception.class` cho mọi `@Transactional` của luồng đặt hàng; sửa `persistNewOrder` kiểm kho **trước** khi save; tách rõ lỗi nghiệp vụ (hết hàng → 409 + message chuẩn) | A4 | S |
| 2 | Sinh mã đơn bằng Postgres `SEQUENCE`/hoặc `SELECT ... FOR UPDATE` trên `order_sequence`; thêm UNIQUE `orders.code`, `order_sequence.date` | A3 | S |
| 3 | Cart: một nguồn sự thật là DB cho user đã đăng nhập. `/update-to-cart` → API `PUT /cart/items` (id + qty) ghi DB, server tính giá/validate; guest dùng session. Thêm UNIQUE `carts(account_id)`, `cart_items(cart_id, variation_id)` + upsert | A1, A2, A7 | M |
| 4 | Idempotency khi đặt hàng: khóa theo `accountId` (advisory lock / `SELECT cart FOR UPDATE`) + `Idempotency-Key` từ client; xóa giỏ trong cùng transaction với tạo đơn | A6 | M |
| 5 | VietQR: tạo đơn + giữ kho **commit trước**, gọi API VietQR **ngoài transaction**, lỗi thì release; `RestTemplate` có connect 5s / read 10s; bỏ `synchronized` quanh HTTP | A5 | M |
| 6 | Webhook/expire: `SELECT ... FOR UPDATE` trên `checkout_pending`/order trước khi đổi trạng thái; Job004 xử lý mỗi đơn 1 transaction | A8, B2 | M |
| 7 | Scheduler: `spring.task.scheduling.pool.size=4`; `/order-history` đọc DB trả ngay, sync Pancake chạy nền | B2, B3 | S |
| 8 | Persist session (Spring Session JDBC trên Postgres đang có) + lưu security context vào đó; hạ timeout session; giữ remember-me nạp lại `USER_SESSION` | B1 | M |
| 9 | Cấu hình prod: `SPRING_PROFILES_ACTIVE=production`, `forward-headers-strategy`, `thymeleaf.cache=true`, `Cache-Control: no-store` cho trang giỏ/thanh toán/API | B4, B5 | S |
| 10 | Test tích hợp: 2 luồng đặt đồng thời cùng variation; hết hàng; double-submit; webhook lặp | regression | M |

## D. Cách xác nhận trên server thật (trước/trong khi sửa)
1. Log app: tìm `UnexpectedRollbackException`, `DataIntegrityViolation`, `Unable to acquire JDBC Connection`, `Transaction silently rolled back`, `CommonServletException`.
2. SQL: `select code, count(*) from orders group by code having count(*)>1;` và đơn "ma": `select * from orders o where status='NEW' and not exists (select 1 from order_items i where i.order_id=o.id);`. Kiểm tra `carts` trùng `account_id`.
3. Cloudflare: Security → Events (lọc POST `/api/payment/create`, `/add-to-cart`, webhook); Caching → Cache Rules; xem `CF-Cache-Status` của `/cart-detail`.
4. Log khởi động: profile đang active; `jcmd`/`docker stats` xem heap theo thời gian.
