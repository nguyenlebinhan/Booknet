package grp3.java.booknet.controller.payos;

import grp3.java.booknet.config.payos.PayOsProperties;
import grp3.java.booknet.entity.book_service.Fine;
import grp3.java.booknet.enums.book_service.FineStatus;
import grp3.java.booknet.repository.book_service.FineRepository;
import grp3.java.booknet.service.fine.FineService;
import grp3.java.booknet.service.payos.PayOsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Receives PayOS webhook callbacks for automatic payment reconciliation (UC20).
 *
 * <p><b>Security:</b> This endpoint is excluded from CSRF protection because it is
 * called by PayOS servers, not by a browser. When payment data is present, it
 * fails closed unless PayOS is configured and the HMAC-SHA256 signature validates
 * with the checksum key.</p>
 *
 * <p>Always returns HTTP 200 per PayOS webhook contract to prevent infinite retries.</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/webhooks/payos")
@RequiredArgsConstructor
public class PayOsWebhookController {

    private final PayOsService payOsService;
    private final PayOsProperties payOsProperties;
    private final FineService fineService;
    private final FineRepository fineRepository;

    @PostMapping
    public ResponseEntity<Map<String, Object>> handleWebhook(
            @RequestBody(required = false) Map<String, Object> payload) {

        log.debug("PayOS webhook received: {}", payload);

        try {
            if (payload == null || payload.isEmpty()) {
                return ResponseEntity.ok(Map.of("success", true));
            }

            // Ping / health-check webhooks with no data object
            Object dataObj = payload.get("data");
            if (!(dataObj instanceof Map<?, ?> rawData)) {
                log.debug("PayOS webhook ping (no data) — acknowledged.");
                return ResponseEntity.ok(Map.of("success", true));
            }

            // Fail closed if PayOS credentials/checksum key are not configured
            if (!payOsProperties.isConfigured()) {
                log.warn("PayOS webhook ignored because PayOS is not configured.");
                return ResponseEntity.ok(Map.of("success", false, "message", "PayOS not configured"));
            }

            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) rawData;
            String signature = payload.get("signature") != null
                    ? String.valueOf(payload.get("signature"))
                    : null;

            if (!payOsService.verifyWebhookSignature(data, signature)) {
                log.warn("PayOS webhook signature INVALID — ignoring payload.");
                return ResponseEntity.ok(Map.of("success", false, "message", "Invalid signature"));
            }

            // Only process successful payments
            String code = Objects.toString(payload.get("code"), "");
            if (!"00".equals(code)) {
                log.debug("PayOS webhook code={} — not a payment success, ignoring.", code);
                return ResponseEntity.ok(Map.of("success", true));
            }

            // Extract orderCode
            Object orderCodeObj = data.get("orderCode");
            if (orderCodeObj == null) {
                log.warn("PayOS webhook missing orderCode in data.");
                return ResponseEntity.ok(Map.of("success", false, "message", "Missing orderCode"));
            }

            long orderCode;
            try {
                orderCode = Long.parseLong(String.valueOf(orderCodeObj));
            } catch (NumberFormatException ex) {
                log.warn("PayOS webhook invalid orderCode: {}", orderCodeObj);
                return ResponseEntity.ok(Map.of("success", false, "message", "Invalid orderCode"));
            }

            // Find the fine
            Optional<Fine> fineOpt = fineRepository.findByPayosOrderCode(orderCode);
            if (fineOpt.isEmpty()) {
                log.warn("PayOS webhook: no Fine found for orderCode={}", orderCode);
                return ResponseEntity.ok(Map.of("success", true, "message", "Fine not found — acknowledged"));
            }

            Fine fine = fineOpt.get();
            if (fine.getStatus() == FineStatus.PAID) {
                log.debug("PayOS webhook: fine {} already PAID — idempotent skip.", fine.getId());
                return ResponseEntity.ok(Map.of("success", true));
            }

            String txRef = "PAYOS-" + orderCode;
            fineService.confirmPayOsPayment(fine.getId(), txRef);
            log.info("PayOS webhook: fine {} confirmed PAID via orderCode={}", fine.getId(), orderCode);

            return ResponseEntity.ok(Map.of("success", true));

        } catch (Exception ex) {
            log.error("PayOS webhook processing error: {}", ex.getMessage(), ex);
            return ResponseEntity.ok(Map.of("success", false, "message", "Internal error"));
        }
    }
}
