package grp3.java.booknet.config.payos;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Binds {@code payos.*} configuration from application.properties / environment variables.
 *
 * <p>All three keys must be non-blank for PayOS to be considered configured.
 * When unconfigured the application starts normally and shows a friendly
 * fallback message on the QR payment page instead of throwing HTTP 500.</p>
 */
@Component
@ConfigurationProperties(prefix = "payos")
public class PayOsProperties {

    /** PayOS Client ID — set via PAYOS_CLIENT_ID env var. */
    private String clientId = "";

    /** PayOS API Key — set via PAYOS_API_KEY env var. */
    private String apiKey = "";

    /** PayOS Checksum Key for HMAC-SHA256 — set via PAYOS_CHECKSUM_KEY env var. */
    private String checksumKey = "";

    /** Public base URL of this application, used to build returnUrl/cancelUrl. */
    private String baseUrl = "http://localhost:8080";

    /** PayOS Merchant API base URL (overridable for local mock/stand-in tests). */
    private String apiBaseUrl = "https://api-merchant.payos.vn";

    // ── Getters & Setters (manual — avoids Lombok on @ConfigurationProperties) ──

    public String getClientId() { return clientId; }
    public void setClientId(String clientId) { this.clientId = clientId == null ? "" : clientId.trim(); }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey == null ? "" : apiKey.trim(); }

    public String getChecksumKey() { return checksumKey; }
    public void setChecksumKey(String checksumKey) { this.checksumKey = checksumKey == null ? "" : checksumKey.trim(); }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl == null ? "http://localhost:8080" : baseUrl.trim(); }

    public String getApiBaseUrl() { return apiBaseUrl; }
    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = (apiBaseUrl == null || apiBaseUrl.isBlank())
                ? "https://api-merchant.payos.vn"
                : apiBaseUrl.trim();
    }

    /**
     * Returns {@code true} only when all three PayOS credentials are present.
     * Use this guard before making any PayOS API call.
     */
    public boolean isConfigured() {
        return !clientId.isBlank() && !apiKey.isBlank() && !checksumKey.isBlank();
    }
}
