package grp3.java.booknet;

import grp3.java.booknet.entity.book.Author;
import grp3.java.booknet.entity.book.Book;
import grp3.java.booknet.entity.book.BookCopy;
import grp3.java.booknet.entity.book.Category;
import grp3.java.booknet.entity.book_service.BookRating;
import grp3.java.booknet.entity.user.User;
import grp3.java.booknet.enums.book.CopyStatus;
import grp3.java.booknet.enums.book.PublicationStatus;
import grp3.java.booknet.enums.user.AuthProvider;
import grp3.java.booknet.enums.user.UserRole;
import grp3.java.booknet.enums.user.UserStatus;
import grp3.java.booknet.repository.book.AuthorRepository;
import grp3.java.booknet.repository.book.BookCopyRepository;
import grp3.java.booknet.repository.book.BookRepository;
import grp3.java.booknet.repository.book.CategoryRepository;
import grp3.java.booknet.repository.book_service.BookRatingRepository;
import grp3.java.booknet.repository.book_service.FavoriteBookRepository;
import grp3.java.booknet.repository.user.UserRepository;
import grp3.java.booknet.security.dto.CustomUserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class BookRatingTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private BookRepository bookRepository;

    @Autowired
    private AuthorRepository authorRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private BookCopyRepository bookCopyRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BookRatingRepository bookRatingRepository;

    @Autowired
    private FavoriteBookRepository favoriteBookRepository;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    private User member1;
    private User member2;
    private Book book;

    @BeforeEach
    void setUp() {
        member1 = userRepository.save(User.builder()
                .fullName("Alice Wonderland")
                .email("alice@booknet.test")
                .password(passwordEncoder.encode("TestPassword123!"))
                .role(UserRole.ROLE_USER)
                .provider(AuthProvider.LOCAL)
                .status(UserStatus.ACTIVE)
                .enabled(true)
                .emailVerified(true)
                .build());

        member2 = userRepository.save(User.builder()
                .fullName("Bob Builder")
                .email("bob@booknet.test")
                .password(passwordEncoder.encode("TestPassword123!"))
                .role(UserRole.ROLE_USER)
                .provider(AuthProvider.LOCAL)
                .status(UserStatus.ACTIVE)
                .enabled(true)
                .emailVerified(true)
                .build());

        Author author = authorRepository.save(Author.builder().name("Arthur Conan Doyle").build());
        Category genre = categoryRepository.save(Category.builder().name("Mystery & Detective").build());

        book = bookRepository.save(Book.builder()
                .title("A Study in Scarlet")
                .bookCode("SH-001")
                .isbn("978-0-14-103435-5")
                .publicationStatus(PublicationStatus.PUBLISHED)
                .authors(Set.of(author))
                .categories(Set.of(genre))
                .build());

        bookCopyRepository.save(BookCopy.builder()
                .book(book)
                .barcode("SH-001-01")
                .shelfLocation("Floor 2 - Shelf B")
                .status(CopyStatus.AVAILABLE)
                .build());
    }

    @Test
    void reviewsArePagedAndRemainExpandedWhenChangingPage() throws Exception {
        java.time.LocalDateTime sameTime = java.time.LocalDateTime.of(2026, 11, 1, 12, 0);
        java.util.List<Long> ids = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++) {
            User reader = userRepository.save(User.builder().fullName("Paging reader " + i)
                    .email("paging" + i + "@booknet.test").role(UserRole.ROLE_USER)
                    .provider(AuthProvider.LOCAL).status(UserStatus.ACTIVE).enabled(true).build());
            BookRating rating = BookRating.builder().book(book).user(reader).rating(4).comment("Page review " + i).build();
            rating.setCreatedAt(sameTime);
            ids.add(bookRatingRepository.saveAndFlush(rating).getId());
        }
        var first = mockMvc.perform(get("/catalog/" + book.getId()))
                .andExpect(status().isOk()).andReturn();
        var firstPage = (org.springframework.data.domain.Page<?>) first.getModelAndView().getModel().get("reviewsPage");
        assertThat(firstPage.getTotalElements()).isEqualTo(7);
        assertThat(firstPage.getContent()).hasSize(5);
        assertThat(((grp3.java.booknet.dto.catalog.BookRatingDto) firstPage.getContent().getFirst()).id()).isEqualTo(ids.getLast());
        assertThat(first.getResponse().getContentAsString()).contains("Review pages", "reviewPage=1", "reviewsOpen=true");
        var second = mockMvc.perform(get("/catalog/" + book.getId()).param("reviewPage", "1").param("reviewsOpen", "true"))
                .andExpect(status().isOk()).andExpect(model().attribute("reviewsOpen", true)).andReturn();
        var secondPage = (org.springframework.data.domain.Page<?>) second.getModelAndView().getModel().get("reviewsPage");
        assertThat(secondPage.getContent()).hasSize(2);
        assertThat(second.getResponse().getContentAsString()).contains("Page 2 of 2", "open=\"open\"");
        mockMvc.perform(get("/catalog/" + book.getId()).param("reviewPage", "99"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Page 2 of 2")));
        mockMvc.perform(get("/catalog/" + book.getId()).param("reviewPage", "-1"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Page 1 of 2")));
    }

    @Test
    void bookWithoutReviewsRendersEmptyCollapsedSection() throws Exception {
        mockMvc.perform(get("/catalog/" + book.getId()))
                .andExpect(status().isOk()).andExpect(model().attribute("reviewsOpen", false))
                .andExpect(content().string(containsString("No reviews yet.")));
    }

    @Test
    @DisplayName("Users can read each book and see the average rating")
    void readBookAndSeeAverageRating() throws Exception {
        // Seed 2 ratings: Alice = 5 stars, Bob = 4 stars -> Avg = 4.5
        bookRatingRepository.save(BookRating.builder()
                .book(book)
                .user(member1)
                .rating(5)
                .comment("Absolute masterpiece! Holmes and Watson's first case.")
                .build());

        bookRatingRepository.save(BookRating.builder()
                .book(book)
                .user(member2)
                .rating(4)
                .comment("Very entertaining and clever.")
                .build());

        // Guest reads the book details
        mockMvc.perform(get("/catalog/" + book.getId()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("ratingSummary"))
                .andExpect(model().attributeExists("reviews"))
                .andExpect(content().string(containsString("4.5 / 5.0")))
                .andExpect(content().string(containsString("(2 reviews)")))
                .andExpect(content().string(containsString("Alice Wonderland")))
                .andExpect(content().string(containsString("Absolute masterpiece! Holmes and Watson&#39;s first case.")))
                .andExpect(content().string(containsString("Bob Builder")));
    }

    @Test
    @DisplayName("Member can submit a rating and review for a book")
    void memberCanSubmitRatingAndReview() throws Exception {
        CustomUserDetails principal = new CustomUserDetails(member1);

        mockMvc.perform(post("/catalog/" + book.getId() + "/rate")
                        .with(user(principal))
                        .with(csrf())
                        .param("rating", "5")
                        .param("comment", "Loved every page of it!"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/catalog/" + book.getId() + "#tab-reviews"))
                .andExpect(flash().attributeExists("ratingSuccessMessage"));

        assertThat(bookRatingRepository.existsByBook_IdAndUser_Id(book.getId(), member1.getId())).isTrue();
        BookRating saved = bookRatingRepository.findByBook_IdAndUser_Id(book.getId(), member1.getId()).orElseThrow();
        assertThat(saved.getRating()).isEqualTo(5);
        assertThat(saved.getComment()).isEqualTo("Loved every page of it!");
    }

    @Test
    @DisplayName("Member can update and delete their own rating")
    void memberCanUpdateAndDeleteRating() throws Exception {
        CustomUserDetails principal = new CustomUserDetails(member1);

        // Submit initial rating
        bookRatingRepository.save(BookRating.builder()
                .book(book)
                .user(member1)
                .rating(5)
                .comment("Initial review")
                .build());

        // Update rating to 3 stars
        mockMvc.perform(post("/catalog/" + book.getId() + "/rate")
                        .with(user(principal))
                        .with(csrf())
                        .param("rating", "3")
                        .param("comment", "Changed my mind after second read."))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/catalog/" + book.getId() + "#tab-reviews"))
                .andExpect(flash().attributeExists("ratingSuccessMessage"));

        BookRating updated = bookRatingRepository.findByBook_IdAndUser_Id(book.getId(), member1.getId()).orElseThrow();
        assertThat(updated.getRating()).isEqualTo(3);
        assertThat(updated.getComment()).isEqualTo("Changed my mind after second read.");

        // Delete rating
        mockMvc.perform(post("/catalog/" + book.getId() + "/rate/delete")
                        .with(user(principal))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/catalog/" + book.getId() + "#tab-reviews"))
                .andExpect(flash().attributeExists("ratingSuccessMessage"));

        assertThat(bookRatingRepository.existsByBook_IdAndUser_Id(book.getId(), member1.getId())).isFalse();
    }

    @Test
    @DisplayName("Reject rating when out of 1-5 range")
    void rejectInvalidRating() throws Exception {
        CustomUserDetails principal = new CustomUserDetails(member1);

        mockMvc.perform(post("/catalog/" + book.getId() + "/rate")
                        .with(user(principal))
                        .with(csrf())
                        .param("rating", "10")
                        .param("comment", "Too high"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("ratingErrorMessage"));

        assertThat(bookRatingRepository.existsByBook_IdAndUser_Id(book.getId(), member1.getId())).isFalse();
    }

    @Test
    @DisplayName("User can access favourite section via /member/favorites and see favourite books tab")
    void userCanAccessFavouriteSection() throws Exception {
        CustomUserDetails principal = new CustomUserDetails(member1);

        // 1. Direct GET /member/favorites redirects to /member/my-books?tab=favorites
        mockMvc.perform(get("/member/favorites")
                        .with(user(principal)))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/member/my-books?tab=favorites"));

        // 2. Load my-books favorites tab
        mockMvc.perform(get("/member/my-books")
                        .param("tab", "favorites")
                        .with(user(principal)))
                .andExpect(status().isOk())
                .andExpect(view().name("borrowing/my-books"))
                .andExpect(content().string(containsString("Favorite books")));
    }
}
