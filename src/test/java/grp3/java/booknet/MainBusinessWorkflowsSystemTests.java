package grp3.java.booknet;

import com.sun.net.httpserver.HttpServer;
import grp3.java.booknet.dto.borrowing.BorrowConfirmView;
import grp3.java.booknet.dto.member.MemberDirectoryView;
import grp3.java.booknet.entity.AuditLog;
import grp3.java.booknet.entity.book.Author;
import grp3.java.booknet.entity.book.Book;
import grp3.java.booknet.entity.book.BookCopy;
import grp3.java.booknet.entity.book.Category;
import grp3.java.booknet.entity.book_service.*;
import grp3.java.booknet.entity.notification.Notification;
import grp3.java.booknet.entity.user.MemberCard;
import grp3.java.booknet.entity.user.User;
import grp3.java.booknet.enums.book.CopyStatus;
import grp3.java.booknet.enums.book.PublicationStatus;
import grp3.java.booknet.enums.book_service.*;
import grp3.java.booknet.enums.notification.NotificationType;
import grp3.java.booknet.enums.user.AuthProvider;
import grp3.java.booknet.enums.user.UserRole;
import grp3.java.booknet.enums.user.UserStatus;
import grp3.java.booknet.repository.AuditLogRepository;
import grp3.java.booknet.repository.book.*;
import grp3.java.booknet.repository.book_service.*;
import grp3.java.booknet.repository.notification.EmailLogRepository;
import grp3.java.booknet.repository.notification.NotificationPreferenceRepository;
import grp3.java.booknet.repository.notification.NotificationRepository;
import grp3.java.booknet.repository.tracking.PageVisitLogRepository;
import grp3.java.booknet.repository.tracking.UserLoginLogRepository;
import grp3.java.booknet.repository.user.*;
import grp3.java.booknet.service.admin.CirculationPolicyService;
import grp3.java.booknet.service.member.MemberEligibilityService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-End System Tests covering all 7 Main Business Processes of Booknet
 * (docs/project-context.md, docs/main-business-processes.html, AGENTS.md):
 *
 * 01. Member onboarding and card activation
 * 02. Catalog publishing and discovery
 * 03. Borrow request and checkout
 * 04. Reservation and pickup
 * 05. Loan renewal
 * 06. Return, condition assessment, and receipt
 * 07. Fine payment and reconciliation (Desk & PayOS QR)
 * +   Full 7-workflow continuous cross-actor E2E lifecycle.
 *
 * Uses isolated H2 test profile, real production Thymeleaf templates, real form logins,
 * real rendered CSRF token submission, mocked SMTP (TestMail), and an in-process
 * stand-in PayOS HTTP server (no external network calls or real credentials).
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:booknet_system_tests;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.thymeleaf.prefix=file:src/main/resources/templates/"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("Booknet System Tests — 7 Main Business Workflows")
class MainBusinessWorkflowsSystemTests {

    private static final String PAYOS_CLIENT_ID = "sys-test-client";
    private static final String PAYOS_API_KEY = "sys-test-api-key";
    private static final String PAYOS_CHECKSUM_KEY = "sys-test-checksum-key";
    private static final String PASSWORD = TestPasswords.valid();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern CSRF_NAME_FIRST = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");
    private static final Pattern CSRF_VALUE_FIRST = Pattern.compile("value=\"([^\"]+)\"[^>]*name=\"_csrf\"");
    private static final Pattern TOKEN_PARAM = Pattern.compile("[?&]token=([A-Za-z0-9_-]+)");

    private static HttpServer mockPayOsServer;
    private static final AtomicReference<String> remotePayOsStatus = new AtomicReference<>("PENDING");
    private static final AtomicInteger payOsCreateCount = new AtomicInteger(0);
    private static final Map<Long, Integer> orderAmounts = new ConcurrentHashMap<>();

    @BeforeAll
    static void startMockPayOs() throws Exception {
        mockPayOsServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockPayOsServer.createContext("/v2/payment-requests", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            String responseJson;
            if ("POST".equalsIgnoreCase(method) && "/v2/payment-requests".equals(path)) {
                payOsCreateCount.incrementAndGet();
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                JsonNode node = JSON.readTree(body);
                long orderCode = node.path("orderCode").asLong();
                int amount = node.path("amount").asInt();
                String description = node.path("description").asString();
                orderAmounts.put(orderCode, amount);
                responseJson = JSON.writeValueAsString(Map.of(
                        "code", "00",
                        "desc", "success",
                        "data", Map.of(
                                "bin", "970422",
                                "accountNumber", "VQRQ000999888",
                                "accountName", "BOOKNET SYSTEM TEST LIBRARY",
                                "amount", amount,
                                "description", description,
                                "orderCode", orderCode,
                                "paymentLinkId", "sys-link-" + orderCode,
                                "status", "PENDING",
                                "checkoutUrl", "https://pay.payos.vn/web/sys-link-" + orderCode,
                                "qrCode", "00020101021238570010A000000727012700069704220113VQRQ0009998886304SYST"
                        )
                ));
            } else if ("GET".equalsIgnoreCase(method) && path.startsWith("/v2/payment-requests/")) {
                long orderCode = Long.parseLong(path.substring("/v2/payment-requests/".length()));
                int amount = orderAmounts.getOrDefault(orderCode, 10000);
                responseJson = JSON.writeValueAsString(Map.of(
                        "code", "00",
                        "desc", "success",
                        "data", Map.of(
                                "orderCode", orderCode,
                                "amount", amount,
                                "status", remotePayOsStatus.get()
                        )
                ));
            } else {
                responseJson = "{\"code\":\"99\",\"desc\":\"Unexpected mock PayOS route\"}";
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
        registry.add("payos.client-id", () -> PAYOS_CLIENT_ID);
        registry.add("payos.api-key", () -> PAYOS_API_KEY);
        registry.add("payos.checksum-key", () -> PAYOS_CHECKSUM_KEY);
        registry.add("payos.base-url", () -> "http://localhost:8080");
        registry.add("payos.api-base-url", () -> "http://127.0.0.1:" + mockPayOsServer.getAddress().getPort());
    }

    @MockitoBean JavaMailSender mailSender;

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired CirculationPolicyService circulationPolicyService;
    @Autowired MemberEligibilityService memberEligibilityService;

    @Autowired ReturnReceiptItemRepository returnReceiptItemRepository;
    @Autowired ReturnReceiptRepository returnReceiptRepository;
    @Autowired FineRepository fineRepository;
    @Autowired LoanItemRepository loanItemRepository;
    @Autowired BorrowRequestItemRepository borrowRequestItemRepository;
    @Autowired BorrowRequestRepository borrowRequestRepository;
    @Autowired LoanRepository loanRepository;
    @Autowired ReservationRepository reservationRepository;
    @Autowired FavoriteBookRepository favoriteBookRepository;
    @Autowired BookRatingRepository bookRatingRepository;
    @Autowired BookCopyRepository bookCopyRepository;
    @Autowired BookRepository bookRepository;
    @Autowired AuthorRepository authorRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired PublisherRepository publisherRepository;
    @Autowired NotificationRepository notificationRepository;
    @Autowired NotificationPreferenceRepository notificationPreferenceRepository;
    @Autowired EmailLogRepository emailLogRepository;
    @Autowired AccountTokenRepository accountTokenRepository;
    @Autowired OAuthIdentityRepository oAuthIdentityRepository;
    @Autowired MemberCardRepository memberCardRepository;
    @Autowired AccountAccessAuditRepository accountAccessAuditRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired PageVisitLogRepository pageVisitLogRepository;
    @Autowired UserLoginLogRepository userLoginLogRepository;
    @Autowired UserRepository userRepository;

    @BeforeEach
    void setUp() {
        cleanDatabase();
        reset(mailSender);
        TestMail.prepare(mailSender);
        remotePayOsStatus.set("PENDING");
        payOsCreateCount.set(0);
        orderAmounts.clear();
        resetPolicyToDefaults();
    }

    @AfterEach
    void tearDown() {
        cleanDatabase();
    }

    private void cleanDatabase() {
        notificationRepository.deleteAll();
        notificationPreferenceRepository.deleteAll();
        emailLogRepository.deleteAll();
        returnReceiptItemRepository.deleteAll();
        returnReceiptRepository.deleteAll();
        fineRepository.deleteAll();
        loanItemRepository.deleteAll();
        borrowRequestItemRepository.deleteAll();
        borrowRequestRepository.deleteAll();
        loanRepository.deleteAll();
        reservationRepository.deleteAll();
        favoriteBookRepository.deleteAll();
        bookRatingRepository.deleteAll();
        bookCopyRepository.deleteAll();
        bookRepository.deleteAll();
        authorRepository.deleteAll();
        categoryRepository.deleteAll();
        publisherRepository.deleteAll();
        accountTokenRepository.deleteAll();
        oAuthIdentityRepository.deleteAll();
        memberCardRepository.deleteAll();
        accountAccessAuditRepository.deleteAll();
        auditLogRepository.deleteAll();
        pageVisitLogRepository.deleteAll();
        userLoginLogRepository.deleteAll();
        userRepository.deleteAll();
    }

    private void resetPolicyToDefaults() {
        CirculationPolicy defaults = CirculationPolicy.builder()
                .maxLoansPerMember(5)
                .loanPeriodDays(14)
                .renewPeriodDays(7)
                .dailyFineRate(new BigDecimal("5000.00"))
                .reservationHoldDays(2)
                .build();
        circulationPolicyService.updatePolicy(defaults, "system-test-reset@booknet.test");
        auditLogRepository.deleteAll();
    }

    // =========================================================================
    // Shared Helpers — Real HTML Form/CSRF, Real Login, Test Fixtures, PayOS HMAC
    // =========================================================================

    private record FormPage(MockHttpSession session, String csrf, String html, MvcResult result) { }

    private FormPage getFormPage(String uri, MockHttpSession session) throws Exception {
        var req = get(uri);
        if (session != null) {
            req.session(session);
        }
        MvcResult result = mvc.perform(req)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andReturn();
        String html = result.getResponse().getContentAsString();
        assertThat(html).doesNotContain("th:action=").doesNotContain("th:text=");
        String csrf = extractCsrf(html);
        MockHttpSession nextSession = (MockHttpSession) result.getRequest().getSession(false);
        return new FormPage(nextSession, csrf, html, result);
    }

    private String extractCsrf(String html) {
        Matcher m1 = CSRF_NAME_FIRST.matcher(html);
        if (m1.find()) return m1.group(1);
        Matcher m2 = CSRF_VALUE_FIRST.matcher(html);
        if (m2.find()) return m2.group(1);
        throw new AssertionError("Expected rendered hidden _csrf input in HTML page");
    }

    private MockHttpSession loginAs(String email, String password, String expectedRedirect) throws Exception {
        FormPage loginPage = getFormPage("/login", null);
        assertThat(loginPage.html())
                .contains("action=\"/login\"")
                .contains("name=\"email\"")
                .contains("name=\"password\"");
        MvcResult result = mvc.perform(post("/login")
                        .session(loginPage.session())
                        .param("_csrf", loginPage.csrf())
                        .param("email", email)
                        .param("password", password))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl(expectedRedirect))
                .andReturn();
        MockHttpSession authed = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(authed).isNotNull();
        return authed;
    }

    private String extractLatestEmailToken() {
        List<SimpleMailMessage> messages = TestMail.messages(mailSender);
        assertThat(messages).isNotEmpty();
        SimpleMailMessage latest = messages.getLast();
        assertThat(latest.getText()).contains("/verify-email?token=");
        Matcher matcher = TOKEN_PARAM.matcher(latest.getText());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private User createStaffUser(String name, String email, UserRole role, String code) {
        return userRepository.saveAndFlush(User.builder()
                .fullName(name)
                .email(email)
                .password(passwordEncoder.encode(PASSWORD))
                .role(role)
                .provider(AuthProvider.LOCAL)
                .status(UserStatus.ACTIVE)
                .enabled(true)
                .emailVerified(true)
                .memberCode(code)
                .build());
    }

    private User createActiveMember(String name, String email, String memberCode, String cardNumber) {
        User u = userRepository.saveAndFlush(User.builder()
                .fullName(name)
                .email(email)
                .password(passwordEncoder.encode(PASSWORD))
                .phone("0901234567")
                .role(UserRole.ROLE_USER)
                .provider(AuthProvider.LOCAL)
                .status(UserStatus.ACTIVE)
                .enabled(true)
                .emailVerified(true)
                .memberCode(memberCode)
                .build());
        MemberCard card = new MemberCard();
        card.setUser(u);
        card.setCardNumber(cardNumber);
        card.setIssuedOn(LocalDate.now().minusDays(5));
        card.setExpiresOn(LocalDate.now().plusYears(1));
        memberCardRepository.saveAndFlush(card);
        return u;
    }

    private Book createPublishedBookWithCopies(String code, String title, String isbn, String... barcodes) {
        Author author = authorRepository.findAll().stream().findFirst()
                .orElseGet(() -> authorRepository.saveAndFlush(Author.builder().name("Robert C. Martin").build()));
        Category category = categoryRepository.findAll().stream().findFirst()
                .orElseGet(() -> categoryRepository.saveAndFlush(Category.builder().name("Software Engineering").build()));
        Book book = bookRepository.saveAndFlush(Book.builder()
                .bookCode(code)
                .title(title)
                .isbn(isbn)
                .authors(Set.of(author))
                .categories(Set.of(category))
                .language("en")
                .publishYear((short) 2022)
                .pageCount(320)
                .publicationStatus(PublicationStatus.PUBLISHED)
                .deleted(false)
                .build());
        for (String bc : barcodes) {
            bookCopyRepository.saveAndFlush(BookCopy.builder()
                    .book(book)
                    .barcode(bc)
                    .shelfLocation("F2-A01")
                    .condition("Good")
                    .status(CopyStatus.AVAILABLE)
                    .build());
        }
        return book;
    }

    private Loan createActiveLoanDirectly(User member, BookCopy copy, LocalDate dueDate) {
        copy.setStatus(CopyStatus.BORROWED);
        bookCopyRepository.saveAndFlush(copy);
        Loan loan = loanRepository.saveAndFlush(Loan.builder()
                .member(member)
                .copy(copy)
                .dueDate(dueDate)
                .status(LoanStatus.BORROWING)
                .renewCount(0)
                .build());
        loanItemRepository.saveAndFlush(LoanItem.builder()
                .loan(loan)
                .copy(copy)
                .dueDate(dueDate)
                .status(LoanItemStatus.BORROWING)
                .renewCount(0)
                .build());
        return loan;
    }

    private static String signWebhookData(Map<String, Object> data) throws Exception {
        String payload = new TreeMap<>(data).entrySet().stream()
                .map(e -> e.getKey() + "=" + (e.getValue() != null ? e.getValue() : ""))
                .collect(Collectors.joining("&"));
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(PAYOS_CHECKSUM_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }

    // =========================================================================
    // WORKFLOW 01 — Member Onboarding and Card Activation
    // =========================================================================

    @Nested
    @DisplayName("Workflow 01 — Member Onboarding & Card Activation")
    class Workflow01OnboardingTests {

        @Test
        @DisplayName("ST-01-01: Guest registers -> verifies email -> logs in -> Librarian activates card -> Member eligible")
        void guestRegistersVerifiesEmailAndLibrarianActivatesCard() throws Exception {
            createStaffUser("Librarian Hoa", "lib.wf1@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF1");
            Book book = createPublishedBookWithCopies("WF1-BK-01", "Clean Code", "978-0132350884", "WF1-CP-01");

            // 1. Guest opens /register and submits valid form with real CSRF
            FormPage registerPage = getFormPage("/register", null);
            assertThat(registerPage.html())
                    .contains("action=\"/register\"", "name=\"fullName\"", "name=\"email\"",
                            "name=\"phone\"", "name=\"password\"", "name=\"confirmPassword\"", "name=\"termsAccepted\"");

            mvc.perform(post("/register")
                            .session(registerPage.session())
                            .param("_csrf", registerPage.csrf())
                            .param("fullName", "Nguyen Minh Khanh")
                            .param("email", "khanh.member@booknet.test")
                            .param("phone", "0912345678")
                            .param("password", PASSWORD)
                            .param("confirmPassword", PASSWORD)
                            .param("termsAccepted", "true"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/login?registered=true"))
                    .andExpect(flash().attributeExists("successMessage"));

            User registered = userRepository.findByEmail("khanh.member@booknet.test").orElseThrow();
            assertThat(registered.getRole()).isEqualTo(UserRole.ROLE_USER);
            assertThat(registered.isEmailVerified()).isFalse();
            MemberCard pendingCard = memberCardRepository.findByUser_Id(registered.getId()).orElseThrow();
            assertThat(pendingCard.status(LocalDate.now())).isEqualTo("Pending");

            // 2. Unverified account is blocked from logging in
            FormPage blockedLogin = getFormPage("/login", null);
            mvc.perform(post("/login")
                            .session(blockedLogin.session())
                            .param("_csrf", blockedLogin.csrf())
                            .param("email", "khanh.member@booknet.test")
                            .param("password", PASSWORD))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/login?error=true"));

            // 3. Extract verification link token from email & verify email (one-time token)
            String rawToken = extractLatestEmailToken();
            mvc.perform(get("/verify-email").param("token", rawToken))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/login"))
                    .andExpect(header().string("Referrer-Policy", "no-referrer"))
                    .andExpect(flash().attributeExists("successMessage"));

            assertThat(userRepository.findById(registered.getId()).orElseThrow().isEmailVerified()).isTrue();

            // Reusing token fails
            mvc.perform(get("/verify-email").param("token", rawToken))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/login"))
                    .andExpect(flash().attributeExists("errorMessage"));

            // 4. Member logs in; pending card blocks borrowing
            MockHttpSession memberSession = loginAs("khanh.member@booknet.test", PASSWORD, "/");
            assertThat(memberEligibilityService.isEligible(registered.getId())).isFalse();
            mvc.perform(get("/loans/confirm").session(memberSession).param("bookId", book.getId().toString()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/"))
                    .andExpect(flash().attributeExists("errorMessage"));

            // 5. Librarian logs in -> searches directory -> activates member card
            MockHttpSession librarianSession = loginAs("lib.wf1@booknet.test", PASSWORD, "/staff/members");
            mvc.perform(get("/staff/members").session(librarianSession).param("keyword", "khanh.member@booknet.test"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Nguyen Minh Khanh")));

            FormPage memberDetail = getFormPage("/staff/members/" + registered.getId(), librarianSession);
            assertThat(memberDetail.html())
                    .contains("Pending")
                    .contains("action=\"/staff/members/" + registered.getId() + "/activate\"")
                    .contains("name=\"identityChecked\"")
                    .contains("name=\"expiresOn\"");

            LocalDate expiry = LocalDate.now().plusYears(1);
            mvc.perform(post("/staff/members/{id}/activate", registered.getId())
                            .session(memberDetail.session())
                            .param("_csrf", memberDetail.csrf())
                            .param("identityChecked", "true")
                            .param("expiresOn", expiry.toString()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/members/" + registered.getId()))
                    .andExpect(flash().attribute("successMessage", "Member card activated after identity verification."));

            // Staff detail page now renders Active badge
            mvc.perform(get("/staff/members/{id}", registered.getId()).session(librarianSession))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Active")));

            // 6. Member profile model confirms active library card & eligibility unlocked
            MvcResult profileRes = mvc.perform(get("/account/profile").session(memberSession))
                    .andExpect(status().isOk())
                    .andExpect(view().name("account/profile"))
                    .andExpect(model().attributeExists("membership"))
                    .andReturn();
            MemberDirectoryView.Person membership = (MemberDirectoryView.Person)
                    profileRes.getModelAndView().getModel().get("membership");
            assertThat(membership.cardStatus()).isEqualTo("Active");
            assertThat(memberEligibilityService.isEligible(registered.getId())).isTrue();

            // Member can now open /loans/confirm
            mvc.perform(get("/loans/confirm").session(memberSession).param("bookId", book.getId().toString()))
                    .andExpect(status().isOk())
                    .andExpect(view().name("borrowing/confirm"));
        }

        @Test
        @DisplayName("ST-01-02: Admin desk card activation validates identity/future expiry and activates card")
        void adminDeskCardActivationValidationAndSuccess() throws Exception {
            createStaffUser("Admin Tuan", "admin.wf1@booknet.test", UserRole.ROLE_ADMIN, "ADM-WF1");
            User pendingMember = userRepository.saveAndFlush(User.builder()
                    .fullName("Tran Thu Thao")
                    .email("thao.pending@booknet.test")
                    .password(passwordEncoder.encode(PASSWORD))
                    .phone("0911223344")
                    .role(UserRole.ROLE_USER)
                    .provider(AuthProvider.LOCAL)
                    .status(UserStatus.ACTIVE)
                    .enabled(true)
                    .emailVerified(true)
                    .memberCode("MB-PEND-01")
                    .build());
            MemberCard card = new MemberCard();
            card.setUser(pendingMember);
            card.setCardNumber("BN-PEND-0001");
            memberCardRepository.saveAndFlush(card);

            MockHttpSession adminSession = loginAs("admin.wf1@booknet.test", PASSWORD, "/admin/dashboard");
            mvc.perform(get("/admin/users").session(adminSession).param("keyword", "thao.pending@booknet.test"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Tran Thu Thao")));
            FormPage adminDetail = getFormPage("/admin/users/" + pendingMember.getId(), adminSession);
            assertThat(adminDetail.html()).contains("Pending");

            // Invalid: missing identityChecked + past expiresOn -> re-renders admin-details with errors
            mvc.perform(post("/admin/users/{id}/activate", pendingMember.getId())
                            .session(adminDetail.session())
                            .param("_csrf", adminDetail.csrf())
                            .param("identityChecked", "false")
                            .param("expiresOn", LocalDate.now().minusDays(1).toString()))
                    .andExpect(status().isOk())
                    .andExpect(view().name("member/admin-details"))
                    .andExpect(model().attributeHasFieldErrors("activationForm", "identityChecked", "expiresOn"));
            assertThat(memberCardRepository.findByUser_Id(pendingMember.getId()).orElseThrow().status(LocalDate.now()))
                    .isEqualTo("Pending");

            // Valid admin activation
            mvc.perform(post("/admin/users/{id}/activate", pendingMember.getId())
                            .session(adminDetail.session())
                            .param("_csrf", adminDetail.csrf())
                            .param("identityChecked", "true")
                            .param("expiresOn", LocalDate.now().plusMonths(6).toString()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/admin/users/" + pendingMember.getId()))
                    .andExpect(flash().attributeExists("successMessage"));

            mvc.perform(get("/admin/users/{id}", pendingMember.getId()).session(adminSession))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Active")));
            assertThat(memberEligibilityService.isEligible(pendingMember.getId())).isTrue();
        }

        @Test
        @DisplayName("ST-01-03: Registration enforces CSRF and Bean Validation errors")
        void registrationEnforcesCsrfAndValidation() throws Exception {
            // Missing CSRF -> 403
            mvc.perform(post("/register")
                            .param("fullName", "No Csrf User")
                            .param("email", "nocsrf@booknet.test")
                            .param("phone", "0901234567")
                            .param("password", PASSWORD)
                            .param("confirmPassword", PASSWORD)
                            .param("termsAccepted", "true"))
                    .andExpect(status().isForbidden());

            // Weak password + unchecked terms -> re-renders form with field errors, no DB record
            FormPage page = getFormPage("/register", null);
            mvc.perform(post("/register")
                            .session(page.session())
                            .param("_csrf", page.csrf())
                            .param("fullName", "A")
                            .param("email", "not-an-email")
                            .param("phone", "123")
                            .param("password", "weak")
                            .param("confirmPassword", "different")
                            .param("termsAccepted", "false"))
                    .andExpect(status().isOk())
                    .andExpect(view().name("auth/register"))
                    .andExpect(model().attributeHasFieldErrors("user", "fullName", "email", "phone", "password", "termsAccepted"));
            assertThat(userRepository.findByEmail("not-an-email")).isEmpty();
        }
    }

    // =========================================================================
    // WORKFLOW 02 — Catalog Publishing and Discovery
    // =========================================================================

    @Nested
    @DisplayName("Workflow 02 — Catalog Publishing & Discovery")
    class Workflow02CatalogTests {

        @Test
        @DisplayName("ST-02-01: Admin creates Draft -> hidden from Guest/Member -> Admin publishes -> Librarian adds/edits copies -> Guest & Member discover availability")
        void fullCatalogPublishingAndDiscoveryFlow() throws Exception {
            createStaffUser("Admin Minh", "admin.wf2@booknet.test", UserRole.ROLE_ADMIN, "ADM-WF2");
            createStaffUser("Librarian Lan", "lib.wf2@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF2");
            createActiveMember("Reader Nam", "member.wf2@booknet.test", "MB-WF2-01", "BN-WF2-01");

            // 1. Admin creates Author and Category
            MockHttpSession adminSession = loginAs("admin.wf2@booknet.test", PASSWORD, "/admin/dashboard");
            FormPage authorForm = getFormPage("/admin/authors/create", adminSession);
            mvc.perform(multipart("/admin/authors/create")
                            .session(authorForm.session())
                            .param("_csrf", authorForm.csrf())
                            .param("name", "Martin Fowler")
                            .param("bio", "Software architecture author"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/admin/authors"))
                    .andExpect(flash().attributeExists("successMessage"));
            Author author = authorRepository.findAll().stream()
                    .filter(a -> "Martin Fowler".equals(a.getName())).findFirst().orElseThrow();

            FormPage categoryForm = getFormPage("/admin/categories/create", adminSession);
            mvc.perform(post("/admin/categories/create")
                            .session(categoryForm.session())
                            .param("_csrf", categoryForm.csrf())
                            .param("name", "Architecture"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/catalog"))
                    .andExpect(flash().attributeExists("successMessage"));
            Category category = categoryRepository.findAll().stream()
                    .filter(c -> "Architecture".equals(c.getName())).findFirst().orElseThrow();

            // 2. Admin creates Draft book using real rendered form
            FormPage bookCreatePage = getFormPage("/admin/books/create", adminSession);
            assertThat(bookCreatePage.html())
                    .contains("Book code *")
                    .contains("Authors *")
                    .contains("action=\"/admin/books/create\"");

            MvcResult createdRes = mvc.perform(multipart("/admin/books/create")
                            .session(bookCreatePage.session())
                            .param("_csrf", bookCreatePage.csrf())
                            .param("title", "Refactoring 2nd Edition")
                            .param("bookCode", "REFACT-001")
                            .param("isbn", "978-0134757599")
                            .param("authorIds", author.getId().toString())
                            .param("categoryIds", category.getId().toString())
                            .param("publisherName", "Addison-Wesley")
                            .param("language", "en")
                            .param("publishYear", "2018")
                            .param("pageCount", "448"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrlPattern("/admin/books/*/edit"))
                    .andExpect(flash().attributeExists("successMessage"))
                    .andReturn();

            Book draftBook = bookRepository.findAll().stream()
                    .filter(b -> "REFACT-001".equals(b.getBookCode())).findFirst().orElseThrow();
            assertThat(draftBook.getPublicationStatus()).isEqualTo(PublicationStatus.DRAFT);
            assertThat(createdRes.getResponse().getRedirectedUrl()).isEqualTo("/admin/books/" + draftBook.getId() + "/edit");

            // 3. Guest & Member CANNOT see Draft book in catalog or details
            String guestDraftCatalog = mvc.perform(get("/catalog").param("keyword", "Refactoring"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(guestDraftCatalog).doesNotContain("Refactoring 2nd Edition");
            mvc.perform(get("/catalog/{id}", draftBook.getId())).andExpect(status().isNotFound());

            MockHttpSession memberSession = loginAs("member.wf2@booknet.test", PASSWORD, "/");
            mvc.perform(get("/catalog/{id}", draftBook.getId()).session(memberSession)).andExpect(status().isNotFound());

            // 4. Admin publishes book via POST /admin/books/{id}/publish
            FormPage editPage = getFormPage("/admin/books/" + draftBook.getId() + "/edit", adminSession);
            assertThat(editPage.html()).contains("Save &amp; publish");
            mvc.perform(multipart("/admin/books/{id}/publish", draftBook.getId())
                            .session(editPage.session())
                            .param("_csrf", editPage.csrf())
                            .param("title", "Refactoring 2nd Edition")
                            .param("bookCode", "REFACT-001")
                            .param("isbn", "978-0134757599")
                            .param("authorIds", author.getId().toString())
                            .param("categoryIds", category.getId().toString())
                            .param("publisherName", "Addison-Wesley")
                            .param("language", "en")
                            .param("publishYear", "2018")
                            .param("pageCount", "448"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/admin/books/" + draftBook.getId() + "/edit"))
                    .andExpect(flash().attribute("successMessage", "Book 'Refactoring 2nd Edition' has been published."));
            assertThat(bookRepository.findById(draftBook.getId()).orElseThrow().getPublicationStatus())
                    .isEqualTo(PublicationStatus.PUBLISHED);

            // 5. Librarian registers 2 physical copies and updates shelf location
            MockHttpSession librarianSession = loginAs("lib.wf2@booknet.test", PASSWORD, "/staff/members");
            FormPage libEditPage = getFormPage("/admin/books/" + draftBook.getId() + "/edit", librarianSession);
            for (String bc : new String[]{"REFACT-CP-01", "REFACT-CP-02"}) {
                mvc.perform(post("/admin/books/{bookId}/copies/create", draftBook.getId())
                                .session(libEditPage.session())
                                .param("_csrf", libEditPage.csrf())
                                .param("barcode", bc)
                                .param("shelfLocation", "F1-B01")
                                .param("condition", "Brand new"))
                        .andExpect(status().is3xxRedirection())
                        .andExpect(redirectedUrl("/admin/books/" + draftBook.getId() + "/edit"))
                        .andExpect(flash().attributeExists("successMessage"));
            }
            BookCopy copy1 = bookCopyRepository.findByBarcode("REFACT-CP-01").orElseThrow();
            FormPage libEditAfterAdd = getFormPage("/admin/books/" + draftBook.getId() + "/edit", librarianSession);
            mvc.perform(post("/admin/books/{bookId}/copies/{copyId}/edit", draftBook.getId(), copy1.getId())
                            .session(libEditAfterAdd.session())
                            .param("_csrf", libEditAfterAdd.csrf())
                            .param("barcode", "REFACT-CP-01")
                            .param("shelfLocation", "F2-C09")
                            .param("condition", "Good"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/admin/books/" + draftBook.getId() + "/edit"))
                    .andExpect(flash().attribute("successMessage", "Book copy updated successfully."));

            // 6. Guest discovers published book & availability in catalog and details
            String guestCatalogHtml = mvc.perform(get("/catalog").param("keyword", "Refactoring"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(guestCatalogHtml)
                    .contains("Refactoring 2nd Edition")
                    .contains("Available · 2/2 copies");

            String guestDetailHtml = mvc.perform(get("/catalog/{id}", draftBook.getId()))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(guestDetailHtml)
                    .contains("Refactoring 2nd Edition")
                    .contains("REFACT-CP-01")
                    .contains("F2-C09")
                    .contains("Sign in to borrow");

            // 7. Authenticated Member sees Borrow action on book details
            String memberDetailHtml = mvc.perform(get("/catalog/{id}", draftBook.getId()).session(memberSession))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(memberDetailHtml)
                    .contains("/loans/confirm?bookId=" + draftBook.getId())
                    .contains("Borrow this book");
        }

        @Test
        @DisplayName("ST-02-02: Catalog admin routes enforce validation errors and role authorization")
        void catalogAdminValidationAndAuthorization() throws Exception {
            createStaffUser("Admin Auth", "admin.wf2b@booknet.test", UserRole.ROLE_ADMIN, "ADM-WF2B");
            createActiveMember("Member Auth", "member.wf2b@booknet.test", "MB-WF2B", "BN-WF2B");
            Book book = createPublishedBookWithCopies("AUTH-BK-01", "Test Book", "978-0131103627", "AUTH-CP-01");

            // Guest redirected to /login
            mvc.perform(get("/admin/books/create"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/login"));

            // Member forbidden (403)
            MockHttpSession memberSession = loginAs("member.wf2b@booknet.test", PASSWORD, "/");
            mvc.perform(get("/admin/books/create").session(memberSession)).andExpect(status().isForbidden());
            FormPage catalogPage = getFormPage("/catalog/" + book.getId(), memberSession);
            mvc.perform(post("/admin/books/{bookId}/copies/create", book.getId())
                            .session(catalogPage.session())
                            .param("_csrf", catalogPage.csrf())
                            .param("barcode", "ILLEGAL-01"))
                    .andExpect(status().isForbidden());

            // Admin submitting invalid book form -> stays on admin/books/create with validation errors
            MockHttpSession adminSession = loginAs("admin.wf2b@booknet.test", PASSWORD, "/admin/dashboard");
            FormPage createPage = getFormPage("/admin/books/create", adminSession);
            mvc.perform(multipart("/admin/books/create")
                            .session(createPage.session())
                            .param("_csrf", createPage.csrf())
                            .param("title", "")
                            .param("bookCode", "BAD CODE!!")
                            .param("isbn", "invalid"))
                    .andExpect(status().isOk())
                    .andExpect(view().name("admin/books/create"))
                    .andExpect(model().attributeHasFieldErrors("bookForm", "title", "bookCode", "isbn", "authorIds", "categoryIds", "pageCount"));
        }
    }

    // =========================================================================
    // WORKFLOW 03 — Borrow Request and Checkout
    // =========================================================================

    @Nested
    @DisplayName("Workflow 03 — Borrow Request & Checkout")
    class Workflow03BorrowCheckoutTests {

        @Test
        @DisplayName("ST-03-01: Member submits 2-book borrow request -> Librarian approves & scans barcodes -> Member sees active loan & due date")
        void borrowRequestApproveAndMultiCopyCheckoutFlow() throws Exception {
            createStaffUser("Librarian Quynh", "lib.wf3@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF3");
            User member = createActiveMember("Reader An", "an.wf3@booknet.test", "MB-WF3-01", "BN-WF3-01");
            Book book1 = createPublishedBookWithCopies("WF3-B1", "Effective Java", "978-0134685991", "WF3-CP-01");
            Book book2 = createPublishedBookWithCopies("WF3-B2", "Java Concurrency", "978-0321349606", "WF3-CP-02");

            // 1. Member opens /loans/confirm and submits 2-book request
            MockHttpSession memberSession = loginAs("an.wf3@booknet.test", PASSWORD, "/");
            FormPage confirmPage = getFormPage("/loans/confirm?bookId=" + book1.getId() + "&bookId=" + book2.getId(), memberSession);
            assertThat(confirmPage.html())
                    .contains("Confirm loan")
                    .contains("Effective Java")
                    .contains("Java Concurrency")
                    .contains("name=\"termsAccepted\"");

            mvc.perform(post("/loans/confirm")
                            .session(confirmPage.session())
                            .param("_csrf", confirmPage.csrf())
                            .param("bookIds", book1.getId().toString(), book2.getId().toString())
                            .param("termsAccepted", "true"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/my-books"))
                    .andExpect(flash().attributeExists("successMessage"));

            List<BorrowRequest> requests = borrowRequestRepository.findAll();
            assertThat(requests).hasSize(1);
            BorrowRequest req = requests.getFirst();
            assertThat(req.getStatus()).isEqualTo(BorrowRequestStatus.PENDING);
            assertThat(reservationRepository.findAll()).hasSize(2)
                    .allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(ReservationStatus.PENDING));

            // Member sees pending request in My Books
            String myBooksPending = mvc.perform(get("/member/my-books").session(memberSession))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(myBooksPending).contains("LOAN REQUESTS (PENDING PICKUP)").contains("Awaiting librarian");

            // 2. Librarian views Pending Approval tab and approves request
            MockHttpSession librarianSession = loginAs("lib.wf3@booknet.test", PASSWORD, "/staff/members");
            FormPage deskPending = getFormPage("/staff/loans?tab=pending_approval", librarianSession);
            assertThat(deskPending.html()).contains(req.getRequestCode()).contains("Approve").contains("Reject");

            mvc.perform(post("/staff/loans/requests/{id}/approve", req.getId())
                            .session(deskPending.session())
                            .param("_csrf", deskPending.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/loans?tab=awaiting_handover"))
                    .andExpect(flash().attributeExists("successMessage"));
            assertThat(borrowRequestRepository.findById(req.getId()).orElseThrow().getStatus())
                    .isEqualTo(BorrowRequestStatus.APPROVED);

            String awaitingHtml = mvc.perform(get("/staff/loans").session(librarianSession).param("tab", "awaiting_handover"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(awaitingHtml).contains(req.getRequestCode()).contains("Hand Over Books");

            // 3. Librarian verifies member and scans both barcodes at /staff/loans/receive-return
            FormPage checkoutPage = getFormPage(
                    "/staff/loans/receive-return?keyword=an.wf3@booknet.test&requestId=" + req.getId(), librarianSession);
            assertThat(checkoutPage.html())
                    .contains("Reader An")
                    .contains("Patron is eligible for borrowing")
                    .contains("name=\"copyBarcode\"");

            mvc.perform(post("/staff/loans/checkout")
                            .session(checkoutPage.session())
                            .param("_csrf", checkoutPage.csrf())
                            .param("requestId", req.getId().toString())
                            .param("copyBarcode", "WF3-CP-01\nWF3-CP-02")
                            .param("notes", "Verified member ID at desk"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/loans?tab=active_loans"))
                    .andExpect(flash().attributeExists("successMessage"));

            // Verify DB transitions
            assertThat(borrowRequestRepository.findById(req.getId()).orElseThrow().getStatus())
                    .isEqualTo(BorrowRequestStatus.COMPLETED);
            assertThat(reservationRepository.findAll())
                    .allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(ReservationStatus.FULFILLED));
            assertThat(bookCopyRepository.findByBarcode("WF3-CP-01").orElseThrow().getStatus())
                    .isEqualTo(CopyStatus.BORROWED);
            assertThat(bookCopyRepository.findByBarcode("WF3-CP-02").orElseThrow().getStatus())
                    .isEqualTo(CopyStatus.BORROWED);

            List<Loan> loans = loanRepository.findAll();
            assertThat(loans).hasSize(1);
            Loan activeLoan = loans.getFirst();
            assertThat(activeLoan.getMember().getId()).isEqualTo(member.getId());
            assertThat(activeLoan.getStatus()).isEqualTo(LoanStatus.BORROWING);
            assertThat(activeLoan.getDueDate()).isEqualTo(LocalDate.now().plusDays(14));
            assertThat(loanItemRepository.findByLoan_Id(activeLoan.getId())).hasSize(2)
                    .allSatisfy(item -> assertThat(item.getStatus()).isEqualTo(LoanItemStatus.BORROWING));

            // 4. Member sees active loan, barcodes, and due date in My Books
            String myBooksActive = mvc.perform(get("/member/my-books").session(memberSession))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(myBooksActive)
                    .contains("Effective Java")
                    .contains("Java Concurrency")
                    .contains("WF3-CP-01")
                    .contains("WF3-CP-02")
                    .contains("14 days left");
        }

        @Test
        @DisplayName("ST-03-02: Librarian rejects request with reason; Checkout rejects invalid barcode")
        void rejectBorrowRequestWithReasonAndInvalidBarcodeCheckout() throws Exception {
            createStaffUser("Librarian Binh", "lib.wf3b@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF3B");
            createActiveMember("Reader Chi", "chi.wf3b@booknet.test", "MB-WF3B-01", "BN-WF3B-01");
            Book book1 = createPublishedBookWithCopies("WF3B-1", "Design Patterns", "978-0201633610", "WF3B-CP-1");
            Book book2 = createPublishedBookWithCopies("WF3B-2", "Pragmatic Programmer", "978-0135957059", "WF3B-CP-2");

            MockHttpSession memberSession = loginAs("chi.wf3b@booknet.test", PASSWORD, "/");
            MockHttpSession librarianSession = loginAs("lib.wf3b@booknet.test", PASSWORD, "/staff/members");

            // Request 1 -> Rejected with reason
            FormPage confirm1 = getFormPage("/loans/confirm?bookId=" + book1.getId(), memberSession);
            mvc.perform(post("/loans/confirm")
                            .session(confirm1.session())
                            .param("_csrf", confirm1.csrf())
                            .param("bookIds", book1.getId().toString())
                            .param("termsAccepted", "true"))
                    .andExpect(status().is3xxRedirection());
            BorrowRequest req1 = borrowRequestRepository.findAll().getFirst();

            FormPage deskPage = getFormPage("/staff/loans?tab=pending_approval", librarianSession);
            mvc.perform(post("/staff/loans/requests/{id}/reject", req1.getId())
                            .session(deskPage.session())
                            .param("_csrf", deskPage.csrf())
                            .param("reason", "Book copy reserved for exhibition"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/loans?tab=pending_approval"))
                    .andExpect(flash().attribute("successMessage", "Borrow request rejected."));

            BorrowRequest rejected = borrowRequestRepository.findById(req1.getId()).orElseThrow();
            assertThat(rejected.getStatus()).isEqualTo(BorrowRequestStatus.REJECTED);
            assertThat(rejected.getRejectionReason()).isEqualTo("Book copy reserved for exhibition");

            // Request 2 -> Approved, then checkout with mismatched barcode fails cleanly
            FormPage confirm2 = getFormPage("/loans/confirm?bookId=" + book2.getId(), memberSession);
            mvc.perform(post("/loans/confirm")
                            .session(confirm2.session())
                            .param("_csrf", confirm2.csrf())
                            .param("bookIds", book2.getId().toString())
                            .param("termsAccepted", "true"))
                    .andExpect(status().is3xxRedirection());
            BorrowRequest req2 = borrowRequestRepository.findAll().stream()
                    .filter(r -> !r.getId().equals(req1.getId())).findFirst().orElseThrow();

            FormPage deskPage2 = getFormPage("/staff/loans?tab=pending_approval", librarianSession);
            mvc.perform(post("/staff/loans/requests/{id}/approve", req2.getId())
                            .session(deskPage2.session())
                            .param("_csrf", deskPage2.csrf()))
                    .andExpect(status().is3xxRedirection());

            FormPage handoverPage = getFormPage("/staff/loans/receive-return?requestId=" + req2.getId(), librarianSession);
            mvc.perform(post("/staff/loans/checkout")
                            .session(handoverPage.session())
                            .param("_csrf", handoverPage.csrf())
                            .param("requestId", req2.getId().toString())
                            .param("copyBarcode", "WF3B-CP-1")) // wrong title's barcode!
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/loans/receive-return?requestId=" + req2.getId()))
                    .andExpect(flash().attributeExists("errorMessage"));

            assertThat(borrowRequestRepository.findById(req2.getId()).orElseThrow().getStatus())
                    .isEqualTo(BorrowRequestStatus.APPROVED);
            assertThat(loanRepository.findAll()).isEmpty();
        }

        @Test
        @DisplayName("ST-03-03: Borrow form enforces terms validation, unpaid fine gate, CSRF, and staff authorization")
        void borrowValidationUnpaidFineAndSecurityChecks() throws Exception {
            User member = createActiveMember("Reader Duc", "duc.wf3c@booknet.test", "MB-WF3C-01", "BN-WF3C-01");
            Book book = createPublishedBookWithCopies("WF3C-1", "System Design", "978-1736049112", "WF3C-CP-1");
            MockHttpSession memberSession = loginAs("duc.wf3c@booknet.test", PASSWORD, "/");

            // Member blocked from staff circulation desk (403)
            mvc.perform(get("/staff/loans").session(memberSession)).andExpect(status().isForbidden());

            // Missing CSRF on POST /loans/confirm -> 403
            mvc.perform(post("/loans/confirm")
                            .session(memberSession)
                            .param("bookIds", book.getId().toString())
                            .param("termsAccepted", "true"))
                    .andExpect(status().isForbidden());

            // Unchecked termsAccepted -> re-renders borrowing/confirm with validation error
            FormPage confirmPage = getFormPage("/loans/confirm?bookId=" + book.getId(), memberSession);
            mvc.perform(post("/loans/confirm")
                            .session(confirmPage.session())
                            .param("_csrf", confirmPage.csrf())
                            .param("bookIds", book.getId().toString())
                            .param("termsAccepted", "false"))
                    .andExpect(status().isOk())
                    .andExpect(view().name("borrowing/confirm"))
                    .andExpect(model().attributeHasFieldErrors("borrowForm", "termsAccepted"));
            assertThat(borrowRequestRepository.findAll()).isEmpty();

            // Unpaid fine blocks borrow eligibility & submission
            BookCopy copy = bookCopyRepository.findByBarcode("WF3C-CP-1").orElseThrow();
            Loan returnedLoan = loanRepository.saveAndFlush(Loan.builder()
                    .member(member).copy(copy).dueDate(LocalDate.now().minusDays(2)).status(LoanStatus.RETURNED).build());
            fineRepository.saveAndFlush(Fine.builder()
                    .loan(returnedLoan).member(member).amount(new BigDecimal("10000.00"))
                    .reason(FineReason.OVERDUE).status(FineStatus.UNPAID).fineCode("FN-BLOCK-01").build());

            FormPage blockedConfirm = getFormPage("/loans/confirm?bookId=" + book.getId(), memberSession);
            BorrowConfirmView view = (BorrowConfirmView) blockedConfirm.result().getModelAndView().getModel().get("view");
            assertThat(view.eligibleToBorrow()).isFalse();

            mvc.perform(post("/loans/confirm")
                            .session(blockedConfirm.session())
                            .param("_csrf", blockedConfirm.csrf())
                            .param("bookIds", book.getId().toString())
                            .param("termsAccepted", "true"))
                    .andExpect(status().isOk())
                    .andExpect(view().name("borrowing/confirm"))
                    .andExpect(model().attributeExists("errorMessage"));
            assertThat(borrowRequestRepository.findAll()).isEmpty();
        }
    }

    // =========================================================================
    // WORKFLOW 04 — Reservation and Pickup
    // =========================================================================

    @Nested
    @DisplayName("Workflow 04 — Reservation & Pickup")
    class Workflow04ReservationTests {

        @Test
        @DisplayName("ST-04-01: Members B & C reserve unavailable title -> Return auto-holds FIFO for B + notification -> Librarian fulfills pickup -> Loan created")
        void autoFifoHoldAndPickupFulfillmentFlow() throws Exception {
            createStaffUser("Librarian Hoa", "lib.wf4@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF4");
            User borrowerA = createActiveMember("Member A", "a.wf4@booknet.test", "MB-WF4-A", "BN-WF4-A");
            User memberB = createActiveMember("Member B", "b.wf4@booknet.test", "MB-WF4-B", "BN-WF4-B");
            User memberC = createActiveMember("Member C", "c.wf4@booknet.test", "MB-WF4-C", "BN-WF4-C");
            Book book = createPublishedBookWithCopies("WF4-BK-1", "Designing Data-Intensive Apps", "978-1449373320", "WF4-CP-1");
            BookCopy copy1 = bookCopyRepository.findByBarcode("WF4-CP-1").orElseThrow();
            createActiveLoanDirectly(borrowerA, copy1, LocalDate.now().plusDays(7));

            // 1. Member B sees Reserve book on details page and reserves
            MockHttpSession sessionB = loginAs("b.wf4@booknet.test", PASSWORD, "/");
            FormPage detailB = getFormPage("/catalog/" + book.getId(), sessionB);
            assertThat(detailB.html()).contains("Reserve book").contains("action=\"/member/reservations\"");

            mvc.perform(post("/member/reservations")
                            .session(detailB.session())
                            .param("_csrf", detailB.csrf())
                            .param("bookId", book.getId().toString()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/reservations"))
                    .andExpect(flash().attributeExists("successMessage"));

            // 2. Member C also joins the FIFO queue (position 2)
            MockHttpSession sessionC = loginAs("c.wf4@booknet.test", PASSWORD, "/");
            FormPage detailC = getFormPage("/catalog/" + book.getId(), sessionC);
            mvc.perform(post("/member/reservations")
                            .session(detailC.session())
                            .param("_csrf", detailC.csrf())
                            .param("bookId", book.getId().toString()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/reservations"));

            String queueHtmlC = mvc.perform(get("/member/reservations").session(sessionC))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(queueHtmlC).contains("Waiting for a copy").contains("02 / 02 readers");

            // 3. Borrower A returns copy -> Librarian checks in as GOOD -> Auto FIFO holds copy for Member B
            MockHttpSession librarianSession = loginAs("lib.wf4@booknet.test", PASSWORD, "/staff/members");
            FormPage returnPage = getFormPage("/staff/loans/receive-return?barcode=WF4-CP-1", librarianSession);
            mvc.perform(post("/staff/loans/return")
                            .session(returnPage.session())
                            .param("_csrf", returnPage.csrf())
                            .param("barcode", "WF4-CP-1")
                            .param("condition", "GOOD"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrlPattern("/staff/loans/receipts/RR-*"));

            assertThat(bookCopyRepository.findById(copy1.getId()).orElseThrow().getStatus()).isEqualTo(CopyStatus.RESERVED);
            Reservation resB = reservationRepository.findAll().stream()
                    .filter(r -> r.getMember().getId().equals(memberB.getId())).findFirst().orElseThrow();
            Reservation resC = reservationRepository.findAll().stream()
                    .filter(r -> r.getMember().getId().equals(memberC.getId())).findFirst().orElseThrow();
            assertThat(resB.getStatus()).isEqualTo(ReservationStatus.READY);
            assertThat(resB.getAssignedCopy().getId()).isEqualTo(copy1.getId());
            assertThat(resB.getPickupUntil()).isAfter(LocalDateTime.now().plusHours(24));
            assertThat(resC.getStatus()).isEqualTo(ReservationStatus.PENDING);

            // 4. Member B sees Ready banner & RESERVATION_READY notification
            String readyHtmlB = mvc.perform(get("/member/reservations").session(sessionB))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(readyHtmlB).contains("A book is waiting for you").contains("Ready for pickup").contains("WF4-CP-1");

            String notifHtmlB = mvc.perform(get("/member/notifications").session(sessionB).param("filter", "reservations"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(notifHtmlB).contains("Your reserved book is ready");

            // 5. Librarian confirms pickup at /staff/reservations/{id}/fulfill -> Loan created for Member B
            FormPage staffResReady = getFormPage("/staff/reservations?tab=ready", librarianSession);
            assertThat(staffResReady.html()).contains("Hand over / Fulfill loan");

            mvc.perform(post("/staff/reservations/{id}/fulfill", resB.getId())
                            .session(staffResReady.session())
                            .param("_csrf", staffResReady.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/reservations?tab=history"))
                    .andExpect(flash().attributeExists("successMessage"));

            assertThat(reservationRepository.findById(resB.getId()).orElseThrow().getStatus())
                    .isEqualTo(ReservationStatus.FULFILLED);
            assertThat(bookCopyRepository.findById(copy1.getId()).orElseThrow().getStatus())
                    .isEqualTo(CopyStatus.BORROWED);
            assertThat(loanRepository.findAll().stream()
                    .filter(l -> l.getMember().getId().equals(memberB.getId()) && l.getStatus() == LoanStatus.BORROWING))
                    .hasSize(1);

            // Verify Queues and History tabs render cleanly
            mvc.perform(get("/staff/reservations").session(librarianSession).param("tab", "queues"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Designing Data-Intensive Apps")));
            mvc.perform(get("/staff/reservations").session(librarianSession).param("tab", "history"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Member B")));
        }

        @Test
        @DisplayName("ST-04-02: Manual librarian hold -> Member B cancels READY hold -> Copy auto-promoted to FIFO Member C")
        void manualHoldAndCancellationPromotesNextFifoReader() throws Exception {
            createStaffUser("Librarian Lan", "lib.wf4b@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF4B");
            User memberB = createActiveMember("Member B2", "b2.wf4@booknet.test", "MB-WF4B-1", "BN-WF4B-1");
            User memberC = createActiveMember("Member C2", "c2.wf4@booknet.test", "MB-WF4B-2", "BN-WF4B-2");
            Book book = createPublishedBookWithCopies("WF4B-BK", "Domain-Driven Design", "978-0321125217", "WF4B-CP-1");
            BookCopy copy1 = bookCopyRepository.findByBarcode("WF4B-CP-1").orElseThrow();

            // Seed two PENDING reservations in FIFO order while copy1 is AVAILABLE for manual hold
            Reservation resB = reservationRepository.saveAndFlush(Reservation.builder()
                    .book(book).member(memberB).status(ReservationStatus.PENDING)
                    .reservedAt(LocalDateTime.now().minusHours(2)).build());
            Reservation resC = reservationRepository.saveAndFlush(Reservation.builder()
                    .book(book).member(memberC).status(ReservationStatus.PENDING)
                    .reservedAt(LocalDateTime.now().minusHours(1)).build());

            // 1. Librarian manually places available copy on hold for Member B
            MockHttpSession librarianSession = loginAs("lib.wf4b@booknet.test", PASSWORD, "/staff/members");
            FormPage pendingTab = getFormPage("/staff/reservations?tab=pending", librarianSession);
            assertThat(pendingTab.html()).contains("Hold available copy");

            mvc.perform(post("/staff/reservations/{id}/assign-copy", resB.getId())
                            .session(pendingTab.session())
                            .param("_csrf", pendingTab.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/reservations?tab=ready"))
                    .andExpect(flash().attributeExists("successMessage"));

            assertThat(reservationRepository.findById(resB.getId()).orElseThrow().getStatus()).isEqualTo(ReservationStatus.READY);
            assertThat(bookCopyRepository.findById(copy1.getId()).orElseThrow().getStatus()).isEqualTo(CopyStatus.RESERVED);

            // 2. Member B opens cancel confirmation and cancels READY reservation -> Member C auto-promoted
            MockHttpSession sessionB = loginAs("b2.wf4@booknet.test", PASSWORD, "/");
            FormPage cancelConfirm = getFormPage("/member/reservations?cancelId=" + resB.getId(), sessionB);
            assertThat(cancelConfirm.html()).contains("CONFIRM RESERVATION CANCELLATION");

            mvc.perform(post("/member/reservations/{id}/cancel", resB.getId())
                            .session(cancelConfirm.session())
                            .param("_csrf", cancelConfirm.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/reservations"))
                    .andExpect(flash().attribute("successMessage", "Your reservation has been canceled."));

            assertThat(reservationRepository.findById(resB.getId()).orElseThrow().getStatus())
                    .isEqualTo(ReservationStatus.CANCELLED);
            Reservation promotedC = reservationRepository.findById(resC.getId()).orElseThrow();
            assertThat(promotedC.getStatus()).isEqualTo(ReservationStatus.READY);
            assertThat(promotedC.getAssignedCopy().getId()).isEqualTo(copy1.getId());
            assertThat(bookCopyRepository.findById(copy1.getId()).orElseThrow().getStatus()).isEqualTo(CopyStatus.RESERVED);
            assertThat(notificationRepository.findAll().stream()
                    .filter(n -> n.getUser().getId().equals(memberC.getId()) && n.getType() == NotificationType.RESERVATION_READY))
                    .isNotEmpty();
        }

        @Test
        @DisplayName("ST-04-03: Expired hold releases copy back to AVAILABLE & reserving a book with shelf copies is rejected")
        void expiredHoldReleasesCopyAndAvailableBookCannotBeReserved() throws Exception {
            createStaffUser("Librarian Mai", "lib.wf4c@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF4C");
            User memberB = createActiveMember("Member Exp", "exp.wf4@booknet.test", "MB-WF4C-1", "BN-WF4C-1");
            Book book = createPublishedBookWithCopies("WF4C-BK", "Algorithms", "978-0262046305", "WF4C-CP-1");
            BookCopy copy1 = bookCopyRepository.findByBarcode("WF4C-CP-1").orElseThrow();
            copy1.setStatus(CopyStatus.RESERVED);
            bookCopyRepository.saveAndFlush(copy1);

            Reservation expiredHold = reservationRepository.saveAndFlush(Reservation.builder()
                    .book(book).member(memberB).assignedCopy(copy1)
                    .status(ReservationStatus.READY)
                    .reservedAt(LocalDateTime.now().minusDays(4))
                    .readyAt(LocalDateTime.now().minusDays(3))
                    .pickupUntil(LocalDateTime.now().minusHours(2))
                    .build());

            // Librarian triggers expire-holds
            MockHttpSession librarianSession = loginAs("lib.wf4c@booknet.test", PASSWORD, "/staff/members");
            FormPage readyTab = getFormPage("/staff/reservations?tab=ready", librarianSession);
            // Note: GET /staff/reservations lazily expires overdue holds as well; POST expire-holds also works cleanly
            mvc.perform(post("/staff/reservations/expire-holds")
                            .session(readyTab.session())
                            .param("_csrf", readyTab.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/reservations?tab=ready"))
                    .andExpect(flash().attributeExists("successMessage"));

            assertThat(reservationRepository.findById(expiredHold.getId()).orElseThrow().getStatus())
                    .isEqualTo(ReservationStatus.EXPIRED);
            assertThat(bookCopyRepository.findById(copy1.getId()).orElseThrow().getStatus())
                    .isEqualTo(CopyStatus.AVAILABLE);

            // Member sees Pickup window expired in Canceled tab
            MockHttpSession memberSession = loginAs("exp.wf4@booknet.test", PASSWORD, "/");
            String canceledHtml = mvc.perform(get("/member/reservations").session(memberSession).param("tab", "canceled"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(canceledHtml).contains("Pickup window expired");

            // Attempting to reserve while copy is AVAILABLE on shelf is rejected
            FormPage myResPage = getFormPage("/member/reservations", memberSession);
            mvc.perform(post("/member/reservations")
                            .session(myResPage.session())
                            .param("_csrf", myResPage.csrf())
                            .param("bookId", book.getId().toString()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/reservations"))
                    .andExpect(flash().attributeExists("errorMessage"));
        }
    }

    // =========================================================================
    // WORKFLOW 05 — Loan Renewal
    // =========================================================================

    @Nested
    @DisplayName("Workflow 05 — Loan Renewal")
    class Workflow05RenewalTests {

        @Test
        @DisplayName("ST-05-01: Member requests renewal -> Librarian extends (+7d) -> Due date updates -> 2nd renewal denied")
        void renewalRequestExtendAndOneTimeLimitFlow() throws Exception {
            createStaffUser("Librarian Linh", "lib.wf5@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF5");
            User member = createActiveMember("Reader Phuong", "phuong.wf5@booknet.test", "MB-WF5-1", "BN-WF5-1");
            Book book = createPublishedBookWithCopies("WF5-BK-1", "Spring in Action", "978-1617297571", "WF5-CP-1");
            BookCopy copy = bookCopyRepository.findByBarcode("WF5-CP-1").orElseThrow();
            LocalDate initialDue = LocalDate.now().plusDays(10);
            Loan loan = createActiveLoanDirectly(member, copy, initialDue);
            LoanItem item = loanItemRepository.findByLoan_Id(loan.getId()).getFirst();

            // 1. Member sees eligible renewal and submits POST /member/loans/{loanId}/renew
            MockHttpSession memberSession = loginAs("phuong.wf5@booknet.test", PASSWORD, "/");
            FormPage myBooks = getFormPage("/member/my-books", memberSession);
            assertThat(myBooks.html()).contains("Eligible for a 7-day renewal");

            mvc.perform(post("/member/loans/{id}/renew", loan.getId())
                            .session(myBooks.session())
                            .param("_csrf", myBooks.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/my-books"))
                    .andExpect(flash().attributeExists("successMessage"));

            Loan pendingRenew = loanRepository.findById(loan.getId()).orElseThrow();
            assertThat(pendingRenew.getStatus()).isEqualTo(LoanStatus.RENEW_PENDING);
            assertThat(pendingRenew.getDueDate()).isEqualTo(initialDue);

            String myBooksPending = mvc.perform(get("/member/my-books").session(memberSession))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(myBooksPending).contains("Renewal requested - Waiting for librarian");

            // 2. Librarian extends active loan item (+7 days)
            MockHttpSession librarianSession = loginAs("lib.wf5@booknet.test", PASSWORD, "/staff/members");
            FormPage activeLoansPage = getFormPage("/staff/loans?tab=active_loans", librarianSession);
            assertThat(activeLoansPage.html()).contains("Extend (+7d)");

            mvc.perform(post("/staff/loans/renew/{id}", item.getId())
                            .session(activeLoansPage.session())
                            .param("_csrf", activeLoansPage.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/loans?tab=active_loans"))
                    .andExpect(flash().attribute("successMessage", "Loan extended successfully by 7 days."));

            LocalDate extendedDue = initialDue.plusDays(7);
            LoanItem updatedItem = loanItemRepository.findById(item.getId()).orElseThrow();
            Loan updatedLoan = loanRepository.findById(loan.getId()).orElseThrow();
            assertThat(updatedItem.getDueDate()).isEqualTo(extendedDue);
            assertThat(updatedItem.getRenewCount()).isEqualTo(1);
            assertThat(updatedLoan.getDueDate()).isEqualTo(extendedDue);
            assertThat(updatedLoan.getStatus()).isEqualTo(LoanStatus.BORROWING);

            // 3. Member sees Renew limit reached (1/1); second renewal denied for both Member & Librarian
            FormPage myBooksAfter = getFormPage("/member/my-books", memberSession);
            assertThat(myBooksAfter.html()).contains("Renew limit reached (1/1)");

            mvc.perform(post("/member/loans/{id}/renew", loan.getId())
                            .session(myBooksAfter.session())
                            .param("_csrf", myBooksAfter.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/my-books"))
                    .andExpect(flash().attributeExists("errorMessage"));

            FormPage activeAfter = getFormPage("/staff/loans?tab=active_loans", librarianSession);
            mvc.perform(post("/staff/loans/renew/{id}", item.getId())
                            .session(activeAfter.session())
                            .param("_csrf", activeAfter.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/loans?tab=active_loans"))
                    .andExpect(flash().attributeExists("errorMessage"));

            assertThat(loanItemRepository.findById(item.getId()).orElseThrow().getDueDate()).isEqualTo(extendedDue);
        }

        @Test
        @DisplayName("ST-05-02: Overdue loans and books with pending reservations are denied renewal and keep original due date")
        void overdueAndReservedLoansCannotBeRenewed() throws Exception {
            createStaffUser("Librarian Quang", "lib.wf5b@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF5B");
            User member = createActiveMember("Reader Son", "son.wf5b@booknet.test", "MB-WF5B-1", "BN-WF5B-1");
            User waiter = createActiveMember("Reader Trang", "trang.wf5b@booknet.test", "MB-WF5B-2", "BN-WF5B-2");
            Book overdueBook = createPublishedBookWithCopies("WF5B-1", "Overdue Title", "978-0134190440", "WF5B-CP-1");
            Book reservedBook = createPublishedBookWithCopies("WF5B-2", "Reserved Title", "978-0596007126", "WF5B-CP-2");

            LocalDate pastDue = LocalDate.now().minusDays(2);
            Loan overdueLoan = createActiveLoanDirectly(member,
                    bookCopyRepository.findByBarcode("WF5B-CP-1").orElseThrow(), pastDue);
            LoanItem overdueItem = loanItemRepository.findByLoan_Id(overdueLoan.getId()).getFirst();

            LocalDate futureDue = LocalDate.now().plusDays(5);
            Loan reservedLoan = createActiveLoanDirectly(member,
                    bookCopyRepository.findByBarcode("WF5B-CP-2").orElseThrow(), futureDue);
            LoanItem reservedItem = loanItemRepository.findByLoan_Id(reservedLoan.getId()).getFirst();
            reservationRepository.saveAndFlush(Reservation.builder()
                    .book(reservedBook).member(waiter).status(ReservationStatus.PENDING)
                    .reservedAt(LocalDateTime.now().minusHours(1)).build());

            MockHttpSession memberSession = loginAs("son.wf5b@booknet.test", PASSWORD, "/");
            MockHttpSession librarianSession = loginAs("lib.wf5b@booknet.test", PASSWORD, "/staff/members");

            // Member page flags both conditions
            FormPage myBooks = getFormPage("/member/my-books", memberSession);
            assertThat(myBooks.html()).contains("Cannot renew (Reserved by another reader)");

            // Member renewal attempts denied
            mvc.perform(post("/member/loans/{id}/renew", overdueLoan.getId())
                            .session(myBooks.session()).param("_csrf", myBooks.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(flash().attributeExists("errorMessage"));
            mvc.perform(post("/member/loans/{id}/renew", reservedLoan.getId())
                            .session(myBooks.session()).param("_csrf", myBooks.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(flash().attributeExists("errorMessage"));

            // Librarian desk renewal attempts also denied; due dates unchanged
            FormPage deskActive = getFormPage("/staff/loans?tab=active_loans", librarianSession);
            mvc.perform(post("/staff/loans/renew/{id}", overdueItem.getId())
                            .session(deskActive.session()).param("_csrf", deskActive.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(flash().attributeExists("errorMessage"));
            mvc.perform(post("/staff/loans/renew/{id}", reservedItem.getId())
                            .session(deskActive.session()).param("_csrf", deskActive.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(flash().attributeExists("errorMessage"));

            assertThat(loanItemRepository.findById(overdueItem.getId()).orElseThrow().getDueDate()).isEqualTo(pastDue);
            assertThat(loanItemRepository.findById(reservedItem.getId()).orElseThrow().getDueDate()).isEqualTo(futureDue);
        }
    }

    // =========================================================================
    // WORKFLOW 06 — Return, Condition Assessment, and Receipt
    // =========================================================================

    @Nested
    @DisplayName("Workflow 06 — Return, Condition Assessment & Receipt")
    class Workflow06ReturnReceiptTests {

        @Test
        @DisplayName("ST-06-01: Multi-book overdue return (GOOD + DAMAGED) -> Keeps loan open until last copy -> Records fines & issues receipts")
        void multiCopyOverdueGoodAndDamagedReturnFlow() throws Exception {
            createStaffUser("Librarian Tam", "lib.wf6@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF6");
            User member = createActiveMember("Reader Vinh", "vinh.wf6@booknet.test", "MB-WF6-1", "BN-WF6-1");
            Book b1 = createPublishedBookWithCopies("WF6-B1", "Clean Coder", "978-0137081073", "WF6-CP-1");
            Book b2 = createPublishedBookWithCopies("WF6-B2", "Clean Agile", "978-0135781869", "WF6-CP-2");
            BookCopy c1 = bookCopyRepository.findByBarcode("WF6-CP-1").orElseThrow();
            BookCopy c2 = bookCopyRepository.findByBarcode("WF6-CP-2").orElseThrow();
            c1.setStatus(CopyStatus.BORROWED);
            c2.setStatus(CopyStatus.BORROWED);
            bookCopyRepository.saveAllAndFlush(List.of(c1, c2));

            LocalDate overdueDue = LocalDate.now().minusDays(3);
            Loan multiLoan = loanRepository.saveAndFlush(Loan.builder()
                    .member(member).copy(c1).dueDate(overdueDue).status(LoanStatus.BORROWING).renewCount(0).build());
            LoanItem item1 = loanItemRepository.saveAndFlush(LoanItem.builder()
                    .loan(multiLoan).copy(c1).dueDate(overdueDue).status(LoanItemStatus.BORROWING).renewCount(0).build());
            LoanItem item2 = loanItemRepository.saveAndFlush(LoanItem.builder()
                    .loan(multiLoan).copy(c2).dueDate(overdueDue).status(LoanItemStatus.BORROWING).renewCount(0).build());

            // 1. Member submits return request in advance
            MockHttpSession memberSession = loginAs("vinh.wf6@booknet.test", PASSWORD, "/");
            FormPage returnDetail = getFormPage("/member/loans/" + multiLoan.getId() + "/return-detail", memberSession);
            mvc.perform(post("/member/loans/{id}/return", multiLoan.getId())
                            .session(returnDetail.session())
                            .param("_csrf", returnDetail.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/my-books"))
                    .andExpect(flash().attributeExists("successMessage"));
            assertThat(loanItemRepository.findById(item1.getId()).orElseThrow().getStatus())
                    .isEqualTo(LoanItemStatus.RETURN_REQUESTED);
            assertThat(loanItemRepository.findById(item2.getId()).orElseThrow().getStatus())
                    .isEqualTo(LoanItemStatus.RETURN_REQUESTED);

            // 2. Librarian sees both in Pending Returns, then checks in Copy 1 as GOOD (3 days late = 15,000 VND)
            MockHttpSession librarianSession = loginAs("lib.wf6@booknet.test", PASSWORD, "/staff/members");
            String pendingReturnsHtml = mvc.perform(get("/staff/loans").session(librarianSession).param("tab", "pending_returns"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(pendingReturnsHtml).contains("WF6-CP-1").contains("WF6-CP-2");

            FormPage checkIn1 = getFormPage("/staff/loans/receive-return?barcode=WF6-CP-1", librarianSession);
            MvcResult res1 = mvc.perform(post("/staff/loans/return")
                            .session(checkIn1.session())
                            .param("_csrf", checkIn1.csrf())
                            .param("barcode", "WF6-CP-1")
                            .param("condition", "GOOD"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrlPattern("/staff/loans/receipts/RR-*"))
                    .andReturn();

            String receipt1Url = res1.getResponse().getRedirectedUrl();
            String receipt1Html = mvc.perform(get(receipt1Url).session(librarianSession))
                    .andExpect(status().isOk())
                    .andExpect(view().name("librarian/receipt"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(receipt1Html).contains("Official Return Receipt").contains("WF6-CP-1").contains("GOOD");

            // Parent multi-item loan MUST remain open while copy 2 is still unreturned
            assertThat(loanRepository.findById(multiLoan.getId()).orElseThrow().getStatus())
                    .isNotEqualTo(LoanStatus.RETURNED);
            assertThat(bookCopyRepository.findById(c1.getId()).orElseThrow().getStatus()).isEqualTo(CopyStatus.AVAILABLE);

            // 3. Librarian checks in Copy 2 as DAMAGED (15,000 overdue + 50,000 damage = 65,000 VND)
            FormPage checkIn2 = getFormPage("/staff/loans/receive-return?barcode=WF6-CP-2", librarianSession);
            MvcResult res2 = mvc.perform(post("/staff/loans/return")
                            .session(checkIn2.session())
                            .param("_csrf", checkIn2.csrf())
                            .param("barcode", "WF6-CP-2")
                            .param("condition", "DAMAGED")
                            .param("conditionNotes", "Water damage on back cover"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrlPattern("/staff/loans/receipts/RR-*"))
                    .andReturn();

            String receipt2Html = mvc.perform(get(res2.getResponse().getRedirectedUrl()).session(librarianSession))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(receipt2Html)
                    .contains("Official Return Receipt")
                    .contains("WF6-CP-2")
                    .contains("DAMAGED")
                    .contains("Water damage on back cover");

            // Parent loan is now closed; copy 2 is DAMAGED; fines total 15k + 15k + 50k = 80k UNPAID
            assertThat(loanRepository.findById(multiLoan.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.RETURNED);
            assertThat(bookCopyRepository.findById(c2.getId()).orElseThrow().getStatus()).isEqualTo(CopyStatus.DAMAGED);
            List<Fine> createdFines = fineRepository.findAll();
            BigDecimal totalUnpaid = createdFines.stream()
                    .filter(f -> f.getStatus() == FineStatus.UNPAID)
                    .map(Fine::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(totalUnpaid).isEqualByComparingTo("80000.00");
            assertThat(createdFines).anySatisfy(f -> {
                assertThat(f.getReason()).isEqualTo(FineReason.DAMAGED);
                assertThat(f.getAmount()).isEqualByComparingTo("50000.00");
            });

            FormPage staffFines = getFormPage("/staff/fines?status=UNPAID", librarianSession);
            assertThat(staffFines.html())
                    .contains("Fine reason", "3 days overdue", "@ 5,000 ₫/day", "Damaged copy", "50,000 ₫")
                    .doesNotContain("1 day overdue", "1 days");

            // 4. Member views return confirmation & history receipt
            String memberReceiptHtml = mvc.perform(get("/member/loans/{id}/return-detail", multiLoan.getId())
                            .session(memberSession))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(memberReceiptHtml).contains("Your book is back at booknet.").contains("Return confirmed");

            String historyReceiptHtml = mvc.perform(get("/member/my-books")
                            .session(memberSession)
                            .param("tab", "history")
                            .param("receiptId", multiLoan.getId().toString()))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(historyReceiptHtml).contains("Return Receipt");

            // Staff history tab also renders returned/damaged items cleanly
            String staffHistoryHtml = mvc.perform(get("/staff/loans").session(librarianSession).param("tab", "history"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(staffHistoryHtml)
                    .contains("Clean Coder")
                    .contains("Clean Agile")
                    .contains("GOOD")
                    .contains("DAMAGED")
                    .contains("15000.00")
                    .contains("65000.00");
        }

        @Test
        @DisplayName("ST-06-02: LOST copy check-in records 100,000 VND fine, marks copy LOST, does NOT auto-hold for waiting queue; unknown barcode rejected")
        void lostCopyCheckInAndInvalidBarcodeHandling() throws Exception {
            createStaffUser("Librarian Vy", "lib.wf6b@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF6B");
            User borrower = createActiveMember("Reader Lost", "lost.wf6b@booknet.test", "MB-WF6B-1", "BN-WF6B-1");
            User waiter = createActiveMember("Reader Wait", "wait.wf6b@booknet.test", "MB-WF6B-2", "BN-WF6B-2");
            Book book = createPublishedBookWithCopies("WF6B-1", "Rare Edition", "978-0201896831", "WF6B-CP-1");
            BookCopy copy = bookCopyRepository.findByBarcode("WF6B-CP-1").orElseThrow();
            Loan loan = createActiveLoanDirectly(borrower, copy, LocalDate.now().plusDays(5));
            Reservation waiting = reservationRepository.saveAndFlush(Reservation.builder()
                    .book(book).member(waiter).status(ReservationStatus.PENDING)
                    .reservedAt(LocalDateTime.now().minusHours(1)).build());

            MockHttpSession librarianSession = loginAs("lib.wf6b@booknet.test", PASSWORD, "/staff/members");
            FormPage checkInPage = getFormPage("/staff/loans/receive-return", librarianSession);

            // Unknown barcode rejected
            mvc.perform(post("/staff/loans/return")
                            .session(checkInPage.session())
                            .param("_csrf", checkInPage.csrf())
                            .param("barcode", "NO-SUCH-BARCODE")
                            .param("condition", "GOOD"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/loans/receive-return?barcode=NO-SUCH-BARCODE"))
                    .andExpect(flash().attributeExists("errorMessage"));

            // LOST check-in -> 100,000 VND fine, copy LOST, waiting reservation untouched
            mvc.perform(post("/staff/loans/return")
                            .session(checkInPage.session())
                            .param("_csrf", checkInPage.csrf())
                            .param("barcode", "WF6B-CP-1")
                            .param("condition", "LOST")
                            .param("conditionNotes", "Reported lost by member"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrlPattern("/staff/loans/receipts/RR-*"));

            assertThat(bookCopyRepository.findById(copy.getId()).orElseThrow().getStatus()).isEqualTo(CopyStatus.LOST);
            assertThat(loanRepository.findById(loan.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.RETURNED);
            assertThat(reservationRepository.findById(waiting.getId()).orElseThrow().getStatus())
                    .isEqualTo(ReservationStatus.PENDING);

            List<Fine> fines = fineRepository.findAll();
            assertThat(fines).hasSize(1);
            assertThat(fines.getFirst().getReason()).isEqualTo(FineReason.LOST);
            assertThat(fines.getFirst().getStatus()).isEqualTo(FineStatus.UNPAID);
            assertThat(fines.getFirst().getAmount()).isEqualByComparingTo("100000.00");

            FormPage staffFines = getFormPage("/staff/fines?status=UNPAID", librarianSession);
            assertThat(staffFines.html())
                    .contains("Lost copy", "100,000 ₫")
                    .doesNotContain("class=\"overdue-tag\"", "₫/day");
        }
    }

    // =========================================================================
    // WORKFLOW 07 — Fine Payment and Reconciliation
    // =========================================================================

    @Nested
    @DisplayName("Workflow 07 — Fine Payment & Reconciliation (Desk & PayOS QR)")
    class Workflow07FinePaymentTests {

        @Test
        @DisplayName("ST-07-01a: Member views Estimated & Finalized UNPAID fines -> Librarian confirms desk payment -> PAID + AuditLog + borrow eligibility restored")
        void deskFineCollectionAndEligibilityRestoration() throws Exception {
            User librarian = createStaffUser("Librarian Yen", "lib.wf7@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF7");
            User member = createActiveMember("Reader Hoang", "hoang.wf7@booknet.test", "MB-WF7-1", "BN-WF7-1");
            createPublishedBookWithCopies("WF7-B1", "Overdue Active Book", "978-0132350881", "WF7-CP-1");
            Book b2 = createPublishedBookWithCopies("WF7-B2", "Returned Fine Book", "978-0132350882", "WF7-CP-2", "WF7-CP-3");
            BookCopy c1 = bookCopyRepository.findByBarcode("WF7-CP-1").orElseThrow();
            BookCopy c2 = bookCopyRepository.findByBarcode("WF7-CP-2").orElseThrow();

            // Active overdue loan (generates ESTIMATED fine)
            createActiveLoanDirectly(member, c1, LocalDate.now().minusDays(2));

            // Finalized UNPAID fine (15,000 VND)
            Loan returnedLoan = loanRepository.saveAndFlush(Loan.builder()
                    .member(member).copy(c2).dueDate(LocalDate.now().minusDays(3)).status(LoanStatus.RETURNED).build());
            Fine unpaidFine = fineRepository.saveAndFlush(Fine.builder()
                    .loan(returnedLoan).member(member).amount(new BigDecimal("15000.00"))
                    .reason(FineReason.OVERDUE).status(FineStatus.UNPAID).overdueDays(3)
                    .dailyRate(new BigDecimal("5000.00")).fineCode("FN-2026-7001").build());

            // 1. Member sees both Estimated and Finalized Unpaid fines on /member/fines
            MockHttpSession memberSession = loginAs("hoang.wf7@booknet.test", PASSWORD, "/");
            String finesHtml = mvc.perform(get("/member/fines").session(memberSession))
                    .andExpect(status().isOk())
                    .andExpect(view().name("member/fines/list"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(finesHtml)
                    .contains("Estimated · Not finalized")
                    .contains("Finalized · Unpaid")
                    .contains("Pay via QR");

            // Unpaid fine blocks borrow confirmation eligibility
            FormPage blockedBorrow = getFormPage("/loans/confirm?bookId=" + b2.getId(), memberSession);
            BorrowConfirmView beforePay = (BorrowConfirmView) blockedBorrow.result().getModelAndView().getModel().get("view");
            assertThat(beforePay.eligibleToBorrow()).isFalse();

            // 2. Librarian confirms desk payment via POST /staff/fines/{id}/collect (real session + CSRF)
            MockHttpSession librarianSession = loginAs("lib.wf7@booknet.test", PASSWORD, "/staff/members");
            FormPage staffCsrfHost = getFormPage("/staff/members", librarianSession);

            // Missing CSRF is rejected
            mvc.perform(post("/staff/fines/{id}/collect", unpaidFine.getId())
                            .session(staffCsrfHost.session()))
                    .andExpect(status().isForbidden());

            mvc.perform(post("/staff/fines/{id}/collect", unpaidFine.getId())
                            .session(staffCsrfHost.session())
                            .param("_csrf", staffCsrfHost.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/staff/fines"))
                    .andExpect(flash().attributeExists("successMessage"));

            Fine paidFine = fineRepository.findById(unpaidFine.getId()).orElseThrow();
            assertThat(paidFine.getStatus()).isEqualTo(FineStatus.PAID);
            assertThat(paidFine.getPaymentMethod()).isEqualTo("AT_DESK");
            assertThat(paidFine.getConfirmedByStaff().getId()).isEqualTo(librarian.getId());
            assertThat(auditLogRepository.findAll()).anySatisfy(log ->
                    assertThat(log.getAction()).isEqualTo("FINE_CONFIRMED"));

            // 3. Member sees Paid/Settled & regains borrow eligibility (no unpaid fines remain)
            String finesAfterHtml = mvc.perform(get("/member/fines").session(memberSession))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(finesAfterHtml).contains("Settled");

            FormPage restoredBorrow = getFormPage("/loans/confirm?bookId=" + b2.getId(), memberSession);
            BorrowConfirmView afterPay = (BorrowConfirmView) restoredBorrow.result().getModelAndView().getModel().get("view");
            assertThat(afterPay.eligibleToBorrow()).isTrue();
        }

        @Test
        @DisplayName("ST-07-01b: Staff Fines UI page renders UNPAID fines with member/book details when open-in-view=false (exposes DEF-01)")
        void staffFinesPageRendersWithOpenInViewDisabled() throws Exception {
            createStaffUser("Librarian FineUI", "lib.wf7ui@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-WF7UI");
            User member = createActiveMember("Reader FineUI", "member.wf7ui@booknet.test", "MB-WF7UI", "BN-WF7UI");
            createPublishedBookWithCopies("WF7UI-B1", "Fine UI Book", "978-0132350887", "WF7UI-CP-1");
            BookCopy c1 = bookCopyRepository.findByBarcode("WF7UI-CP-1").orElseThrow();

            Loan returnedLoan = loanRepository.saveAndFlush(Loan.builder()
                    .member(member).copy(c1).dueDate(LocalDate.now().minusDays(3)).status(LoanStatus.RETURNED).build());
            fineRepository.saveAndFlush(Fine.builder()
                    .loan(returnedLoan).member(member).amount(new BigDecimal("15000.00"))
                    .reason(FineReason.OVERDUE).status(FineStatus.UNPAID).overdueDays(3)
                    .dailyRate(new BigDecimal("5000.00")).fineCode("FN-2026-7099").build());

            MockHttpSession librarianSession = loginAs("lib.wf7ui@booknet.test", PASSWORD, "/staff/members");
            FormPage staffFines = getFormPage("/staff/fines?status=UNPAID", librarianSession);
            assertThat(staffFines.html())
                    .contains("Fine Management")
                    .contains("FN-2026-7099")
                    .contains("Reader FineUI")
                    .contains("Fine UI Book")
                    .contains("Confirm Payment (At Desk)");
        }

        @Test
        @DisplayName("ST-07-02: PayOS QR 2-step checkout, invalid/valid signed webhook (CSRF-exempt), polling confirmation, cancel, and authorization checks")
        void payOsQrCheckoutWebhookPollingCancelAndSecurityFlow() throws Exception {
            User member = createActiveMember("Reader PayOS", "pay.wf7b@booknet.test", "MB-WF7B-1", "BN-WF7B-1");
            User otherMember = createActiveMember("Other Reader", "other.wf7b@booknet.test", "MB-WF7B-2", "BN-WF7B-2");
            Book book = createPublishedBookWithCopies("WF7B-BK", "Payments Architecture", "978-0132350889", "WF7B-CP-1", "WF7B-CP-2");
            BookCopy c1 = bookCopyRepository.findByBarcode("WF7B-CP-1").orElseThrow();
            BookCopy c2 = bookCopyRepository.findByBarcode("WF7B-CP-2").orElseThrow();

            Loan l1 = loanRepository.saveAndFlush(Loan.builder()
                    .member(member).copy(c1).dueDate(LocalDate.now().minusDays(3)).status(LoanStatus.RETURNED).build());
            Loan l2 = loanRepository.saveAndFlush(Loan.builder()
                    .member(member).copy(c2).dueDate(LocalDate.now().minusDays(4)).status(LoanStatus.RETURNED).build());
            Fine fineA = fineRepository.saveAndFlush(Fine.builder()
                    .loan(l1).member(member).amount(new BigDecimal("15000.00")).reason(FineReason.OVERDUE)
                    .status(FineStatus.UNPAID).overdueDays(3).dailyRate(new BigDecimal("5000.00")).fineCode("FN-2026-7101").build());
            Fine fineB = fineRepository.saveAndFlush(Fine.builder()
                    .loan(l2).member(member).amount(new BigDecimal("20000.00")).reason(FineReason.OVERDUE)
                    .status(FineStatus.UNPAID).overdueDays(4).dailyRate(new BigDecimal("5000.00")).fineCode("FN-2026-7102").build());

            MockHttpSession memberSession = loginAs("pay.wf7b@booknet.test", PASSWORD, "/");
            MockHttpSession otherSession = loginAs("other.wf7b@booknet.test", PASSWORD, "/");

            // Security: other member cannot pay someone else's fine; member cannot call staff collect
            mvc.perform(get("/member/fines/{id}/pay", fineA.getId()).session(otherSession)).andExpect(status().isForbidden());
            mvc.perform(post("/staff/fines/{id}/collect", fineA.getId()).session(memberSession)).andExpect(status().isForbidden());

            // 1. Step 1 Review page -> Step 2 Confirm POST creates PayOS QR link
            FormPage reviewA = getFormPage("/member/fines/" + fineA.getId() + "/pay", memberSession);
            assertThat(reviewA.html()).contains("Confirm Your Payment Details").contains("Confirm and Continue to PayOS");

            mvc.perform(post("/member/fines/{id}/pay/confirm", fineA.getId())
                            .session(reviewA.session())
                            .param("_csrf", reviewA.csrf()))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/fines/" + fineA.getId() + "/pay/checkout"));
            assertThat(payOsCreateCount.get()).isEqualTo(1);

            String qrHtml = mvc.perform(get("/member/fines/{id}/pay/checkout", fineA.getId()).session(memberSession))
                    .andExpect(status().isOk())
                    .andExpect(view().name("member/fines/pay"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(qrHtml).contains("booknet VietQR · PayOS").contains("id=\"qr-container\"");

            // Return URL while PENDING redirects back to checkout with warning; Cancel redirects to /member/fines
            mvc.perform(get("/member/fines/{id}/pay/return", fineA.getId()).session(memberSession))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/fines/" + fineA.getId() + "/pay/checkout"))
                    .andExpect(flash().attributeExists("warningMessage"));

            mvc.perform(get("/member/fines/{id}/pay/cancel", fineA.getId()).session(memberSession))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/member/fines"))
                    .andExpect(flash().attributeExists("cancelMessage"));
            assertThat(fineRepository.findById(fineA.getId()).orElseThrow().getStatus()).isEqualTo(FineStatus.UNPAID);

            // 2. Webhook with tampered signature (no CSRF, no auth) rejected -> stays UNPAID
            Fine persistedA = fineRepository.findById(fineA.getId()).orElseThrow();
            Map<String, Object> webhookData = new LinkedHashMap<>();
            webhookData.put("orderCode", persistedA.getPayosOrderCode());
            webhookData.put("amount", 15000);
            webhookData.put("description", "BN Fine " + fineA.getId());
            webhookData.put("currency", "VND");

            mvc.perform(post("/api/webhooks/payos")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(JSON.writeValueAsString(Map.of(
                                    "code", "00", "desc", "success", "data", webhookData, "signature", "invalid-sig"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(false));
            assertThat(fineRepository.findById(fineA.getId()).orElseThrow().getStatus()).isEqualTo(FineStatus.UNPAID);

            // 3. Webhook with valid HMAC-SHA256 signature (CSRF bypassed) -> marks PAID idempotently
            String validWebhookBody = JSON.writeValueAsString(Map.of(
                    "code", "00", "desc", "success", "data", webhookData, "signature", signWebhookData(webhookData)));
            mvc.perform(post("/api/webhooks/payos").contentType(MediaType.APPLICATION_JSON).content(validWebhookBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true));
            mvc.perform(post("/api/webhooks/payos").contentType(MediaType.APPLICATION_JSON).content(validWebhookBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true));

            Fine paidA = fineRepository.findById(fineA.getId()).orElseThrow();
            assertThat(paidA.getStatus()).isEqualTo(FineStatus.PAID);
            assertThat(paidA.getPaymentMethod()).isEqualTo("PAYOS_QR");
            assertThat(auditLogRepository.findAll().stream()
                    .filter(a -> "FINE_PAID_PAYOS".equals(a.getAction())).count()).isEqualTo(1);

            // 4. Polling path confirms fineB when PayOS status switches to PAID
            FormPage reviewB = getFormPage("/member/fines/" + fineB.getId() + "/pay", memberSession);
            mvc.perform(post("/member/fines/{id}/pay/confirm", fineB.getId())
                            .session(reviewB.session()).param("_csrf", reviewB.csrf()))
                    .andExpect(status().is3xxRedirection());

            mvc.perform(get("/member/fines/{id}/payos/status", fineB.getId()).session(memberSession))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PENDING"));

            remotePayOsStatus.set("PAID");
            mvc.perform(get("/member/fines/{id}/payos/status", fineB.getId()).session(memberSession))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("PAID"))
                    .andExpect(jsonPath("$.redirectUrl").value("/member/fines?paid=true"));
            assertThat(fineRepository.findById(fineB.getId()).orElseThrow().getStatus()).isEqualTo(FineStatus.PAID);

            String listAfterHtml = mvc.perform(get("/member/fines").session(memberSession).param("paid", "true"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(listAfterHtml).contains("Payment confirmed!").contains("PayOS QR");
        }
    }

    // =========================================================================
    // FULL CROSS-ACTOR CONTINUOUS E2E LIFECYCLE (Workflows 01 -> 07 chained)
    // =========================================================================

    @Test
    @DisplayName("ST-E2E-01: Continuous 7-workflow lifecycle chaining Guest -> Member A/B -> Admin -> Librarian")
    void fullSevenWorkflowContinuousLifecycle() throws Exception {
        createStaffUser("System Admin", "admin.e2e@booknet.test", UserRole.ROLE_ADMIN, "ADM-E2E");
        createStaffUser("System Librarian", "lib.e2e@booknet.test", UserRole.ROLE_LIBRARIAN, "LIB-E2E");
        User memberB = createActiveMember("Reader B E2E", "memberb.e2e@booknet.test", "MB-E2E-B", "BN-E2E-B");

        // --- [WF 01] Guest registers, verifies email, logs in as Member A (Pending card) ---
        FormPage regPage = getFormPage("/register", null);
        mvc.perform(post("/register")
                        .session(regPage.session()).param("_csrf", regPage.csrf())
                        .param("fullName", "Reader A E2E")
                        .param("email", "membera.e2e@booknet.test")
                        .param("phone", "0988776655")
                        .param("password", PASSWORD)
                        .param("confirmPassword", PASSWORD)
                        .param("termsAccepted", "true"))
                .andExpect(status().is3xxRedirection());
        String token = extractLatestEmailToken();
        mvc.perform(get("/verify-email").param("token", token)).andExpect(status().is3xxRedirection());
        User memberA = userRepository.findByEmail("membera.e2e@booknet.test").orElseThrow();
        MockHttpSession sessionA = loginAs("membera.e2e@booknet.test", PASSWORD, "/");

        // Librarian activates Member A's library card
        MockHttpSession libSession = loginAs("lib.e2e@booknet.test", PASSWORD, "/staff/members");
        FormPage cardPage = getFormPage("/staff/members/" + memberA.getId(), libSession);
        mvc.perform(post("/staff/members/{id}/activate", memberA.getId())
                        .session(cardPage.session()).param("_csrf", cardPage.csrf())
                        .param("identityChecked", "true")
                        .param("expiresOn", LocalDate.now().plusYears(1).toString()))
                .andExpect(status().is3xxRedirection());
        assertThat(memberEligibilityService.isEligible(memberA.getId())).isTrue();

        // --- [WF 02] Admin creates Author, Category, Draft book -> publishes -> Librarian adds copy E2E-CP-01 ---
        MockHttpSession adminSession = loginAs("admin.e2e@booknet.test", PASSWORD, "/admin/dashboard");
        FormPage authorPage = getFormPage("/admin/authors/create", adminSession);
        mvc.perform(multipart("/admin/authors/create")
                        .session(authorPage.session()).param("_csrf", authorPage.csrf())
                        .param("name", "Eric Evans"))
                .andExpect(status().is3xxRedirection());
        Author author = authorRepository.findAll().getFirst();

        FormPage catPage = getFormPage("/admin/categories/create", adminSession);
        mvc.perform(post("/admin/categories/create")
                        .session(catPage.session()).param("_csrf", catPage.csrf())
                        .param("name", "Enterprise Design"))
                .andExpect(status().is3xxRedirection());
        Category category = categoryRepository.findAll().getFirst();

        FormPage createBookPage = getFormPage("/admin/books/create", adminSession);
        mvc.perform(multipart("/admin/books/create")
                        .session(createBookPage.session()).param("_csrf", createBookPage.csrf())
                        .param("title", "Blue Book DDD")
                        .param("bookCode", "E2E-DDD-01")
                        .param("isbn", "978-0321125215")
                        .param("authorIds", author.getId().toString())
                        .param("categoryIds", category.getId().toString())
                        .param("language", "en")
                        .param("publishYear", "2003")
                        .param("pageCount", "560"))
                .andExpect(status().is3xxRedirection());
        Book book = bookRepository.findAll().getFirst();

        FormPage publishPage = getFormPage("/admin/books/" + book.getId() + "/edit", adminSession);
        mvc.perform(multipart("/admin/books/{id}/publish", book.getId())
                        .session(publishPage.session()).param("_csrf", publishPage.csrf())
                        .param("title", "Blue Book DDD")
                        .param("bookCode", "E2E-DDD-01")
                        .param("isbn", "978-0321125215")
                        .param("authorIds", author.getId().toString())
                        .param("categoryIds", category.getId().toString())
                        .param("language", "en")
                        .param("publishYear", "2003")
                        .param("pageCount", "560"))
                .andExpect(status().is3xxRedirection());

        FormPage libCopyPage = getFormPage("/admin/books/" + book.getId() + "/edit", libSession);
        mvc.perform(post("/admin/books/{bookId}/copies/create", book.getId())
                        .session(libCopyPage.session()).param("_csrf", libCopyPage.csrf())
                        .param("barcode", "E2E-CP-01")
                        .param("shelfLocation", "F3-E01"))
                .andExpect(status().is3xxRedirection());

        // Guest discovers published book on catalog
        mvc.perform(get("/catalog").param("keyword", "Blue Book DDD"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Available · 1/1 copies")));

        // --- [WF 03] Member A requests borrow -> Librarian approves -> Librarian checks out E2E-CP-01 ---
        FormPage confirmLoan = getFormPage("/loans/confirm?bookId=" + book.getId(), sessionA);
        mvc.perform(post("/loans/confirm")
                        .session(confirmLoan.session()).param("_csrf", confirmLoan.csrf())
                        .param("bookIds", book.getId().toString())
                        .param("termsAccepted", "true"))
                .andExpect(status().is3xxRedirection());
        BorrowRequest borrowReq = borrowRequestRepository.findAll().getFirst();

        FormPage deskApprove = getFormPage("/staff/loans?tab=pending_approval", libSession);
        mvc.perform(post("/staff/loans/requests/{id}/approve", borrowReq.getId())
                        .session(deskApprove.session()).param("_csrf", deskApprove.csrf()))
                .andExpect(status().is3xxRedirection());

        FormPage deskHandover = getFormPage("/staff/loans/receive-return?requestId=" + borrowReq.getId(), libSession);
        mvc.perform(post("/staff/loans/checkout")
                        .session(deskHandover.session()).param("_csrf", deskHandover.csrf())
                        .param("requestId", borrowReq.getId().toString())
                        .param("copyBarcode", "E2E-CP-01"))
                .andExpect(status().is3xxRedirection());

        Loan loanA = loanRepository.findAll().getFirst();
        LoanItem itemA = loanItemRepository.findByLoan_Id(loanA.getId()).getFirst();
        assertThat(loanA.getDueDate()).isEqualTo(LocalDate.now().plusDays(14));

        // --- [WF 05] Member A requests renewal -> Librarian extends (+7 days -> +21 days from today) ---
        FormPage myBooksA = getFormPage("/member/my-books", sessionA);
        mvc.perform(post("/member/loans/{id}/renew", loanA.getId())
                        .session(myBooksA.session()).param("_csrf", myBooksA.csrf()))
                .andExpect(status().is3xxRedirection());

        FormPage deskExtend = getFormPage("/staff/loans?tab=active_loans", libSession);
        mvc.perform(post("/staff/loans/renew/{id}", itemA.getId())
                        .session(deskExtend.session()).param("_csrf", deskExtend.csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(loanItemRepository.findById(itemA.getId()).orElseThrow().getDueDate())
                .isEqualTo(LocalDate.now().plusDays(21));

        // --- [WF 04 part 1] Member B reserves unavailable title ---
        MockHttpSession sessionB = loginAs("memberb.e2e@booknet.test", PASSWORD, "/");
        FormPage detailB = getFormPage("/catalog/" + book.getId(), sessionB);
        mvc.perform(post("/member/reservations")
                        .session(detailB.session()).param("_csrf", detailB.csrf())
                        .param("bookId", book.getId().toString()))
                .andExpect(status().is3xxRedirection());
        Reservation resB = reservationRepository.findAll().stream()
                .filter(r -> r.getMember().getId().equals(memberB.getId())).findFirst().orElseThrow();
        assertThat(resB.getStatus()).isEqualTo(ReservationStatus.PENDING);

        // --- [WF 06] Advance due date to 2 days overdue -> Member A requests return -> Librarian checks in GOOD ---
        LocalDate twoDaysAgo = LocalDate.now().minusDays(2);
        Loan reloadLoanA = loanRepository.findById(loanA.getId()).orElseThrow();
        reloadLoanA.setDueDate(twoDaysAgo);
        loanRepository.saveAndFlush(reloadLoanA);
        LoanItem reloadItemA = loanItemRepository.findById(itemA.getId()).orElseThrow();
        reloadItemA.setDueDate(twoDaysAgo);
        loanItemRepository.saveAndFlush(reloadItemA);

        FormPage retDetailA = getFormPage("/member/loans/" + loanA.getId() + "/return-detail", sessionA);
        mvc.perform(post("/member/loans/{id}/return", loanA.getId())
                        .session(retDetailA.session()).param("_csrf", retDetailA.csrf()))
                .andExpect(status().is3xxRedirection());

        FormPage deskReturn = getFormPage("/staff/loans/receive-return?barcode=E2E-CP-01", libSession);
        MvcResult receiptRes = mvc.perform(post("/staff/loans/return")
                        .session(deskReturn.session()).param("_csrf", deskReturn.csrf())
                        .param("barcode", "E2E-CP-01")
                        .param("condition", "GOOD"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/staff/loans/receipts/RR-*"))
                .andReturn();
        mvc.perform(get(receiptRes.getResponse().getRedirectedUrl()).session(libSession))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Official Return Receipt")));

        // Verify side effects: 10,000 VND UNPAID fine for A + E2E-CP-01 auto-held READY for Member B!
        Fine overdueFineA = fineRepository.findAll().stream()
                .filter(f -> f.getMember().getId().equals(memberA.getId())).findFirst().orElseThrow();
        assertThat(overdueFineA.getStatus()).isEqualTo(FineStatus.UNPAID);
        assertThat(overdueFineA.getAmount()).isEqualByComparingTo("10000.00");
        assertThat(reservationRepository.findById(resB.getId()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.READY);

        // --- [WF 04 part 2] Librarian confirms pickup for Member B -> Loan created for Member B ---
        FormPage staffResReady = getFormPage("/staff/reservations?tab=ready", libSession);
        mvc.perform(post("/staff/reservations/{id}/fulfill", resB.getId())
                        .session(staffResReady.session()).param("_csrf", staffResReady.csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(reservationRepository.findById(resB.getId()).orElseThrow().getStatus())
                .isEqualTo(ReservationStatus.FULFILLED);
        assertThat(loanRepository.findAll().stream()
                .filter(l -> l.getMember().getId().equals(memberB.getId()) && l.getStatus() == LoanStatus.BORROWING))
                .hasSize(1);

        // --- [WF 07] Member A pays 10,000 VND fine via PayOS QR + signed webhook -> PAID & eligible again ---
        FormPage reviewFineA = getFormPage("/member/fines/" + overdueFineA.getId() + "/pay", sessionA);
        mvc.perform(post("/member/fines/{id}/pay/confirm", overdueFineA.getId())
                        .session(reviewFineA.session()).param("_csrf", reviewFineA.csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/member/fines/" + overdueFineA.getId() + "/pay/checkout"));

        Fine withOrderCode = fineRepository.findById(overdueFineA.getId()).orElseThrow();
        Map<String, Object> webhookData = new LinkedHashMap<>();
        webhookData.put("orderCode", withOrderCode.getPayosOrderCode());
        webhookData.put("amount", 10000);
        webhookData.put("description", "BN Fine " + withOrderCode.getId());
        webhookData.put("currency", "VND");

        mvc.perform(post("/api/webhooks/payos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of(
                                "code", "00", "desc", "success", "data", webhookData,
                                "signature", signWebhookData(webhookData)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertThat(fineRepository.findById(overdueFineA.getId()).orElseThrow().getStatus()).isEqualTo(FineStatus.PAID);
        String paidFinesHtml = mvc.perform(get("/member/fines").session(sessionA).param("paid", "true"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(paidFinesHtml).contains("Payment confirmed!").contains("PayOS QR");
        assertThat(fineRepository.existsByMember_IdAndStatus(memberA.getId(), FineStatus.UNPAID)).isFalse();
    }
}
