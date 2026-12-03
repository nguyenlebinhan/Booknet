package grp3.java.booknet.controller.member;

import grp3.java.booknet.config.payos.PayOsProperties;
import grp3.java.booknet.dto.member.MemberFineDto;
import grp3.java.booknet.entity.book_service.Fine;
import grp3.java.booknet.enums.book_service.FineStatus;
import grp3.java.booknet.exception.account.AccountException;
import grp3.java.booknet.security.principal.AccountPrincipal;
import grp3.java.booknet.service.admin.CirculationPolicyService;
import grp3.java.booknet.service.fine.FineService;
import grp3.java.booknet.service.payos.PayOsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Controller cho chức năng xem & thanh toán phí quá hạn của Member (UC20).
 */
@Slf4j
@Controller
@RequestMapping("/member/fines")
@PreAuthorize("hasAnyRole('MEMBER', 'USER')")
@RequiredArgsConstructor
public class MemberFinesController {

    private final FineService fineService;
    private final PayOsService payOsService;
    private final PayOsProperties payOsProperties;
    private final CirculationPolicyService policyService;

    // ── List fines ───────────────────────────────────────────────────────────

    @GetMapping
    public String listFines(Authentication authentication, Model model) {
        Long userId = AccountPrincipal.id(authentication);
        List<MemberFineDto> fines = fineService.getMemberFineDtos(userId);

        BigDecimal totalUnpaid = fines.stream()
                .filter(MemberFineDto::isUnpaid)
                .map(MemberFineDto::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalEstimated = fines.stream()
                .filter(MemberFineDto::isEstimated)
                .map(MemberFineDto::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal totalPaid = fines.stream()
                .filter(MemberFineDto::isPaid)
                .map(MemberFineDto::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("fines", fines);
        model.addAttribute("policy", policyService.getPolicy());
        model.addAttribute("totalUnpaid", totalUnpaid);
        model.addAttribute("totalEstimated", totalEstimated);
        model.addAttribute("totalPaid", totalPaid);
        model.addAttribute("activePage", "fines");

        return "member/fines/list";
    }

    // ── QR Pay page ──────────────────────────────────────────────────────────

    @GetMapping("/{id}/pay")
    public String showPayQR(@PathVariable("id") Long fineId,
                            Authentication authentication,
                            RedirectAttributes redirectAttributes,
                            Model model) {
        Long userId = AccountPrincipal.id(authentication);
        Fine fine = fineService.getFineById(fineId);

        // Ownership check
        if (!fine.getMember().getId().equals(userId)) {
            throw new AccountException(HttpStatus.FORBIDDEN, "Access denied: This fine does not belong to you.");
        }
        // Status guard
        if (fine.getStatus() != FineStatus.UNPAID) {
            throw new AccountException(HttpStatus.BAD_REQUEST,
                    "This fine cannot be paid right now (current status: " + fine.getStatus() + ").");
        }

        boolean payosConfigured = payOsProperties.isConfigured();
        model.addAttribute("fine", fine);
        model.addAttribute("payosConfigured", payosConfigured);
        model.addAttribute("activePage", "fines");

        if (payosConfigured) {
            // Check if an existing PayOS order was already settled before creating/reusing
            if (fine.getPayosOrderCode() != null) {
                try {
                    String status = payOsService.getPaymentStatus(fine.getPayosOrderCode());
                    if ("PAID".equalsIgnoreCase(status)) {
                        fineService.confirmPayOsPayment(fineId, "PAYOS-" + fine.getPayosOrderCode());
                        redirectAttributes.addFlashAttribute("successMessage",
                                "Payment confirmed! Fine " + fine.getFineCode() + " has been marked as paid.");
                        return "redirect:/member/fines";
                    }
                } catch (Exception ex) {
                    log.debug("Pre-check PayOS status skipped for fine {}: {}", fineId, ex.getMessage());
                }
            }

            try {
                Fine updated = payOsService.createOrReusePaymentLink(fine);
                model.addAttribute("fine", updated);
                model.addAttribute("qrCode", updated.getPayosQrCode());
                model.addAttribute("checkoutUrl", updated.getPayosCheckoutUrl());
                model.addAttribute("orderCode", updated.getPayosOrderCode());
                model.addAttribute("description", "BN Fine " + fineId);
                model.addAttribute("amount", PayOsService.resolveAmount(updated.getAmount()));
                model.addAttribute("accountNumber", updated.getPayosAccountNumber());
                model.addAttribute("accountName", updated.getPayosAccountName());
                model.addAttribute("bankName", PayOsService.resolveBankName(updated.getPayosBankBin()));
            } catch (Exception ex) {
                log.error("PayOS createOrReusePaymentLink failed for fine {}: {}", fineId, ex.getMessage());
                model.addAttribute("payosError", "Failed to create PayOS payment link. Please try again or pay at the desk.");
                model.addAttribute("payosConfigured", false);
                model.addAttribute("transactionRef", fallbackTransactionRef(fineId));
            }
        } else {
            // Fallback: generate a deterministic local reference for manual verification
            model.addAttribute("transactionRef", fallbackTransactionRef(fineId));
        }

        return "member/fines/pay";
    }

    // ── PayOS status polling endpoint ────────────────────────────────────────

    @GetMapping(value = "/{id}/payos/status", produces = "application/json")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> pollPayOsStatus(
            @PathVariable("id") Long fineId,
            Authentication authentication) {

        try {
            Long userId = AccountPrincipal.id(authentication);
            Fine fine = fineService.getFineById(fineId);

            if (!fine.getMember().getId().equals(userId)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("status", "ERROR", "message", "Access denied"));
            }

            // Already PAID (e.g. confirmed via webhook or manual reconciliation)
            if (fine.getStatus() == FineStatus.PAID) {
                return ResponseEntity.ok(Map.of(
                        "status", "PAID",
                        "redirectUrl", "/member/fines?paid=true"));
            }

            if (!payOsProperties.isConfigured() || fine.getPayosOrderCode() == null) {
                return ResponseEntity.ok(Map.of("status", "PENDING"));
            }

            String payosStatus = payOsService.getPaymentStatus(fine.getPayosOrderCode());

            if ("PAID".equalsIgnoreCase(payosStatus)) {
                String txRef = "PAYOS-" + fine.getPayosOrderCode();
                fineService.confirmPayOsPayment(fineId, txRef);
                return ResponseEntity.ok(Map.of(
                        "status", "PAID",
                        "redirectUrl", "/member/fines?paid=true"));
            }

            return ResponseEntity.ok(Map.of("status", payosStatus != null ? payosStatus : "PENDING"));

        } catch (Exception ex) {
            log.error("PayOS status poll error for fine {}: {}", fineId, ex.getMessage());
            return ResponseEntity.ok(Map.of("status", "ERROR"));
        }
    }

    // ── PayOS return URL (redirect from PayOS after payment) ─────────────────

    @GetMapping("/{id}/pay/return")
    public String handlePayOsReturn(@PathVariable("id") Long fineId,
                                    Authentication authentication,
                                    RedirectAttributes redirectAttributes) {
        try {
            Long userId = AccountPrincipal.id(authentication);
            Fine fine = fineService.getFineById(fineId);

            if (!fine.getMember().getId().equals(userId)) {
                redirectAttributes.addFlashAttribute("errorMessage", "Access denied.");
                return "redirect:/member/fines";
            }

            if (fine.getStatus() == FineStatus.PAID) {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Payment confirmed! Fine " + fine.getFineCode() + " has been marked as paid.");
                return "redirect:/member/fines";
            }

            if (payOsProperties.isConfigured() && fine.getPayosOrderCode() != null) {
                String status = payOsService.getPaymentStatus(fine.getPayosOrderCode());
                if ("PAID".equalsIgnoreCase(status)) {
                    fineService.confirmPayOsPayment(fineId, "PAYOS-" + fine.getPayosOrderCode());
                    redirectAttributes.addFlashAttribute("successMessage",
                            "Payment confirmed! Fine " + fine.getFineCode() + " has been marked as paid.");
                    return "redirect:/member/fines";
                }
            }

            // Payment not completed yet
            redirectAttributes.addFlashAttribute("warningMessage",
                    "Payment not yet confirmed. Please complete the scan or wait a moment.");
            return "redirect:/member/fines/" + fineId + "/pay";

        } catch (Exception ex) {
            log.error("PayOS return handling error for fine {}: {}", fineId, ex.getMessage());
            redirectAttributes.addFlashAttribute("errorMessage", "An error occurred processing your return.");
            return "redirect:/member/fines";
        }
    }

    // ── PayOS cancel URL ─────────────────────────────────────────────────────

    @GetMapping("/{id}/pay/cancel")
    public String handlePayOsCancel(@PathVariable("id") Long fineId,
                                    RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("cancelMessage",
                "Payment cancelled. You can try again or visit the library desk.");
        return "redirect:/member/fines";
    }

    @ExceptionHandler(AccountException.class)
    public ResponseEntity<String> handleAccountException(AccountException ex) {
        return ResponseEntity.status(ex.getStatus()).body(ex.getMessage());
    }

    private static String fallbackTransactionRef(Long fineId) {
        return "REF-" + String.format("%05d", (fineId * 37 + 10000) % 100000);
    }
}
