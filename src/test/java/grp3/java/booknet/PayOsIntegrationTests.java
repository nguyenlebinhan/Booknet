package grp3.java.booknet;

import com.sun.net.httpserver.HttpServer;
import grp3.java.booknet.entity.AuditLog;
import grp3.java.booknet.entity.book.Book;
import grp3.java.booknet.entity.book.BookCopy;
import grp3.java.booknet.entity.book_service.Fine;
import grp3.java.booknet.entity.book_service.Loan;
import grp3.java.booknet.entity.user.User;
import grp3.java.booknet.enums.book.CopyStatus;
import grp3.java.booknet.enums.book.PublicationStatus;
import grp3.java.booknet.enums.book_service.FineReason;
import grp3.java.booknet.enums.book_service.FineStatus;
import grp3.java.booknet.enums.book_service.LoanStatus;
import grp3.java.booknet.enums.user.AuthProvider;
import grp3.java.booknet.enums.user.UserRole;
import grp3.java.booknet.enums.user.UserStatus;
import grp3.java.booknet.repository.AuditLogRepository;
import grp3.java.booknet.repository.book.BookCopyRepository;
import grp3.java.booknet.repository.book.BookRepository;
import grp3.java.booknet.repository.book_service.FineRepository;
import grp3.java.booknet.repository.book_service.LoanRepository;
import grp3.java.booknet.repository.tracking.PageVisitLogRepository;
import grp3.java.booknet.repository.user.UserRepository;
import grp3.java.booknet.security.dto.CustomUserDetails;
import grp3.java.booknet.service.payos.PayOsService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-end integration tests for PayOS QR payment flow against an in-process stand-in HTTP server.
 * Does not make external network calls and contains no real credentials.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:payos_integration;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PayOsIntegrationTests {

    private static final String TEST_CLIENT_ID = "booknet-test-client";
    private static final String TEST_API_KEY = "booknet-test-api-key";
    private static final String TEST_CHECKSUM_KEY = "booknet-test-checksum-key";
    private static final String RAW_PASSWORD = TestPasswords.valid();

    private static HttpServer mockPayOsServer;
    private static final AtomicReference<String> remoteStatus = new AtomicReference<>("PENDING");
    private static final AtomicInteger createRequestCount = new AtomicInteger(0);
    private static final AtomicReference<String> lastClientId = new AtomicReference<>();
    private static final AtomicReference<String> lastApiKey = new AtomicReference<>();
    private static final AtomicReference<JsonNode> lastCreateBody = new AtomicReference<>();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @BeforeAll
    static void startMockPayOs() throws Exception {
        mockPayOsServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockPayOsServer.createContext("/v2/payment-requests", exchange -> {
            lastClientId.set(exchange.getRequestHeaders().getFirst("x-client-id"));
            lastApiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String responseJson;

            if ("POST".equalsIgnoreCase(method) && "/v2/payment-requests".equals(path)) {
                createRequestCount.incrementAndGet();
                String reqBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                JsonNode node = JSON.readTree(reqBody);
                lastCreateBody.set(node);
                long orderCode = node.path("orderCode").asLong();
                int amount = node.path("amount").asInt();
                String description = node.path("description").asString();

                responseJson = JSON.writeValueAsString(Map.of(
                        "code", "00",
                        "desc", "success",
                        "data", Map.of(
                                "bin", "970422",
                                "accountNumber", "VQRQ000123456",
                                "accountName", "BOOKNET COMMUNITY LIBRARY",
                                "amount", amount,
                                "description", description,
                                "orderCode", orderCode,
                                "paymentLinkId", "link-" + orderCode,
                                "status", "PENDING",
                                "checkoutUrl", "https://pay.payos.vn/web/link-" + orderCode,
                                "qrCode", "00020101021238570010A000000727012700069704220113VQRQ0001234566304ABCD"
                        )
                ));
            } else if ("GET".equalsIgnoreCase(method) && path.startsWith("/v2/payment-requests/")) {
                String orderCodeStr = path.substring("/v2/payment-requests/".length());
                responseJson = JSON.writeValueAsString(Map.of(
                        "code", "00",
                        "desc", "success",
                        "data", Map.of(
                                "orderCode", Long.parseLong(orderCodeStr),
                                "amount", 15000,
                                "status", remoteStatus.get()
                        )
                ));
            } else {
                responseJson = "{\"code\":\"99\",\"desc\":\"Unexpected request\"}";
            }

            byte[] bytes = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        mockPayOsServer.start();
    }

    @AfterAll
    static void stopMockPayOs() {
        if (mockPayOsServer != null) {
            mockPayOsServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void payOsProperties(DynamicPropertyRegistry registry) {
        registry.add("payos.client-id", () -> TEST_CLIENT_ID);
        registry.add("payos.api-key", () -> TEST_API_KEY);
        registry.add("payos.checksum-key", () -> TEST_CHECKSUM_KEY);
        registry.add("payos.base-url", () -> "http://localhost:8080");
        registry.add("payos.api-base-url", () -> "http://127.0.0.1:" + mockPayOsServer.getAddress().getPort());
    }

    @Autowired MockMvc mvc;
    @Autowired PayOsService payOsService;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired BookRepository books;
    @Autowired BookCopyRepository copies;
    @Autowired LoanRepository loans;
    @Autowired FineRepository fines;
    @Autowired AuditLogRepository auditLogs;
    @Autowired PageVisitLogRepository pageVisitLogs;
    @MockitoBean JavaMailSender mailSender;

    private User member;
    private User librarian;
    private Book book;
    private Loan loan1;
    private Loan loan2;
    private Fine fine1;
    private Fine fine2;

    @BeforeEach
    void setUp() {
        remoteStatus.set("PENDING");
        createRequestCount.set(0);
        lastClientId.set(null);
        lastApiKey.set(null);
        lastCreateBody.set(null);

        auditLogs.deleteAll();
        pageVisitLogs.deleteAll();
        fines.deleteAll();

        member = ensureUser("PayOS Member", "payos-member@booknet.test", UserRole.ROLE_USER, "MB-POS-01");
        librarian = ensureUser("PayOS Librarian", "payos-lib@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-POS-01");

        book = books.save(Book.builder()
                .title("Domain-Driven Design")
                .publicationStatus(PublicationStatus.PUBLISHED)
                .build());
        BookCopy copy1 = copies.save(BookCopy.builder()
                .book(book)
                .barcode("BC-PAYOS-01-" + System.nanoTime())
                .status(CopyStatus.AVAILABLE)
                .build());
        BookCopy copy2 = copies.save(BookCopy.builder()
                .book(book)
                .barcode("BC-PAYOS-02-" + System.nanoTime())
                .status(CopyStatus.AVAILABLE)
                .build());

        loan1 = loans.save(Loan.builder()
                .copy(copy1)
                .member(member)
                .dueDate(LocalDate.now().minusDays(3))
                .status(LoanStatus.RETURNED)
                .build());
        loan2 = loans.save(Loan.builder()
                .copy(copy2)
                .member(member)
                .dueDate(LocalDate.now().minusDays(4))
                .status(LoanStatus.RETURNED)
                .build());

        fine1 = fines.save(Fine.builder()
                .loan(loan1)
                .member(member)
                .amount(new BigDecimal("15000.00"))
                .reason(FineReason.OVERDUE)
                .status(FineStatus.UNPAID)
                .overdueDays(3)
                .dailyRate(new BigDecimal("5000.00"))
                .fineCode("FN-2026-8001")
                .build());

        fine2 = fines.save(Fine.builder()
                .loan(loan2)
                .member(member)
                .amount(new BigDecimal("20000.00"))
                .reason(FineReason.OVERDUE)
                .status(FineStatus.UNPAID)
                .overdueDays(4)
                .dailyRate(new BigDecimal("5000.00"))
                .fineCode("FN-2026-8002")
                .build());
    }

    private User ensureUser(String name, String email, UserRole role, String code) {
        return users.findByEmail(email).orElseGet(() -> users.saveAndFlush(User.builder()
                .fullName(name)
                .email(email)
                .password(passwordEncoder.encode(RAW_PASSWORD))
                .role(role)
                .provider(AuthProvider.LOCAL)
                .status(UserStatus.ACTIVE)
                .enabled(true)
                .emailVerified(true)
                .memberCode(code)
                .build()));
    }

    private static String hmacSha256(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(TEST_CHECKSUM_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
    }

    private static String signWebhookData(Map<String, Object> data) throws Exception {
        String payload = new TreeMap<>(data).entrySet().stream()
                .map(e -> e.getKey() + "=" + (e.getValue() != null ? e.getValue() : ""))
                .collect(Collectors.joining("&"));
        return hmacSha256(payload);
    }

    @Test
    void hmacSignatureMatchesExpectedValueAndVerifiesWebhookData() throws Exception {
        String raw = "amount=15000&cancelUrl=http://localhost:8080/cancel&description=BN Fine 1&orderCode=12345&returnUrl=http://localhost:8080/return";
        String expected = hmacSha256(raw);
        assertThat(payOsService.buildHmacSignature(raw)).isEqualTo(expected);

        Map<String, Object> webhookData = new LinkedHashMap<>();
        webhookData.put("orderCode", 987654L);
        webhookData.put("amount", 15000);
        webhookData.put("description", "BN Fine 1");
        webhookData.put("reference", null);

        String validSig = signWebhookData(webhookData);
        assertThat(payOsService.verifyWebhookSignature(webhookData, validSig)).isTrue();
        assertThat(payOsService.verifyWebhookSignature(webhookData, validSig.toUpperCase())).isTrue();
        assertThat(payOsService.verifyWebhookSignature(webhookData, "tampered-signature")).isFalse();

        Map<String, Object> tamperedData = new LinkedHashMap<>(webhookData);
        tamperedData.put("amount", 999999);
        assertThat(payOsService.verifyWebhookSignature(tamperedData, validSig)).isFalse();
    }

    @Test
    void paymentReviewRequiresConfirmationThenCreatesAndReusesPayOsLink() throws Exception {
        mvc.perform(get("/member/fines/{id}/pay/checkout", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/member/fines/" + fine1.getId() + "/pay"))
                .andExpect(flash().attributeExists("warningMessage"));
        assertThat(createRequestCount.get()).isZero();

        String reviewHtml = mvc.perform(get("/member/fines/{id}/pay", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(view().name("member/fines/confirm"))
                .andExpect(model().attribute("payosConfigured", true))
                .andReturn().getResponse().getContentAsString();

        assertThat(reviewHtml)
                .contains("Confirm Your Payment Details")
                .contains("Confirm and Continue to PayOS")
                .contains("No payment is made at this step")
                .contains("name=\"_csrf\"");
        assertThat(createRequestCount.get()).isZero();

        mvc.perform(post("/member/fines/{id}/pay/confirm", fine1.getId())
                        .with(csrf())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/member/fines/" + fine1.getId() + "/pay/checkout"));

        assertThat(createRequestCount.get()).isEqualTo(1);
        assertThat(lastClientId.get()).isEqualTo(TEST_CLIENT_ID);
        assertThat(lastApiKey.get()).isEqualTo(TEST_API_KEY);
        assertThat(lastCreateBody.get().path("amount").asInt()).isEqualTo(15000);
        assertThat(lastCreateBody.get().path("description").asString()).isEqualTo("BN Fine " + fine1.getId());

        Fine reloaded = fines.findById(fine1.getId()).orElseThrow();
        assertThat(reloaded.getPayosOrderCode()).isPositive();
        assertThat(reloaded.getPayosCheckoutUrl()).contains("https://pay.payos.vn/web/");
        assertThat(reloaded.getPayosQrCode()).startsWith("000201");
        assertThat(reloaded.getPayosAccountNumber()).isEqualTo("VQRQ000123456");

        String html = mvc.perform(get("/member/fines/{id}/pay/checkout", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(view().name("member/fines/pay"))
                .andExpect(model().attribute("orderCode", reloaded.getPayosOrderCode()))
                .andReturn().getResponse().getContentAsString();

        assertThat(html)
                .contains("booknet VietQR · PayOS")
                .contains("id=\"qr-container\"")
                .contains("VQRQ000123456")
                .contains("MBBank (MB)")
                .contains("Open PayOS Checkout")
                .contains("Waiting for payment confirmation...");

        // A repeated confirmation while PENDING reuses the existing order.
        mvc.perform(post("/member/fines/{id}/pay/confirm", fine1.getId())
                        .with(csrf())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/member/fines/" + fine1.getId() + "/pay/checkout"));

        assertThat(createRequestCount.get()).isEqualTo(1);
    }

    @Test
    void paymentConfirmationPostRequiresCsrf() throws Exception {
        mvc.perform(post("/member/fines/{id}/pay/confirm", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isForbidden());
        assertThat(createRequestCount.get()).isZero();
    }

    @Test
    void pollingEndpointConfirmsFineIdempotentlyAndDoesNotPollutePageVisitLogs() throws Exception {
        mvc.perform(post("/member/fines/{id}/pay/confirm", fine1.getId())
                        .with(csrf())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().is3xxRedirection());

        pageVisitLogs.deleteAll();

        // Still PENDING on PayOS
        mvc.perform(get("/member/fines/{id}/payos/status", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(fines.findById(fine1.getId()).orElseThrow().getStatus()).isEqualTo(FineStatus.UNPAID);

        // PayOS becomes PAID -> confirms fine & creates 1 audit log
        remoteStatus.set("PAID");
        mvc.perform(get("/member/fines/{id}/payos/status", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.redirectUrl").value("/member/fines?paid=true"));

        Fine paidFine = fines.findById(fine1.getId()).orElseThrow();
        assertThat(paidFine.getStatus()).isEqualTo(FineStatus.PAID);
        assertThat(paidFine.getPaymentMethod()).isEqualTo("PAYOS_QR");
        assertThat(paidFine.getTransactionRef()).isEqualTo("PAYOS-" + paidFine.getPayosOrderCode());
        assertThat(paidFine.getPaidAt()).isNotNull();

        List<AuditLog> payosLogs = auditLogs.findAll().stream()
                .filter(a -> "FINE_PAID_PAYOS".equals(a.getAction()))
                .toList();
        assertThat(payosLogs).hasSize(1);

        // Idempotent second poll -> still returns PAID, no duplicate audit log
        mvc.perform(get("/member/fines/{id}/payos/status", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        assertThat(auditLogs.findAll().stream().filter(a -> "FINE_PAID_PAYOS".equals(a.getAction())).count())
                .isEqualTo(1);

        // Verify polling requests were skipped by PageTrackingInterceptor
        assertThat(pageVisitLogs.findAll()).isEmpty();
    }

    @Test
    void webhookEndpointValidatesSignatureBypassesCsrfAndMarksFinePaidIdempotently() throws Exception {
        fine1.setPayosOrderCode(555666777L);
        fines.saveAndFlush(fine1);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderCode", 555666777L);
        data.put("amount", 15000);
        data.put("description", "BN Fine " + fine1.getId());
        data.put("currency", "VND");

        // Invalid signature -> acknowledged 200, success=false, fine stays UNPAID
        String badPayload = JSON.writeValueAsString(Map.of(
                "code", "00",
                "desc", "success",
                "data", data,
                "signature", "0000deadbeef"
        ));
        mvc.perform(post("/api/webhooks/payos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false));

        assertThat(fines.findById(fine1.getId()).orElseThrow().getStatus()).isEqualTo(FineStatus.UNPAID);

        // Valid signature without auth or CSRF token -> marks PAID
        String validPayload = JSON.writeValueAsString(Map.of(
                "code", "00",
                "desc", "success",
                "data", data,
                "signature", signWebhookData(data)
        ));
        mvc.perform(post("/api/webhooks/payos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        Fine paid = fines.findById(fine1.getId()).orElseThrow();
        assertThat(paid.getStatus()).isEqualTo(FineStatus.PAID);
        assertThat(paid.getPaymentMethod()).isEqualTo("PAYOS_QR");
        assertThat(paid.getTransactionRef()).isEqualTo("PAYOS-555666777");

        // Duplicate webhook delivery -> idempotent, still 1 audit log
        mvc.perform(post("/api/webhooks/payos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertThat(auditLogs.findAll().stream().filter(a -> "FINE_PAID_PAYOS".equals(a.getAction())).count())
                .isEqualTo(1);
    }

    @Test
    void returnAndCancelUrlsAndListBadgesRenderProperly() throws Exception {
        fine1.setPayosOrderCode(444555666L);
        fines.saveAndFlush(fine1);

        // Return while still PENDING -> return to the active checkout with a warning
        mvc.perform(get("/member/fines/{id}/pay/return", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/member/fines/" + fine1.getId() + "/pay/checkout"))
                .andExpect(flash().attributeExists("warningMessage"));

        // Cancel -> redirect to fines list with cancelMessage
        mvc.perform(get("/member/fines/{id}/pay/cancel", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/member/fines"))
                .andExpect(flash().attributeExists("cancelMessage"));

        // Return after PAID -> confirms fine and redirects to /member/fines
        remoteStatus.set("PAID");
        mvc.perform(get("/member/fines/{id}/pay/return", fine1.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/member/fines"))
                .andExpect(flash().attributeExists("successMessage"));

        // Member fines page renders PayOS QR badge + paid banner
        String listHtml = mvc.perform(get("/member/fines")
                        .param("paid", "true")
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(listHtml)
                .contains("Payment confirmed!")
                .contains("PayOS QR")
                .doesNotContain("th:text=");
    }

    @Test
    void librarianManualDeskCollectionRemainsFunctional() throws Exception {
        mvc.perform(post("/staff/fines/{id}/collect", fine2.getId())
                        .with(csrf())
                        .with(user(new CustomUserDetails(librarian))))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/staff/fines"));

        Fine collected = fines.findById(fine2.getId()).orElseThrow();
        assertThat(collected.getStatus()).isEqualTo(FineStatus.PAID);
        assertThat(collected.getPaymentMethod()).isEqualTo("AT_DESK");
        assertThat(collected.getConfirmedByStaff().getId()).isEqualTo(librarian.getId());
    }
}
