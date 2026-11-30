package grp3.java.booknet.service.catalog;

import grp3.java.booknet.dto.catalog.BookRatingDto;
import grp3.java.booknet.dto.catalog.RatingSummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface BookRatingService {

    RatingSummary getRatingSummary(Long bookId);

    Map<Long, RatingSummary> getRatingSummaries(Collection<Long> bookIds);

    List<BookRatingDto> getBookRatings(Long bookId);

    Page<BookRatingDto> getBookRatings(Long bookId, Pageable pageable);

    Optional<BookRatingDto> getUserRating(Long bookId, Long userId);

    void rateBook(Long userId, Long bookId, int rating, String comment);

    void deleteRating(Long userId, Long bookId);
}
