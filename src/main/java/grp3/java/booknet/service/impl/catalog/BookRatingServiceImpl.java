package grp3.java.booknet.service.impl.catalog;

import grp3.java.booknet.dto.catalog.BookRatingDto;
import grp3.java.booknet.dto.catalog.RatingSummary;
import grp3.java.booknet.entity.book.Book;
import grp3.java.booknet.entity.book_service.BookRating;
import grp3.java.booknet.entity.user.User;
import grp3.java.booknet.exception.account.AccountException;
import grp3.java.booknet.repository.book.BookRepository;
import grp3.java.booknet.repository.book_service.BookRatingRepository;
import grp3.java.booknet.repository.user.UserRepository;
import grp3.java.booknet.service.catalog.BookRatingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookRatingServiceImpl implements BookRatingService {

    private final BookRatingRepository bookRatingRepository;
    private final BookRepository bookRepository;
    private final UserRepository userRepository;

    @Override
    @Transactional(readOnly = true)
    public RatingSummary getRatingSummary(Long bookId) {
        if (bookId == null) {
            return RatingSummary.empty();
        }
        Double avg = bookRatingRepository.getAverageRatingByBookId(bookId);
        long count = bookRatingRepository.countByBook_Id(bookId);
        return RatingSummary.of(avg, count);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, RatingSummary> getRatingSummaries(Collection<Long> bookIds) {
        if (bookIds == null || bookIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Object[]> rows = bookRatingRepository.findAverageRatingsByBookIds(bookIds);
        Map<Long, RatingSummary> result = new HashMap<>();
        for (Object[] row : rows) {
            Long bookId = ((Number) row[0]).longValue();
            Double avg = ((Number) row[1]).doubleValue();
            long count = ((Number) row[2]).longValue();
            result.put(bookId, RatingSummary.of(avg, count));
        }
        // Fill defaults for books with no ratings yet
        for (Long id : bookIds) {
            result.putIfAbsent(id, RatingSummary.empty());
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<BookRatingDto> getBookRatings(Long bookId) {
        if (bookId == null) {
            return Collections.emptyList();
        }
        return bookRatingRepository.findByBook_IdOrderByCreatedAtDesc(bookId).stream()
                .map(this::toDto)
                .collect(Collectors.toList());
    }

    @Override
    public Page<BookRatingDto> getBookRatings(Long bookId, Pageable pageable) {
        Page<BookRating> bookRatings = bookRatingRepository.findByBook_IdOrderByCreatedAtDesc(bookId,pageable);
        if(bookRatings.isEmpty()){
            throw new RuntimeException("Book not found");
        }
        return bookRatings.map(this::toDto);

    }

    @Override
    @Transactional(readOnly = true)
    public Optional<BookRatingDto> getUserRating(Long bookId, Long userId) {
        if (bookId == null || userId == null) {
            return Optional.empty();
        }
        return bookRatingRepository.findByBook_IdAndUser_Id(bookId, userId)
                .map(this::toDto);
    }

    @Override
    @Transactional
    public void rateBook(Long userId, Long bookId, int rating, String comment) {
        if (userId == null) {
            throw new AccountException(HttpStatus.UNAUTHORIZED, "User must be logged in to rate a book");
        }
        if (rating < 1 || rating > 5) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "Rating must be between 1 and 5 stars");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AccountException(HttpStatus.NOT_FOUND, "User not found"));
        Book book = bookRepository.findById(bookId)
                .orElseThrow(() -> new AccountException(HttpStatus.NOT_FOUND, "Book not found"));

        Optional<BookRating> existingOpt = bookRatingRepository.findByBook_IdAndUser_Id(bookId, userId);
        if (existingOpt.isPresent()) {
            BookRating existing = existingOpt.get();
            existing.setRating(rating);
            existing.setComment(comment != null && !comment.isBlank() ? comment.trim() : null);
            bookRatingRepository.save(existing);
            log.info("Updated rating for book {} by user {}: {} stars", bookId, userId, rating);
        } else {
            BookRating newRating = BookRating.builder()
                    .user(user)
                    .book(book)
                    .rating(rating)
                    .comment(comment != null && !comment.isBlank() ? comment.trim() : null)
                    .build();
            bookRatingRepository.save(newRating);
            log.info("Saved new rating for book {} by user {}: {} stars", bookId, userId, rating);
        }
    }

    @Override
    @Transactional
    public void deleteRating(Long userId, Long bookId) {
        if (userId == null || bookId == null) {
            return;
        }
        bookRatingRepository.deleteByBook_IdAndUser_Id(bookId, userId);
        log.info("Deleted rating for book {} by user {}", bookId, userId);
    }

    private BookRatingDto toDto(BookRating entity) {
        User user = entity.getUser();
        String userName = user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : "Reader";
        return new BookRatingDto(
                entity.getId(),
                user.getId(),
                userName,
                user.getAvatarUrl(),
                entity.getRating(),
                entity.getComment(),
                entity.getCreatedAt()
        );
    }
}
