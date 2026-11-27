# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [ ] I1  - [ ] I2  - [ ] I3  - [ ] Endpoint GET /api/showtimes/{id}
- [ ] F1  - [ ] F2  - [ ] F3  - [ ] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Mình chọn **kết hợp khoá công bằng theo `showtimeId` (`ConcurrentHashMap<Long, ReentrantLock(true)>`) ở `BookingService` bọc ngoài `@Transactional` (`BookingTransactionService`), cùng khoá bi quan `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) trong DB và ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql`**. Lý do: vì `FakePaymentGateway.charge` mất ~80 ms, nếu chỉ khoá hàng trong DB thì nhiều request cùng vào một suất chiếu sẽ giữ kết nối HikariCP (mặc định 10) và dễ chạm `LOCK_TIMEOUT=10000` của H2, còn optimistic lock không retry sẽ từ chối nhầm request hợp lệ; đặt `ReentrantLock` ở bean ngoài giúp transaction commit/rollback hoàn tất trước khi nhả khoá trong khi các suất chiếu khác nhau vẫn chạy song song. Cơ chế đã được kiểm chứng bằng các test đa luồng (`CountDownLatch` + `ExecutorService` + `TestRestTemplate`) trong `BookingApiTest` trên 1 suất, 2 suất, lẫn request thanh toán lỗi và huỷ vé đồng thời.

### Cách bạn hoàn tác khi thanh toán lỗi

Trong `BookingTransactionService.createBookingInTx` (`@Transactional`), sau khi kiểm tra tồn tại khách hàng/suất chiếu và kiểm tra đủ ghế, service cập nhật giảm `available_seats` (`saveAndFlush`) rồi mới gọi `PaymentGateway.charge(customerId, totalAmount)`. Khi cổng thanh toán ném `PaymentFailedException` (một `RuntimeException`), Spring tự động rollback toàn bộ database transaction: số ghế `available_seats` của suất chiếu được hoàn tác về giá trị ban đầu và không có dòng `bookings` `CONFIRMED` nào được lưu. `GlobalExceptionHandler` bắt `PaymentFailedException` để trả về HTTP `402 PAYMENT_FAILED` đúng cấu trúc `ApiError`; vì `ReentrantLock` chỉ được nhả sau khi rollback xong nên các request đồng thời kế tiếp vẫn nhìn thấy đúng số ghế còn lại.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp test: `vn.rikkei.cinemabox.booking.BookingApiTest` (trong `src/test/java/vn/rikkei/cinemabox/booking/BookingApiTest.java`, tách riêng khỏi `TuKiemTraTest`):

1. `datVeHopLe_tinhTienDungChoStandardVaGoldLamTronXuong_datHetGhe`: Kiểm tra đặt vé thành công (`201 Created`), cấu trúc `BookingResponse` (`paymentRef` dạng `PAY-...`, `createdAt` `yyyy-MM-dd'T'HH:mm:ss`), khách `GOLD` giảm 10% làm tròn xuống tới đồng (`105 * 0.9 = 94`), đặt hết đúng số ghế cuối cùng (`available_seats = 0`), và đặt vượt trả `409 NOT_ENOUGH_SEATS` không đổi DB.
2. `duLieuKhongHopLe_tra400ValidationFailedVaBadRequest`: Kiểm tra thiếu trường bắt buộc, `quantity = 0`, `quantity = 11` trả `400 VALIDATION_FAILED` kèm `details` đúng tên trường; JSON hỏng hoặc sai kiểu trả `400 BAD_REQUEST` (không trả `500`).
3. `khachHangHoacSuatChieuKhongTonTai_tra404NotFound`: Kiểm tra `customerId` hoặc `showtimeId` không tồn tại trả `404 NOT_FOUND` và không thay đổi dữ liệu.
4. `thanhToanBiTuChoi_tra402VaHoanTacDuLieu`: Kiểm tra khi tổng tiền > `1.000.000` (`FakePaymentGateway` từ chối), API trả `402 PAYMENT_FAILED`, `available_seats` giữ nguyên và không có vé `CONFIRMED` nào được lưu.
5. `huyVeConfirmed_tra200VaHoanTraGhe_huyLaiTra409InvalidState`: Kiểm tra `POST /api/bookings/{id}/cancel` với vé `CONFIRMED` trả `200`, `status = CANCELLED`, giữ `paymentRef` và hoàn ghế; huỷ lại vé đã `CANCELLED` trả `409 INVALID_STATE`; vé không tồn tại trả `404 NOT_FOUND`.
6. `rangBuocCoSoDuLieu_khongChoPhepAvailableSeatsAm`: Kiểm tra trực tiếp `UPDATE showtimes SET available_seats = -1` bị H2 chặn bằng `DataIntegrityViolationException` nhờ ràng buộc `ck_showtimes_available_seats`.
7. `datVeDongThoiMotSuat_banDungSoGheKhongVuotKhongTuChoiNham`: Kiểm tra 20 luồng đặt đồng thời vào 1 suất 20 ghế (mỗi luồng 2 vé) cho ra đúng 10 lần `201`, 10 lần `409 NOT_ENOUGH_SEATS`, `available_seats = 0`, tổng vé `CONFIRMED` khớp số ghế đã trừ và mọi vé đều có `payment_ref`.
8. `datVeDongThoiHaiSuat_khongSuatNaoBanVuotVaSoGheKhopVe`: Kiểm tra 24 luồng đặt đồng thời xen kẽ vào 2 suất chiếu khác nhau (15 ghế và 12 ghế), xác nhận cả hai suất đều không bán vượt và khớp số ghế ban đầu = còn lại + tổng vé `CONFIRMED`.
9. `datVeDongThoiLanThanhToanTuChoi_maTraVeVaDuLieuVanDung`: Kiểm tra 10 luồng đặt đồng thời gồm 5 request hợp lệ (2 ghế, tổng 10 ghế đúng bằng sức chứa) và 5 request vượt hạn mức thanh toán (8 ghế, > 1.000.000 đ), xác nhận cả 5 request hợp lệ đều đặt được `201` (không bị từ chối nhầm), các request vượt hạn mức trả `402`/`409`, và dữ liệu cuối khớp hoàn toàn.
10. `huyVeDongThoiCungMotVe_chiMotLanThanhCongVaHoanGheDungMotLan`: Kiểm tra 5 luồng huỷ đồng thời cùng một vé `CONFIRMED`: chỉ 1 luồng trả `200`, 4 luồng còn lại trả `409 INVALID_STATE`, ghế được hoàn đúng 1 lần.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Vì sao chạy `mvn test` lỗi ngay ở `TuKiemTraTest` và cách khắc phục | Phát hiện dòng `CREATE DATABASE be; use be;` trong `schema.sql` và `use be;` trong `data.sql` khiến H2 không khởi tạo được; đề xuất bỏ các câu lệnh MySQL-only đó và thêm `CONSTRAINT ck_showtimes_available_seats CHECK (available_seats >= 0)` | **Giữ và chỉnh sửa `schema.sql`, `data.sql`**: đã kiểm chứng bằng chạy `mvn test` — `TuKiemTraTest` chuyển từ lỗi khởi tạo sang 2/2 xanh, và test `rangBuocCoSoDuLieu_khongChoPhepAvailableSeatsAm` chứng minh DB tự chặn `available_seats < 0`. |
| 2 | Chọn chiến lược chống oversell khi nhiều người đặt cùng lúc và `FakePaymentGateway` mất ~80 ms | Gợi ý dùng `PESSIMISTIC_WRITE` đơn thuần; sau đó phân tích thêm rủi ro cạn pool kết nối và vượt `LOCK_TIMEOUT=10000` của H2, nên đề xuất tách 2 bean (`BookingService` giữ `ReentrantLock(true)` theo `showtimeId` bọc ngoài `BookingTransactionService` có `@Transactional` + `PESSIMISTIC_WRITE`) | **Giữ phương án tách 2 bean + khoá theo `showtimeId` ngoài transaction**: đảm bảo transaction commit/rollback xong mới nhả khoá và tránh `LOCK_TIMEOUT`. Đã kiểm chứng qua 4 test đồng thời trong `BookingApiTest` (1 suất, 2 suất, lẫn thanh toán lỗi, huỷ vé đồng thời) đều chạy xanh. |
| 3 | Cách tính giảm 10% cho khách `GOLD` làm tròn xuống và xử lý lỗi đầu vào | Gợi ý ban đầu là `Math.floor(baseAmount * 0.9)`, sau đó chuyển sang phép tính nguyên `BigInteger` `(baseAmount * 9) / 10` để tránh sai số dấu phẩy động; và bổ sung handler cho `MethodArgumentNotValidException`, `HttpMessageNotReadableException`, `PaymentFailedException`, `NotEnoughSeatsException`, `InvalidBookingStateException` trong `GlobalExceptionHandler` | **Sửa công thức sang `BigInteger` nguyên và giữ đủ handler lỗi**: tránh sai số `double` và không làm phát sinh `500`. Đã kiểm chứng qua `datVeHopLe_tinhTienDungChoStandardVaGoldLamTronXuong_datHetGhe` (`105 -> 94`) và `duLieuKhongHopLe_tra400ValidationFailedVaBadRequest`. |
| 4 | Có nên trừ ghế trước ngoài transaction rồi bù trừ khi thanh toán lỗi hay không | Phân tích rủi ro nếu trừ ghế tạm thời rồi mới hoàn trả ngoài transaction thì request hợp lệ đến trong lúc chờ 80 ms có thể bị trả `409 NOT_ENOUGH_SEATS` oan | **Bỏ cách trừ tạm ngoài transaction; giữ trừ ghế + `charge` trong cùng critical section & transaction rollback**: đảm bảo request thanh toán lỗi không bao giờ "chiếm chỗ" làm request hợp lệ khác bị 409 oan. Đã kiểm chứng bằng test `datVeDongThoiLanThanhToanTuChoi_maTraVeVaDuLieuVanDung`. |
