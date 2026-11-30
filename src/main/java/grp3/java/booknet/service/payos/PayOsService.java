package grp3.java.booknet.service.payos;

import grp3.java.booknet.config.payos.PayOsProperties;
import grp3.java.booknet.entity.book_service.Fine;
import grp3.java.booknet.repository.book_service.FineRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Integrates with the PayOS v2 API (https://payos.vn) for automatic QR payment
 * of overdue fines (UC20).
 *
 * <p><b>Security:</b> No credentials are hardcoded — all keys come from
 * {@link PayOsProperties} which reads environment variables. Never call remote
 * APIs when {@link PayOsProperties#isConfigured()} returns {@code false}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayOsService {

    /** Minimum order amount accepted by PayOS (VNĐ). */
    private static final int MIN_AMOUNT_VND = 2000;
    /** Max safe integer for PayOS orderCode (JS Number.MAX_SAFE_INTEGER). */
    private static final long MAX_ORDER_CODE = 9_007_199_254_740_991L;
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(10);

    private static final Map<String, String> VIET_BANK_BINS = Map.ofEntries(
            Map.entry("970422", "MBBank (MB)"),
            Map.entry("970415", "VietinBank (ICB)"),
            Map.entry("970436", "Vietcombank (VCB)"),
            Map.entry("970418", "BIDV"),
            Map.entry("970407", "Techcombank (TCB)"),
            Map.entry("970423", "TPBank"),
            Map.entry("970432", "VPBank"),
            Map.entry("970416", "ACB"),
            Map.entry("970405", "Agribank"),
            Map.entry("970403", "Sacombank"),
            Map.entry("970437", "HDBank"),
            Map.entry("970441", "VIB"),
            Map.entry("970448", "OCB"),
            Map.entry("970426", "MSB"),
            Map.entry("970454", "BVBank")
    );

    private final PayOsProperties props;
    private final FineRepository fineRepository;

    // ── Payment Link Creation ────────────────────────────────────────────────

    /**
     * Creates or reuses an active PayOS payment link for the given fine.
     * <ul>
     *   <li>If the fine already has a {@code payosOrderCode} and {@code payosQrCode},
     *       and the status at PayOS is still {@code PENDING}, the existing link is reused.</li>
     *   <li>Otherwise a new payment request is created and the fine's PayOS fields updated.</li>
     * </ul>
     *
     * @return the updated {@link Fine} with QR data populated.
     * @throws IllegalStateException if PayOS is not configured.
     */
    @Transactional
    public Fine createOrReusePaymentLink(Fine fine) {
        if (!props.isConfigured()) {
            throw new IllegalStateException("PayOS is not configured. Set PAYOS_CLIENT_ID, PAYOS_API_KEY, PAYOS_CHECKSUM_KEY.");
        }

        // Try to reuse existing link
        if (fine.getPayosOrderCode() != null && fine.getPayosQrCode() != null && !fine.getPayosQrCode().isBlank()) {
            try {
                String status = getPaymentStatus(fine.getPayosOrderCode());
                if ("PENDING".equalsIgnoreCase(status)) {
                    log.debug("Reusing existing PayOS link for fine {}: orderCode={}", fine.getId(), fine.getPayosOrderCode());
                    return fine;
                }
                log.debug("Existing PayOS link for fine {} has status {} — creating new one.", fine.getId(), status);
            } catch (Exception ex) {
                log.warn("Could not check existing PayOS status for fine {}: {}", fine.getId(), ex.getMessage());
            }
        }

        // Build new payment request
        long orderCode = generateOrderCode(fine.getId());
        int amount = resolveAmount(fine.getAmount());
        String description = buildDescription(fine);
        String returnUrl = props.getBaseUrl() + "/member/fines/" + fine.getId() + "/pay/return";
        String cancelUrl = props.getBaseUrl() + "/member/fines/" + fine.getId() + "/pay/cancel";
        String signature = buildPaymentSignature(amount, cancelUrl, description, orderCode, returnUrl);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderCode", orderCode);
        body.put("amount", amount);
        body.put("description", description);
        body.put("returnUrl", returnUrl);
        body.put("cancelUrl", cancelUrl);
        body.put("signature", signature);

        log.debug("Creating PayOS payment link for fine {}: orderCode={} amount={} desc='{}'",
                fine.getId(), orderCode, amount, description);

        @SuppressWarnings("unchecked")
        Map<String, Object> response = buildRestClient()
                .post()
                .uri("/v2/payment-requests")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);

        if (response == null) {
            throw new RuntimeException("PayOS returned null response for fine " + fine.getId());
        }

        String code = Objects.toString(response.get("code"), "");
        if (!"00".equals(code)) {
            throw new RuntimeException("PayOS error " + code + ": " + response.get("desc")
                    + " (fine=" + fine.getId() + ")");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) response.get("data");
        if (data == null) {
            throw new RuntimeException("PayOS response has no 'data' field for fine " + fine.getId());
        }

        fine.setPayosOrderCode(orderCode);
        fine.setPayosPaymentLinkId(Objects.toString(data.get("paymentLinkId"), ""));
        fine.setPayosCheckoutUrl(Objects.toString(data.get("checkoutUrl"), ""));
        fine.setPayosQrCode(Objects.toString(data.get("qrCode"), ""));
        fine.setPayosBankBin(Objects.toString(data.get("bin"), ""));
        fine.setPayosAccountNumber(Objects.toString(data.get("accountNumber"), ""));
        fine.setPayosAccountName(Objects.toString(data.get("accountName"), ""));

        Fine saved = fineRepository.saveAndFlush(fine);
        log.info("PayOS payment link created for fine {}: orderCode={} linkId={}",
                saved.getId(), orderCode, saved.getPayosPaymentLinkId());
        return fineRepository.findWithDetailsById(saved.getId()).orElse(saved);
    }

    // ── Status Polling ───────────────────────────────────────────────────────

    /**
     * Retrieves the current status of a PayOS payment.
     *
     * @param orderCode the PayOS orderCode of the Fine.
     * @return status string from PayOS (e.g. "PENDING", "PAID", "CANCELLED", "EXPIRED").
     */
    public String getPaymentStatus(Long orderCode) {
        if (!props.isConfigured()) {
            throw new IllegalStateException("PayOS is not configured.");
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> response = buildRestClient()
                .get()
                .uri("/v2/payment-requests/" + orderCode)
                .retrieve()
                .body(Map.class);

        if (response == null) return "ERROR";
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) response.get("data");
        if (data == null) return "ERROR";
        return Objects.toString(data.get("status"), "PENDING");
    }

    // ── Webhook Verification ─────────────────────────────────────────────────

    /**
     * Verifies the HMAC-SHA256 signature of an incoming PayOS webhook payload.
     *
     * @param data               The {@code data} object from the webhook body.
     * @param receivedSignature  The {@code signature} field from the webhook body.
     * @return {@code true} if PayOS is configured and the signature matches.
     */
    public boolean verifyWebhookSignature(Map<String, Object> data, String receivedSignature) {
        if (!props.isConfigured() || data == null || receivedSignature == null || receivedSignature.isBlank()) {
            return false;
        }
        try {
            // Sort keys alphabetically, build "key=value" pairs joined by "&" (nulls -> "")
            String payload = new TreeMap<>(data).entrySet().stream()
                    .map(e -> e.getKey() + "=" + (e.getValue() != null ? e.getValue() : ""))
                    .collect(Collectors.joining("&"));

            String expected = buildHmacSignature(payload);
            String normalizedReceived = receivedSignature.trim().toLowerCase(Locale.ROOT);
            // Constant-time comparison
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8),
                    normalizedReceived.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            log.error("Webhook signature verification failed: {}", ex.getMessage());
            return false;
        }
    }

    // ── HMAC Helper ──────────────────────────────────────────────────────────

    /**
     * Computes HMAC-SHA256 hex signature using the PayOS checksum key.
     *
     * @param data the string to sign.
     * @return lowercase hex-encoded HMAC-SHA256 digest.
     */
    public String buildHmacSignature(String data) {
        if (props.getChecksumKey() == null || props.getChecksumKey().isBlank()) {
            throw new IllegalStateException("PayOS checksum key is missing.");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec keySpec = new SecretKeySpec(
                    props.getChecksumKey().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(keySpec);
            byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception ex) {
            throw new RuntimeException("HMAC-SHA256 signing failed", ex);
        }
    }

    /** Resolves a display bank name from a VietQR BIN code. */
    public static String resolveBankName(String bin) {
        if (bin == null || bin.isBlank()) {
            return "VietQR Participating Bank";
        }
        return VIET_BANK_BINS.getOrDefault(bin.trim(), "Bank BIN " + bin.trim());
    }

    /** Resolves the VNĐ amount sent to PayOS (minimum 2,000 VNĐ). */
    public static int resolveAmount(BigDecimal amount) {
        if (amount == null) return MIN_AMOUNT_VND;
        int vnd = amount.intValue();
        return Math.max(vnd, MIN_AMOUNT_VND);
    }

    // ── Private Helpers ──────────────────────────────────────────────────────

    private RestClient buildRestClient() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) HTTP_TIMEOUT.toMillis());
        requestFactory.setReadTimeout((int) HTTP_TIMEOUT.toMillis());

        return RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(props.getApiBaseUrl())
                .defaultHeader("x-client-id", props.getClientId())
                .defaultHeader("x-api-key", props.getApiKey())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    /**
     * Builds the payment request signature per PayOS spec.
     * Fields sorted: amount, cancelUrl, description, orderCode, returnUrl.
     */
    private String buildPaymentSignature(int amount, String cancelUrl, String description,
                                         long orderCode, String returnUrl) {
        String payload = "amount=" + amount
                + "&cancelUrl=" + cancelUrl
                + "&description=" + description
                + "&orderCode=" + orderCode
                + "&returnUrl=" + returnUrl;
        return buildHmacSignature(payload);
    }

    /**
     * Generates a unique PayOS orderCode from the fine's ID.
     * Formula: (currentTimeMillis % 10^9) * 1000 + fineId, capped to MAX_ORDER_CODE.
     */
    private long generateOrderCode(Long fineId) {
        long safeId = fineId != null ? fineId : 0L;
        long base = (System.currentTimeMillis() % 1_000_000_000L) * 1000L + (safeId % 1000L);
        return Math.min(Math.max(base, 1L), MAX_ORDER_CODE);
    }

    /**
     * Builds a PayOS description: max 25 chars, ASCII only (no diacritics).
     * Example: "BN Fine 42"
     */
    private String buildDescription(Fine fine) {
        String raw = "BN Fine " + fine.getId();
        String normalized = Normalizer.normalize(raw, Normalizer.Form.NFD);
        String ascii = Pattern.compile("\\p{M}").matcher(normalized).replaceAll("");
        return ascii.length() > 25 ? ascii.substring(0, 25) : ascii;
    }
}
