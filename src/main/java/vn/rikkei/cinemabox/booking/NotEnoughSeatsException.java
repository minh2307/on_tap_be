package vn.rikkei.cinemabox.booking;

/** Ném ra khi suất chiếu không còn đủ số ghế trống cho yêu cầu đặt vé. */
public class NotEnoughSeatsException extends RuntimeException {

    public NotEnoughSeatsException(String message) {
        super(message);
    }
}
