package grp3.java.booknet.controller.catalog;

import grp3.java.booknet.dto.catalog.BookRatingDto;
import grp3.java.booknet.dto.catalog.BookRatingForm;
import grp3.java.booknet.dto.catalog.RatingSummary;
import grp3.java.booknet.enums.book_service.ReservationStatus;
import grp3.java.booknet.repository.book_service.ReservationRepository;
import grp3.java.booknet.repository.user.UserRepository;
import grp3.java.booknet.security.dto.CustomUserDetails;
import grp3.java.booknet.security.principal.CustomOAuth2User;
import grp3.java.booknet.service.admin.CirculationPolicyService;
import grp3.java.booknet.service.catalog.BookDetailsService;
import grp3.java.booknet.service.catalog.BookRatingService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;
import java.util.Optional;

/** Public Book details & shelf location (UC08). Open to guests; staff also see unpublished books. */
@Controller
@RequiredArgsConstructor
public class BookDetailsController {
    private final BookDetailsService details;
    private final ReservationRepository reservationRepository;
    private final UserRepository userRepository;
    private final grp3.java.booknet.service.borrowing.FavoriteBookService favoriteBookService;
    private final CirculationPolicyService policyService;
    private final BookRatingService bookRatingService;

    @GetMapping("/catalog/{id:\\d+}")
    public String details(@PathVariable Long id,
                          @RequestParam(defaultValue = "0") int reviewPage,
                          @RequestParam(defaultValue = "false") boolean reviewsOpen,
                          Authentication authentication, Model model) {
        Long userId = resolveUserId(authentication);
        model.addAttribute("book", details.details(id, isStaff(authentication)));
        model.addAttribute("alreadyReserved", isAlreadyReserved(id, userId, authentication));
        model.addAttribute("isFavorite", userId != null && favoriteBookService.isFavorite(userId, id));
        model.addAttribute("policy", policyService.getPolicy());
        model.addAttribute("activePage", "catalog");

        RatingSummary ratingSummary = bookRatingService.getRatingSummary(id);
        model.addAttribute("ratingSummary", ratingSummary);
        int lastPage = (int) Math.max(0, (ratingSummary.totalRatings() - 1) / 5);
        int pageNumber = Math.min(Math.max(0, reviewPage), lastPage);
        var reviewsPage = bookRatingService.getBookRatings(id, PageRequest.of(pageNumber, 5,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
        model.addAttribute("reviewsPage", reviewsPage);
        model.addAttribute("reviews", reviewsPage.getContent());
        model.addAttribute("reviewsOpen", reviewsOpen || model.containsAttribute("ratingSuccessMessage")
                || model.containsAttribute("ratingErrorMessage"));

        Optional<BookRatingDto> userRatingOpt = Optional.empty();
        if (userId != null) {
            userRatingOpt = bookRatingService.getUserRating(id, userId);
            model.addAttribute("userRating", userRatingOpt.orElse(null));
        } else {
            model.addAttribute("userRating", null);
        }

        if (!model.containsAttribute("ratingForm")) {
            BookRatingForm form = userRatingOpt
                    .map(r -> new BookRatingForm(r.rating(), r.comment()))
                    .orElseGet(() -> new BookRatingForm(5, ""));
            model.addAttribute("ratingForm", form);
        }

        return "catalog/details";
    }

    private boolean isAlreadyReserved(Long bookId, Long userId, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || isStaff(authentication) || userId == null) {
            return false;
        }
        return reservationRepository.existsByMember_IdAndBook_IdAndStatusIn(
                userId, bookId, List.of(ReservationStatus.PENDING, ReservationStatus.READY));
    }

    private Long resolveUserId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated() || isStaff(authentication)) {
            return null;
        }
        if (authentication.getPrincipal() instanceof CustomUserDetails local) {
            return local.getId();
        } else if (authentication.getPrincipal() instanceof CustomOAuth2User oauth) {
            return oauth.getId();
        } else if (authentication.getName() != null) {
            return userRepository.findIdByEmail(authentication.getName()).orElse(null);
        }
        return null;
    }

    private static boolean isStaff(Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_LIBRARIAN".equals(a.getAuthority()) || "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
