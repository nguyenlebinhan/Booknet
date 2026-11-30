-- Add the pagination index to an existing MySQL database without changing data.
-- Safe to rerun, including after Hibernate has already created the index.
SET @rating_index_sql = IF(
    EXISTS (SELECT 1 FROM information_schema.statistics
            WHERE table_schema = DATABASE() AND table_name = 'book_ratings'
              AND index_name = 'idx_rating_book_created_id'),
    'SELECT 1',
    'ALTER TABLE book_ratings ADD INDEX idx_rating_book_created_id (book_id, created_at DESC, id DESC)'
);
PREPARE rating_index_stmt FROM @rating_index_sql;
EXECUTE rating_index_stmt;
DEALLOCATE PREPARE rating_index_stmt;
