-- I2. Suất chiếu ngày 05/12/2026 còn từ 20 ghế (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
USE be;
SELECT m.title, r.name, s.start_time, s.available_seats FROM showtimes s
           join be.movies m on m.id = s.movie_id
                 join be.rooms r on s.room_id = r.id
    WHERE start_time > '2026-12-04'
  AND start_time < '2026-12-06'
AND available_seats >= 20
order by start_time desc, r.name asc ;

