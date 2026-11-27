-- F1. Lệnh CREATE TABLE reviews (xem đề). Chỉ tạo bảng reviews, không sửa bảng có sẵn.
use be;

create table reviews (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    customer_id BIGINT NOT NULL,
        movie_id bigint not null ,
            rating integer not null CHECK (rating >= 1 AND rating <= 5),
        content varchar(500),
        created_at timestamp not null DEFAULT current_timestamp,
    CONSTRAINT fk_customer FOREIGN KEY (customer_id) REFERENCES customers (id),
    CONSTRAINT fk_movie FOREIGN KEY (movie_id) REFERENCES movies (id)
) ;

# CREATE TABLE reviews (
#                          id          BIGINT AUTO_INCREMENT PRIMARY KEY,
#                          customer_id BIGINT       NOT NULL,
#                          movie_id    BIGINT       NOT NULL,
#                          rating      INT          NOT NULL,
#                          content     VARCHAR(500),
#                          created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
#                          CONSTRAINT fk_reviews_customer FOREIGN KEY (customer_id) REFERENCES customers (id),
#                          CONSTRAINT fk_reviews_movie    FOREIGN KEY (movie_id)    REFERENCES movies (id),
#                          CONSTRAINT ck_reviews_rating   CHECK (rating BETWEEN 1 AND 5),
#                          CONSTRAINT uq_reviews_customer_movie UNIQUE (customer_id, movie_id)
# );