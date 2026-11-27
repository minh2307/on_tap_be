package vn.rikkei.cinemabox.common;

/** Ném ra khi dữ liệu duy nhất (như email) đã tồn tại trong hệ thống. */
public class DuplicateException extends RuntimeException {

    public DuplicateException(String message) {
        super(message);
    }
}
