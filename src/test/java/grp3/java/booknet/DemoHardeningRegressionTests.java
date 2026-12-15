package grp3.java.booknet;

import grp3.java.booknet.dto.borrowing.BorrowRequestForm;
import grp3.java.booknet.entity.book.Book;
import grp3.java.booknet.entity.book.BookCopy;
import grp3.java.booknet.entity.book_service.BorrowRequest;
import grp3.java.booknet.entity.book_service.Fine;
import grp3.java.booknet.entity.book_service.Reservation;
import grp3.java.booknet.entity.user.MemberCard;
import grp3.java.booknet.entity.user.User;
import grp3.java.booknet.enums.book.CopyStatus;
import grp3.java.booknet.enums.book.PublicationStatus;
import grp3.java.booknet.enums.book_service.BorrowRequestStatus;
import grp3.java.booknet.enums.book_service.FineReason;
import grp3.java.booknet.enums.book_service.ReservationStatus;
import grp3.java.booknet.enums.book_service.ReturnCondition;
import grp3.java.booknet.enums.user.AuthProvider;
import grp3.java.booknet.enums.user.UserRole;
import grp3.java.booknet.enums.user.UserStatus;
import grp3.java.booknet.repository.book.BookCopyRepository;
import grp3.java.booknet.repository.book.BookRepository;
import grp3.java.booknet.repository.book_service.BorrowRequestRepository;
import grp3.java.booknet.repository.book_service.FineRepository;
import grp3.java.booknet.repository.book_service.ReservationRepository;
import grp3.java.booknet.repository.user.MemberCardRepository;
import grp3.java.booknet.repository.user.UserRepository;
import grp3.java.booknet.security.dto.CustomUserDetails;
import grp3.java.booknet.service.borrowing.BorrowService;
import grp3.java.booknet.service.borrowing.LoanService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:booknet_demo_hardening_tests;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.jpa.open-in-view=false",
        "spring.thymeleaf.prefix=file:src/main/resources/templates/"
})
@Transactional
class DemoHardeningRegressionTests {

    @Autowired MockMvc mvc;
    @Autowired UserRepository userRepository;
    @Autowired MemberCardRepository memberCardRepository;
    @Autowired BookRepository bookRepository;
    @Autowired BookCopyRepository bookCopyRepository;
    @Autowired BorrowService borrowService;
    @Autowired LoanService loanService;
    @Autowired BorrowRequestRepository borrowRequestRepository;
    @Autowired ReservationRepository reservationRepository;
    @Autowired FineRepository fineRepository;

    private User librarian;
    private User member;
    private Book book;
    private BookCopy copy;

    @BeforeEach
    void setUp() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        librarian = userRepository.save(User.builder()
                .fullName("Librarian Hardening")
                .email("lib." + tag + "@booknet.local")
                .password("Password123!")
                .role(UserRole.ROLE_LIBRARIAN)
                .status(UserStatus.ACTIVE)
                .enabled(true)
                .provider(AuthProvider.LOCAL)
                .emailVerified(true)
                .memberCode("LIB-" + tag)
                .build());

        member = userRepository.save(User.builder()
                .fullName("Member Hardening")
                .email("mem." + tag + "@booknet.local")
                .password("Password123!")
                .role(UserRole.ROLE_USER)
                .status(UserStatus.ACTIVE)
                .enabled(true)
                .provider(AuthProvider.LOCAL)
                .emailVerified(true)
                .memberCode("MEM-" + tag)
                .build());

        MemberCard card = new MemberCard();
        card.setUser(member);
        card.setCardNumber("CARD-" + tag);
        card.setIssuedOn(LocalDate.now().minusDays(5));
        card.setExpiresOn(LocalDate.now().plusYears(1));
        memberCardRepository.save(card);
        member.setMemberCard(card);

        book = bookRepository.save(Book.builder()
                .bookCode("BK-" + tag)
                .title("Clean Architecture " + tag)
                .isbn("978" + Math.abs(tag.hashCode() % 1000000000))
                .publicationStatus(PublicationStatus.PUBLISHED)
                .pageCount(400)
                .build());

        copy = bookCopyRepository.save(BookCopy.builder()
                .book(book)
                .barcode("BC-" + tag)
                .shelfLocation("A1-01")
                .status(CopyStatus.AVAILABLE)
                .build());
    }

    @Test
    void gap03CopyRoutesRedirectCleanlyToBookEditPage() throws Exception {
        var staffAuth = user(librarian.getEmail()).authorities(
                new SimpleGrantedAuthority("ROLE_LIBRARIAN"),
                new SimpleGrantedAuthority("COPY_MANAGE"));

        mvc.perform(get("/admin/books/{bookId}/copies", book.getId()).with(staffAuth))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/books/" + book.getId() + "/edit"));

        mvc.perform(get("/admin/books/{bookId}/copies/create", book.getId()).with(staffAuth))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/books/" + book.getId() + "/edit"));

        mvc.perform(get("/admin/books/{bookId}/copies/{copyId}/edit", book.getId(), copy.getId()).with(staffAuth))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/books/" + book.getId() + "/edit"));
    }

    @Test
    void gap05BorrowConfirmPageHasNoNestedFormForRemoveButton() throws Exception {
        String html = mvc.perform(get("/loans/confirm")
                        .param("bookId", String.valueOf(book.getId()))
                        .with(user(new CustomUserDetails(member))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("form=\"remove-book-form-" + book.getId() + "\"")))
                .andExpect(content().string(containsString("id=\"remove-book-form-" + book.getId() + "\"")))
                .andReturn()
                .getResponse()
                .getContentAsString();

        int mainFormStart = html.indexOf("action=\"/loans/confirm\"");
        int mainFormEnd = html.indexOf("</form>", mainFormStart);
        int removeFormStart = html.indexOf("id=\"remove-book-form-" + book.getId() + "\"");
        assertThat(mainFormStart).isPositive();
        assertThat(mainFormEnd).isGreaterThan(mainFormStart);
        assertThat(removeFormStart).isGreaterThan(mainFormEnd);
    }

    @Test
    @WithMockUser(authorities = {"ROLE_LIBRARIAN", "CIRCULATION"})
    void gap06RejectBorrowRequestCancelsLinkedReservationAndAllowsReborrow() {
        BorrowRequestForm form = new BorrowRequestForm();
        form.setBookIds(List.of(book.getId()));
        form.setTermsAccepted(true);
        borrowService.submitBorrowRequest(member.getId(), form);

        BorrowRequest req = borrowRequestRepository.findAll().stream()
                .filter(r -> r.getMember().getId().equals(member.getId()))
                .findFirst()
                .orElseThrow();

        loanService.rejectBorrowRequest(req.getId(), "Out of stock verification", librarian.getEmail());

        BorrowRequest updatedReq = borrowRequestRepository.findById(req.getId()).orElseThrow();
        assertThat(updatedReq.getStatus()).isEqualTo(BorrowRequestStatus.REJECTED);

        List<Reservation> memberReservations = reservationRepository.findAll().stream()
                .filter(r -> r.getMember().getId().equals(member.getId()) && r.getBook().getId().equals(book.getId()))
                .toList();
        assertThat(memberReservations).isNotEmpty();
        assertThat(memberReservations).allMatch(r -> r.getStatus() == ReservationStatus.CANCELLED);

        // Member can immediately submit a fresh request for the same book without 409 conflict
        borrowService.submitBorrowRequest(member.getId(), form);
    }

    @Test
    @WithMockUser(authorities = {"ROLE_LIBRARIAN", "CIRCULATION"})
    void gap07And08DamagedReturnAssignsFineCodeAndRendersFixedFeeLabel() throws Exception {
        BorrowRequestForm form = new BorrowRequestForm();
        form.setBookIds(List.of(book.getId()));
        form.setTermsAccepted(true);
        borrowService.submitBorrowRequest(member.getId(), form);

        BorrowRequest req = borrowRequestRepository.findAll().stream()
                .filter(r -> r.getMember().getId().equals(member.getId()))
                .findFirst()
                .orElseThrow();
        loanService.approveBorrowRequest(req.getId(), librarian.getEmail());
        loanService.handoverLoan(req.getId(), List.of(copy.getBarcode()), "Demo checkout", librarian.getEmail());

        loanService.receiveReturn(copy.getBarcode(), ReturnCondition.DAMAGED, "Torn cover", librarian.getEmail());

        Fine damagedFine = fineRepository.findByMember_Id(member.getId()).stream()
                .filter(f -> f.getReason() == FineReason.DAMAGED)
                .findFirst()
                .orElseThrow();

        assertThat(damagedFine.getFineCode()).isNotBlank().startsWith("FN-");

        mvc.perform(get("/staff/fines").with(user(new CustomUserDetails(librarian))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(damagedFine.getFineCode())))
                .andExpect(content().string(containsString("Damaged copy")))
                .andExpect(content().string(containsString("Fixed damage fee")))
                .andExpect(content().string(not(containsString("@ 5,000 ₫"))));
    }

    @Test
    void gap11ReceiveReturnLookupShowsSuccessBadgeForActiveCard() throws Exception {
        mvc.perform(get("/staff/loans/receive-return")
                        .param("keyword", member.getEmail())
                        .with(user(librarian.getEmail()).authorities(
                                new SimpleGrantedAuthority("ROLE_LIBRARIAN"),
                                new SimpleGrantedAuthority("CIRCULATION"))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("bn-badge-success")))
                .andExpect(content().string(containsString(">Active<")));
    }
}
