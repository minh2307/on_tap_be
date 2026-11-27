package vn.rikkei.cinemabox.booking;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.movie.Movie;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.Room;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Kiểm thử tự động cho API đặt vé và huỷ vé (Mục 4.3.1 – 4.3.4),
 * tách biệt khỏi TuKiemTraTest và tự dọn dữ liệu sau mỗi test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingApiTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> createdShowtimeIds = new ArrayList<>();
    private final List<Long> createdCustomerIds = new ArrayList<>();

    @AfterEach
    void cleanupTestData() {
        for (Long showtimeId : createdShowtimeIds) {
            jdbcTemplate.update("DELETE FROM bookings WHERE showtime_id = ?", showtimeId);
            showtimeRepository.deleteById(showtimeId);
        }
        createdShowtimeIds.clear();

        for (Long customerId : createdCustomerIds) {
            jdbcTemplate.update("DELETE FROM bookings WHERE customer_id = ?", customerId);
            customerRepository.deleteById(customerId);
        }
        createdCustomerIds.clear();
    }

    @Test
    void datVeHopLe_tinhTienDungChoStandardVaGoldLamTronXuong_datHetGhe() {
        Customer standard = createCustomer("STANDARD");
        Customer gold = createCustomer("GOLD");
        Showtime showtime = createShowtime(105L, 4);

        ResponseEntity<JsonNode> stdRes = postBooking(standard.getId(), showtime.getId(), 2);
        assertEquals(HttpStatus.CREATED, stdRes.getStatusCode());
        JsonNode stdBody = stdRes.getBody();
        assertNotNull(stdBody);
        assertEquals(standard.getId(), stdBody.get("customerId").asLong());
        assertEquals(showtime.getId(), stdBody.get("showtimeId").asLong());
        assertEquals(2, stdBody.get("quantity").asInt());
        assertEquals(210L, stdBody.get("totalAmount").asLong());
        assertEquals("CONFIRMED", stdBody.get("status").asText());
        assertTrue(stdBody.get("paymentRef").asText().startsWith("PAY-"));
        assertTrue(stdBody.get("createdAt").asText().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}"));

        // GOLD giảm 10% làm tròn xuống: 105 * 1 * 0.9 = 94.5 -> 94
        ResponseEntity<JsonNode> goldRes = postBooking(gold.getId(), showtime.getId(), 1);
        assertEquals(HttpStatus.CREATED, goldRes.getStatusCode());
        assertEquals(94L, goldRes.getBody().get("totalAmount").asLong());

        // Đặt đúng 1 ghế cuối cùng
        ResponseEntity<JsonNode> lastRes = postBooking(standard.getId(), showtime.getId(), 1);
        assertEquals(HttpStatus.CREATED, lastRes.getStatusCode());
        assertEquals(0, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        // Đặt thêm 1 ghế khi đã hết -> 409 NOT_ENOUGH_SEATS, dữ liệu giữ nguyên
        ResponseEntity<JsonNode> overRes = postBooking(standard.getId(), showtime.getId(), 1);
        assertEquals(HttpStatus.CONFLICT, overRes.getStatusCode());
        assertEquals("NOT_ENOUGH_SEATS", overRes.getBody().get("error").asText());
        assertEquals(0, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());
        assertEquals(3, bookingRepository.findByShowtimeId(showtime.getId()).size());
    }

    @Test
    void duLieuKhongHopLe_tra400ValidationFailedVaBadRequest() {
        ResponseEntity<JsonNode> missingFields = postRawJson("{}");
        assertEquals(HttpStatus.BAD_REQUEST, missingFields.getStatusCode());
        assertEquals("VALIDATION_FAILED", missingFields.getBody().get("error").asText());
        assertEquals(3, missingFields.getBody().get("details").size());

        ResponseEntity<JsonNode> qtyZero = postBooking(1L, 1L, 0);
        assertEquals(HttpStatus.BAD_REQUEST, qtyZero.getStatusCode());
        assertEquals("VALIDATION_FAILED", qtyZero.getBody().get("error").asText());
        assertEquals("quantity", qtyZero.getBody().get("details").get(0).get("field").asText());

        ResponseEntity<JsonNode> qtyTooLarge = postBooking(1L, 1L, 11);
        assertEquals(HttpStatus.BAD_REQUEST, qtyTooLarge.getStatusCode());
        assertEquals("VALIDATION_FAILED", qtyTooLarge.getBody().get("error").asText());

        ResponseEntity<JsonNode> brokenJson = postRawJson("{invalid-json");
        assertEquals(HttpStatus.BAD_REQUEST, brokenJson.getStatusCode());
        assertEquals("BAD_REQUEST", brokenJson.getBody().get("error").asText());

        ResponseEntity<JsonNode> wrongType = postRawJson("{\"customerId\":1,\"showtimeId\":1,\"quantity\":\"abc\"}");
        assertEquals(HttpStatus.BAD_REQUEST, wrongType.getStatusCode());
        assertEquals("BAD_REQUEST", wrongType.getBody().get("error").asText());
    }

    @Test
    void khachHangHoacSuatChieuKhongTonTai_tra404NotFound() {
        Customer customer = createCustomer("STANDARD");
        Showtime showtime = createShowtime(80_000L, 10);

        ResponseEntity<JsonNode> missingCustomer = postBooking(999_999L, showtime.getId(), 2);
        assertEquals(HttpStatus.NOT_FOUND, missingCustomer.getStatusCode());
        assertEquals("NOT_FOUND", missingCustomer.getBody().get("error").asText());

        ResponseEntity<JsonNode> missingShowtime = postBooking(customer.getId(), 999_999L, 2);
        assertEquals(HttpStatus.NOT_FOUND, missingShowtime.getStatusCode());
        assertEquals("NOT_FOUND", missingShowtime.getBody().get("error").asText());

        assertEquals(10, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());
        assertTrue(bookingRepository.findByShowtimeId(showtime.getId()).isEmpty());
    }

    @Test
    void thanhToanBiTuChoi_tra402VaHoanTacDuLieu() {
        Customer standard = createCustomer("STANDARD");
        Showtime showtime = createShowtime(600_000L, 10);

        // 2 * 600.000 = 1.200.000 > hạn mức 1.000.000 của FakePaymentGateway -> ném PaymentFailedException
        ResponseEntity<JsonNode> res = postBooking(standard.getId(), showtime.getId(), 2);

        assertEquals(HttpStatus.PAYMENT_REQUIRED, res.getStatusCode());
        assertEquals("PAYMENT_FAILED", res.getBody().get("error").asText());
        assertEquals(10, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());
        assertTrue(bookingRepository.findByShowtimeId(showtime.getId()).isEmpty());
    }

    @Test
    void huyVeConfirmed_tra200VaHoanTraGhe_huyLaiTra409InvalidState() {
        Customer standard = createCustomer("STANDARD");
        Showtime showtime = createShowtime(80_000L, 10);

        ResponseEntity<JsonNode> created = postBooking(standard.getId(), showtime.getId(), 3);
        assertEquals(HttpStatus.CREATED, created.getStatusCode());
        long bookingId = created.getBody().get("id").asLong();
        String paymentRef = created.getBody().get("paymentRef").asText();
        assertEquals(7, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        ResponseEntity<JsonNode> cancelled = restTemplate.postForEntity(
                "/api/bookings/" + bookingId + "/cancel", null, JsonNode.class);
        assertEquals(HttpStatus.OK, cancelled.getStatusCode());
        JsonNode cancelBody = cancelled.getBody();
        assertEquals(bookingId, cancelBody.get("id").asLong());
        assertEquals(standard.getId(), cancelBody.get("customerId").asLong());
        assertEquals(showtime.getId(), cancelBody.get("showtimeId").asLong());
        assertEquals(3, cancelBody.get("quantity").asInt());
        assertEquals(240_000L, cancelBody.get("totalAmount").asLong());
        assertEquals("CANCELLED", cancelBody.get("status").asText());
        assertEquals(paymentRef, cancelBody.get("paymentRef").asText());
        assertEquals(10, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        ResponseEntity<JsonNode> cancelAgain = restTemplate.postForEntity(
                "/api/bookings/" + bookingId + "/cancel", null, JsonNode.class);
        assertEquals(HttpStatus.CONFLICT, cancelAgain.getStatusCode());
        assertEquals("INVALID_STATE", cancelAgain.getBody().get("error").asText());
        assertEquals(10, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        ResponseEntity<JsonNode> missing = restTemplate.postForEntity(
                "/api/bookings/999999/cancel", null, JsonNode.class);
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());
        assertEquals("NOT_FOUND", missing.getBody().get("error").asText());
    }

    @Test
    void rangBuocCoSoDuLieu_khongChoPhepAvailableSeatsAm() {
        Showtime showtime = createShowtime(80_000L, 5);
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("UPDATE showtimes SET available_seats = -1 WHERE id = ?", showtime.getId()));
        assertEquals(5, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());
    }

    @Test
    void datVeDongThoiMotSuat_banDungSoGheKhongVuotKhongTuChoiNham() throws Exception {
        Customer customer = createCustomer("STANDARD");
        int initialSeats = 20;
        Showtime showtime = createShowtime(50_000L, initialSeats);

        int threads = 20;
        List<ResponseEntity<JsonNode>> responses = runConcurrentBookings(threads, i ->
                () -> postBooking(customer.getId(), showtime.getId(), 2));

        long createdCount = responses.stream().filter(r -> r.getStatusCode() == HttpStatus.CREATED).count();
        long notEnoughCount = responses.stream()
                .filter(r -> r.getStatusCode() == HttpStatus.CONFLICT
                        && "NOT_ENOUGH_SEATS".equals(r.getBody().get("error").asText()))
                .count();

        assertEquals(10, createdCount);
        assertEquals(10, notEnoughCount);
        assertShowtimeConsistency(showtime.getId(), initialSeats, 0);
    }

    @Test
    void datVeDongThoiHaiSuat_khongSuatNaoBanVuotVaSoGheKhopVe() throws Exception {
        Customer customer = createCustomer("GOLD");
        Showtime s1 = createShowtime(50_000L, 15);
        Showtime s2 = createShowtime(60_000L, 12);

        List<ResponseEntity<JsonNode>> responses = runConcurrentBookings(24, i -> {
            long targetShowtimeId = (i % 2 == 0) ? s1.getId() : s2.getId();
            return () -> postBooking(customer.getId(), targetShowtimeId, 2);
        });

        long totalCreated = responses.stream().filter(r -> r.getStatusCode() == HttpStatus.CREATED).count();
        long totalNotEnough = responses.stream()
                .filter(r -> r.getStatusCode() == HttpStatus.CONFLICT
                        && "NOT_ENOUGH_SEATS".equals(r.getBody().get("error").asText()))
                .count();

        assertEquals(13, totalCreated); // s1 bán 7 lần (14 ghế), s2 bán 6 lần (12 ghế)
        assertEquals(11, totalNotEnough);
        assertShowtimeConsistency(s1.getId(), 15, 1);
        assertShowtimeConsistency(s2.getId(), 12, 0);
    }

    @Test
    void datVeDongThoiLanThanhToanTuChoi_maTraVeVaDuLieuVanDung() throws Exception {
        Customer standard = createCustomer("STANDARD");
        int initialSeats = 10;
        // qty=2 -> 300.000 (thành công); qty=8 -> 1.200.000 (FakePaymentGateway từ chối 402)
        Showtime showtime = createShowtime(150_000L, initialSeats);

        List<Callable<TaggedResponse>> tasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            tasks.add(() -> new TaggedResponse(2, postBooking(standard.getId(), showtime.getId(), 2)));
            tasks.add(() -> new TaggedResponse(8, postBooking(standard.getId(), showtime.getId(), 8)));
        }

        List<TaggedResponse> results = executeConcurrently(tasks);

        List<TaggedResponse> validRequests = results.stream().filter(r -> r.quantity == 2).toList();
        List<TaggedResponse> failingRequests = results.stream().filter(r -> r.quantity == 8).toList();

        // Tất cả 5 request hợp lệ (tổng 10 ghế <= 10) phải thành công 201, không bị từ chối nhầm vì request lỗi
        for (TaggedResponse r : validRequests) {
            assertEquals(HttpStatus.CREATED, r.response.getStatusCode());
        }
        // Các request thanh toán lỗi phải trả 402 PAYMENT_FAILED (hoặc 409 nếu lúc đó không còn đủ 8 ghế)
        for (TaggedResponse r : failingRequests) {
            HttpStatus status = HttpStatus.valueOf(r.response.getStatusCode().value());
            String errorCode = r.response.getBody().get("error").asText();
            assertTrue(
                    (status == HttpStatus.PAYMENT_REQUIRED && "PAYMENT_FAILED".equals(errorCode))
                            || (status == HttpStatus.CONFLICT && "NOT_ENOUGH_SEATS".equals(errorCode)),
                    "Trạng thái bất ngờ cho request lỗi thanh toán: " + status + " / " + errorCode);
        }

        assertShowtimeConsistency(showtime.getId(), initialSeats, 0);
    }

    @Test
    void huyVeDongThoiCungMotVe_chiMotLanThanhCongVaHoanGheDungMotLan() throws Exception {
        Customer standard = createCustomer("STANDARD");
        Showtime showtime = createShowtime(50_000L, 5);
        ResponseEntity<JsonNode> created = postBooking(standard.getId(), showtime.getId(), 5);
        long bookingId = created.getBody().get("id").asLong();

        List<ResponseEntity<JsonNode>> responses = runConcurrentBookings(5, i ->
                () -> restTemplate.postForEntity("/api/bookings/" + bookingId + "/cancel", null, JsonNode.class));

        long okCount = responses.stream().filter(r -> r.getStatusCode() == HttpStatus.OK).count();
        long invalidStateCount = responses.stream()
                .filter(r -> r.getStatusCode() == HttpStatus.CONFLICT
                        && "INVALID_STATE".equals(r.getBody().get("error").asText()))
                .count();

        assertEquals(1, okCount);
        assertEquals(4, invalidStateCount);
        assertEquals(5, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());
    }

    private void assertShowtimeConsistency(Long showtimeId, int initialSeats, int expectedAvailableSeats) {
        Showtime refreshed = showtimeRepository.findById(showtimeId).orElseThrow();
        assertEquals(expectedAvailableSeats, refreshed.getAvailableSeats());
        assertTrue(refreshed.getAvailableSeats() >= 0);

        List<Booking> bookings = bookingRepository.findByShowtimeId(showtimeId);
        List<Booking> confirmed = bookings.stream().filter(b -> "CONFIRMED".equals(b.getStatus())).toList();
        int soldSeats = confirmed.stream().mapToInt(Booking::getQuantity).sum();
        assertEquals(initialSeats, refreshed.getAvailableSeats() + soldSeats);
        for (Booking b : confirmed) {
            assertNotNull(b.getPaymentRef());
            assertTrue(b.getPaymentRef().startsWith("PAY-"));
        }
    }

    private ResponseEntity<JsonNode> postBooking(Long customerId, Long showtimeId, Integer quantity) {
        return restTemplate.postForEntity(
                "/api/bookings",
                Map.of("customerId", customerId, "showtimeId", showtimeId, "quantity", quantity),
                JsonNode.class);
    }

    private ResponseEntity<JsonNode> postRawJson(String rawJson) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.postForEntity("/api/bookings", new HttpEntity<>(rawJson, headers), JsonNode.class);
    }

    private Customer createCustomer(String memberLevel) {
        Customer c = new Customer();
        c.setFullName("Test " + memberLevel);
        c.setEmail("test-" + UUID.randomUUID() + "@example.com");
        c.setPhone("0901234567");
        c.setMemberLevel(memberLevel);
        c.setCreatedAt(LocalDateTime.now());
        Customer saved = customerRepository.saveAndFlush(c);
        createdCustomerIds.add(saved.getId());
        return saved;
    }

    private Showtime createShowtime(long price, int availableSeats) {
        Movie movie = movieRepository.findById(1L).orElseThrow();
        Room room = roomRepository.findById(1L).orElseThrow();
        Showtime s = new Showtime();
        s.setMovie(movie);
        s.setRoom(room);
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 19, 0));
        s.setPrice(price);
        s.setAvailableSeats(availableSeats);
        Showtime saved = showtimeRepository.saveAndFlush(s);
        createdShowtimeIds.add(saved.getId());
        return saved;
    }

    private <T> List<T> runConcurrentBookings(int count, java.util.function.IntFunction<Callable<T>> factory)
            throws Exception {
        List<Callable<T>> tasks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            tasks.add(factory.apply(i));
        }
        return executeConcurrently(tasks);
    }

    private <T> List<T> executeConcurrently(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        try {
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return task.call();
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            List<T> results = Collections.synchronizedList(new ArrayList<>());
            for (Future<T> f : futures) {
                results.add(f.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private record TaggedResponse(int quantity, ResponseEntity<JsonNode> response) {
    }
}
