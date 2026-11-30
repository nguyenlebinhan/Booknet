package grp3.java.booknet.dto.catalog;

import java.time.LocalDateTime;

public record BookRatingDto(
        Long id,
        Long userId,
        String userName,
        String userAvatarUrl,
        int rating,
        String comment,
        LocalDateTime createdAt
) {
}
