package grp3.java.booknet.controller.catalog;

import grp3.java.booknet.dto.catalog.BookRatingForm;
import grp3.java.booknet.exception.account.AccountException;
import grp3.java.booknet.security.principal.AccountPrincipal;
import grp3.java.booknet.service.catalog.BookRatingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Slf4j
@Controller
@RequestMapping("/catalog/{bookId:\\d+}")
@RequiredArgsConstructor
public class BookRatingController {

    private final BookRatingService bookRatingService;

    @PostMapping("/rate")
    @PreAuthorize("isAuthenticated()")
    public String rateBook(
            @PathVariable Long bookId,
            @Valid @ModelAttribute("ratingForm") BookRatingForm form,
            BindingResult bindingResult,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {
            redirectAttributes.addFlashAttribute("ratingForm", form);
            redirectAttributes.addFlashAttribute("org.springframework.validation.BindingResult.ratingForm", bindingResult);
            String errorMsg = bindingResult.getAllErrors().getFirst().getDefaultMessage();
            redirectAttributes.addFlashAttribute("ratingErrorMessage", errorMsg);
            return "redirect:/catalog/" + bookId + "#tab-reviews";
        }

        try {
            Long userId = AccountPrincipal.id(authentication);
            bookRatingService.rateBook(userId, bookId, form.getRating(), form.getComment());
            redirectAttributes.addFlashAttribute("ratingSuccessMessage", "Thank you! Your rating has been submitted.");
        } catch (AccountException e) {
            redirectAttributes.addFlashAttribute("ratingForm", form);
            redirectAttributes.addFlashAttribute("ratingErrorMessage", e.getMessage());
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("ratingForm", form);
            log.error("Error submitting rating for book {} by user {}", bookId, authentication.getName(), e);
            redirectAttributes.addFlashAttribute("ratingErrorMessage", "Unable to submit your rating at this moment.");
        }

        return "redirect:/catalog/" + bookId + "#tab-reviews";
    }

    @PostMapping("/rate/delete")
    @PreAuthorize("isAuthenticated()")
    public String deleteRating(
            @PathVariable Long bookId,
            Authentication authentication,
            RedirectAttributes redirectAttributes) {

        try {
            Long userId = AccountPrincipal.id(authentication);
            bookRatingService.deleteRating(userId, bookId);
            redirectAttributes.addFlashAttribute("ratingSuccessMessage", "Your rating has been removed.");
        } catch (Exception e) {
            log.error("Error deleting rating for book {} by user {}", bookId, authentication.getName(), e);
            redirectAttributes.addFlashAttribute("ratingErrorMessage", "Unable to remove your rating.");
        }

        return "redirect:/catalog/" + bookId + "#tab-reviews";
    }
}
