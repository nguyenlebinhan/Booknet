package grp3.java.booknet.repository.book_service;

import grp3.java.booknet.entity.book_service.BookRating;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.EntityGraph;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface BookRatingRepository extends JpaRepository<BookRating, Long> {

    Optional<BookRating> findByBook_IdAndUser_Id(Long bookId, Long userId);

    @EntityGraph(attributePaths = "user")
    Page<BookRating> findByBook_Id(Long bookId, Pageable pageable);

    long countByBook_Id(Long bookId);

    @Query("SELECT AVG(r.rating) FROM BookRating r WHERE r.book.id = :bookId")
    Double getAverageRatingByBookId(@Param("bookId") Long bookId);

    @Query("SELECT r.book.id, AVG(r.rating), COUNT(r) FROM BookRating r WHERE r.book.id IN :bookIds GROUP BY r.book.id")
    List<Object[]> findAverageRatingsByBookIds(@Param("bookIds") Collection<Long> bookIds);

    void deleteByBook_IdAndUser_Id(Long bookId, Long userId);

    boolean existsByBook_IdAndUser_Id(Long bookId, Long userId);
}
