-- I3. Vé đã xác nhận của khách an.nguyen@example.com (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
use be;
SELECT
    b.id,
    m.title,
    s.start_time,
    b.quantity,
    b.total_amount
FROM be.bookings b
         JOIN be.showtimes s ON s.id = b.showtime_id
         JOIN be.movies m ON m.id = s.movie_id
WHERE b.status = 'CONFIRMED'
  AND b.customer_id = (
    SELECT id FROM be.customers WHERE email = 'an.nguyen@example.com'
)
ORDER BY s.start_time ASC;