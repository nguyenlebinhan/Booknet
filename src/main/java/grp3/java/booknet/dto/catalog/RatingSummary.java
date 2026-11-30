package grp3.java.booknet.dto.catalog;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record RatingSummary(
        double averageRating,
        long totalRatings,
        int roundedRating
) {
    public static RatingSummary of(Double avg, long count) {
        if (avg == null || count == 0) {
            return new RatingSummary(0.0, 0, 0);
        }
        double roundedOneDecimal = BigDecimal.valueOf(avg)
                .setScale(1, RoundingMode.HALF_UP)
                .doubleValue();
        int roundedInt = (int) Math.round(avg);
        return new RatingSummary(roundedOneDecimal, count, Math.max(0, Math.min(5, roundedInt)));
    }

    public static RatingSummary empty() {
        return new RatingSummary(0.0, 0, 0);
    }
}
