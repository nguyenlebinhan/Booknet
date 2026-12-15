package grp3.java.booknet;

import grp3.java.booknet.config.payos.PayOsProperties;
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
import grp3.java.booknet.repository.book.BookCopyRepository;
import grp3.java.booknet.repository.book.BookRepository;
import grp3.java.booknet.repository.book_service.FineRepository;
import grp3.java.booknet.repository.book_service.LoanRepository;
import grp3.java.booknet.repository.user.UserRepository;
import grp3.java.booknet.security.dto.CustomUserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Verifies the application boots cleanly when PayOS environment variables are unset
 * and shows a safe UI fallback instead of HTTP 500, while keeping webhook fail-closed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "payos.client-id=",
        "payos.api-key=",
        "payos.checksum-key="
})
@Transactional
class PayOsFallbackTests {

    private static final String RAW_PASSWORD = TestPasswords.valid();

    @Autowired MockMvc mvc;
    @Autowired PayOsProperties payOsProperties;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired BookRepository books;
    @Autowired BookCopyRepository copies;
    @Autowired LoanRepository loans;
    @Autowired FineRepository fines;
    @MockitoBean JavaMailSender mailSender;

    private User member;
    private User otherMember;
    private Fine unpaidFine;

    @BeforeEach
    void setUp() {
        member = ensureMember("Fallback Member", "payos-fallback@booknet.test");
        otherMember = ensureMember("Other Member", "payos-other@booknet.test");

        Book book = books.save(Book.builder()
                .title("Clean Code")
                .publicationStatus(PublicationStatus.PUBLISHED)
                .build());
        BookCopy copy = copies.save(BookCopy.builder()
                .book(book)
                .barcode("BC-PAYOS-FB-1")
                .status(CopyStatus.AVAILABLE)
                .build());
        Loan loan = loans.save(Loan.builder()
                .copy(copy)
                .member(member)
                .dueDate(LocalDate.now().minusDays(3))
                .status(LoanStatus.RETURNED)
                .build());

        unpaidFine = fines.save(Fine.builder()
                .loan(loan)
                .member(member)
                .amount(new BigDecimal("15000.00"))
                .reason(FineReason.OVERDUE)
                .status(FineStatus.UNPAID)
                .overdueDays(3)
                .dailyRate(new BigDecimal("5000.00"))
                .fineCode("FN-2026-9001")
                .payosOrderCode(777888L)
                .build());
    }

    private User ensureMember(String name, String email) {
        return users.findByEmail(email).orElseGet(() -> users.saveAndFlush(User.builder()
                .fullName(name)
                .email(email)
                .password(passwordEncoder.encode(RAW_PASSWORD))
                .role(UserRole.ROLE_USER)
                .provider(AuthProvider.LOCAL)
                .status(UserStatus.ACTIVE)
                .enabled(true)
                .emailVerified(true)
                .build()));
    }

    @Test
    void payPageShowsFallbackMessageWithoutErrorWhenPayOsUnconfigured() throws Exception {
        assertThat(payOsProperties.isConfigured()).isFalse();

        // The QR/fallback page now lives behind the payment-review step, so the
        // unconfigured notice renders at /pay/checkout; /pay is the review page.
        String html = mvc.perform(get("/member/fines/{id}/pay/checkout", unpaidFine.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(view().name("member/fines/pay"))
                .andExpect(model().attribute("payosConfigured", false))
                .andReturn().getResponse().getContentAsString();

        assertThat(html)
                .contains("Online PayOS QR payment is not configured")
                .contains("FN-2026-9001")
                .contains("Back to Fines")
                .doesNotContain("th:text=");
    }

    @Test
    void payPageRejectsWrongOwnerAndNonUnpaidFine() throws Exception {
        mvc.perform(get("/member/fines/{id}/pay", unpaidFine.getId())
                        .with(user(new CustomUserDetails(otherMember))))
                .andExpect(status().isForbidden());

        unpaidFine.setStatus(FineStatus.PAID);
        fines.saveAndFlush(unpaidFine);

        mvc.perform(get("/member/fines/{id}/pay", unpaidFine.getId())
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void webhookFailsClosedForPaymentsWhenUnconfiguredButAcknowledgesPing() throws Exception {
        // Ping with no data succeeds (no CSRF required)
        mvc.perform(post("/api/webhooks/payos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Payment webhook when unconfigured does NOT mark fine as PAID
        String body = """
                {
                  "code": "00",
                  "data": { "orderCode": 777888, "amount": 15000 },
                  "signature": "anything"
                }
                """;
        mvc.perform(post("/api/webhooks/payos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value(containsString("not configured")));

        assertThat(fines.findById(unpaidFine.getId()).orElseThrow().getStatus())
                .isEqualTo(FineStatus.UNPAID);
    }
}
