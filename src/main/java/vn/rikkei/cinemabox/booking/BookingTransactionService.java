package vn.rikkei.cinemabox.booking;

import java.math.BigInteger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Thực thi các thao tác đặt vé và huỷ vé bên trong một database transaction.
 * Tách khỏi {@link BookingService} để đảm bảo transaction commit/rollback xong
 * trước khi nhả khoá theo suất chiếu.
 */
@Service
public class BookingTransactionService {

    private static final String STATUS_CONFIRMED = "CONFIRMED";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String LEVEL_GOLD = "GOLD";

    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final BookingRepository bookingRepository;
    private final PaymentGateway paymentGateway;

    public BookingTransactionService(
            CustomerRepository customerRepository,
            ShowtimeRepository showtimeRepository,
            BookingRepository bookingRepository,
            PaymentGateway paymentGateway) {
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.bookingRepository = bookingRepository;
        this.paymentGateway = paymentGateway;
    }

    /** Đặt vé trong transaction: trừ ghế, thanh toán và lưu vé CONFIRMED; rollback nếu thanh toán lỗi. */
    @Transactional
    public BookingResponse createBookingInTx(CreateBookingRequest request) {
        Customer customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy khách hàng id=" + request.customerId()));

        Showtime showtime = showtimeRepository.findByIdForUpdate(request.showtimeId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + request.showtimeId()));

        int quantity = request.quantity();
        if (showtime.getAvailableSeats() < quantity) {
            throw new NotEnoughSeatsException(
                    "Suất chiếu id=" + showtime.getId() + " không đủ ghế (còn "
                            + showtime.getAvailableSeats() + ", yêu cầu " + quantity + ")");
        }

        long totalAmount = calculateTotalAmount(showtime.getPrice(), quantity, customer.getMemberLevel());

        // Ghi nhận trừ ghế trước khi gọi cổng thanh toán; nếu cổng ném PaymentFailedException,
        // Spring @Transactional sẽ tự rollback thay đổi ghế về nguyên trạng.
        showtime.setAvailableSeats(showtime.getAvailableSeats() - quantity);
        showtimeRepository.saveAndFlush(showtime);

        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);

        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(quantity);
        booking.setTotalAmount(totalAmount);
        booking.setStatus(STATUS_CONFIRMED);
        booking.setPaymentRef(paymentRef);

        Booking saved = bookingRepository.saveAndFlush(booking);
        return BookingResponse.from(saved);
    }

    /** Huỷ vé CONFIRMED trong transaction: chuyển CANCELLED và hoàn trả ghế cho suất chiếu. */
    @Transactional
    public BookingResponse cancelBookingInTx(Long bookingId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + bookingId));

        if (!STATUS_CONFIRMED.equals(booking.getStatus())) {
            throw new InvalidBookingStateException(
                    "Chỉ có thể huỷ vé CONFIRMED; trạng thái hiện tại là " + booking.getStatus());
        }

        Showtime showtime = showtimeRepository.findByIdForUpdate(booking.getShowtime().getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + booking.getShowtime().getId()));

        booking.setStatus(STATUS_CANCELLED);
        showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());

        showtimeRepository.saveAndFlush(showtime);
        Booking saved = bookingRepository.saveAndFlush(booking);
        return BookingResponse.from(saved);
    }

    private static long calculateTotalAmount(long unitPrice, int quantity, String memberLevel) {
        long baseAmount = Math.multiplyExact(unitPrice, (long) quantity);
        if (LEVEL_GOLD.equalsIgnoreCase(memberLevel)) {
            return BigInteger.valueOf(baseAmount)
                    .multiply(BigInteger.valueOf(9))
                    .divide(BigInteger.TEN)
                    .longValueExact();
        }
        return baseAmount;
    }
}
