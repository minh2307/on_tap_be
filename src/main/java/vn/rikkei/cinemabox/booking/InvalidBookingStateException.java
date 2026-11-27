package vn.rikkei.cinemabox.booking;

/** Ném ra khi thao tác không hợp lệ với trạng thái hiện tại của vé. */
public class InvalidBookingStateException extends RuntimeException {

    public InvalidBookingStateException(String message) {
        super(message);
    }
}
