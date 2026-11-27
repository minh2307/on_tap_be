package vn.rikkei.cinemabox.booking;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;

/**
 * Điều phối đặt vé và huỷ vé an toàn khi nhiều request đồng thời.
 * Tuần tự hoá theo từng showtimeId bên ngoài transaction để transaction commit/rollback xong
 * mới nhả khoá, tránh cạn pool kết nối và tránh lỗi LOCK_TIMEOUT của H2.
 */
@Service
public class BookingService {

    private final BookingTransactionService bookingTransactionService;
    private final BookingRepository bookingRepository;
    private final ConcurrentMap<Long, ReentrantLock> showtimeLocks = new ConcurrentHashMap<>();

    public BookingService(
            BookingTransactionService bookingTransactionService,
            BookingRepository bookingRepository) {
        this.bookingTransactionService = bookingTransactionService;
        this.bookingRepository = bookingRepository;
    }

    /** Đặt vé an toàn cho một suất chiếu, có khoá theo showtimeId. */
    public BookingResponse createBooking(CreateBookingRequest request) {
        ReentrantLock lock = lockForShowtime(request.showtimeId());
        lock.lock();
        try {
            return bookingTransactionService.createBookingInTx(request);
        } finally {
            lock.unlock();
        }
    }

    /** Huỷ vé CONFIRMED và trả lại ghế, tuần tự hoá theo showtimeId của vé. */
    public BookingResponse cancelBooking(Long bookingId) {
        Long showtimeId = bookingRepository.findShowtimeIdById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + bookingId));

        ReentrantLock lock = lockForShowtime(showtimeId);
        lock.lock();
        try {
            return bookingTransactionService.cancelBookingInTx(bookingId);
        } finally {
            lock.unlock();
        }
    }

    private ReentrantLock lockForShowtime(Long showtimeId) {
        return showtimeLocks.computeIfAbsent(showtimeId, id -> new ReentrantLock(true));
    }
}
