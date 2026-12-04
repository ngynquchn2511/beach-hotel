package com.hotel.integration;

import com.hotel.entity.*;
import com.hotel.repository.*;
import com.hotel.security.CustomUserDetails;
import com.hotel.service.BannedWordService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Trang Tu cam (/admin/banned-words): quan tri them tu, canh bao trung chu thuong, bo chan tu co san, thu noi dung,
// quet + an noi dung da dang co tu cam
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BannedWordIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private RoomTypeRepository roomTypeRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ReviewRepository reviewRepository;
    @Autowired private ReviewCommentRepository commentRepository;
    @Autowired private BannedWordRepository bannedWordRepository;
    @Autowired private BannedWordService bannedWordService;
    @Autowired private PasswordEncoder passwordEncoder;

    private Review review;
    private User fan;
    private User admin;
    private User staff;

    @BeforeEach
    void seed() {
        RoomType rt = roomTypeRepository.save(RoomType.builder().name("Ban Suite").basePrice(BigDecimal.valueOf(500000)).maxGuests(2).build());
        Room room = roomRepository.save(Room.builder().roomNumber("BW-" + System.nanoTime() % 100000).roomType(rt)
                .price(BigDecimal.valueOf(500000)).status(RoomStatus.AVAILABLE).build());
        User author = save("Tac Gia Tu Cam", "tacgia.bw@mail.com", "0966000001", UserRole.CUSTOMER);
        fan = save("Ban Doc Tu Cam", "bandoc.bw@mail.com", "0966000002", UserRole.CUSTOMER);
        admin = save("Admin Tu Cam", "admin.bw@mail.com", "0966000003", UserRole.ADMIN);
        staff = save("Le Tan Tu Cam", "letan.bw@mail.com", "0966000004", UserRole.STAFF);
        LocalDate in = LocalDate.now().minusDays(5);
        Booking b = bookingRepository.save(Booking.builder().customer(author).room(room).checkInDate(in).checkOutDate(in.plusDays(1))
                .checkInTime(LocalTime.of(14, 0)).checkOutTime(LocalTime.of(12, 0)).guestName(author.getFullName())
                .guestPhone(author.getPhoneNumber()).guestEmail(author.getEmail()).totalAmount(BigDecimal.valueOf(500000))
                .discountAmount(BigDecimal.ZERO).status(BookingStatus.CHECKED_OUT).build());
        review = reviewRepository.save(Review.builder().booking(b).customer(author).rating(5).comment("Biển đẹp, phòng sạch BWTEST").build());
    }

    // Test chay trong transaction rollback -> nap lai bo loc theo DB that de khong anh huong test khac
    @AfterEach
    void resetFilter() {
        bannedWordService.reload();
    }

    private User save(String name, String email, String phone, UserRole role) {
        return userRepository.save(User.builder().fullName(name).email(email).phoneNumber(phone)
                .password(passwordEncoder.encode("x")).role(role).customerType(CustomerType.NEW).build());
    }

    private void comment(String text, String flashKey, String contains) throws Exception {
        // Lui thoi gian binh luan cu de khong vuong gioi han 15 giay
        commentRepository.findAll().forEach(c -> c.setCreatedAt(LocalDateTime.now().minusMinutes(5)));
        commentRepository.flush();
        mockMvc.perform(post("/reviews/" + review.getId() + "/comments").with(csrf()).with(user(new CustomUserDetails(fan)))
                        .param("content", text))
                .andExpect(flash().attribute(flashKey, containsString(contains)));
    }

    @Test
    void page_adminOnly_showsBuiltinList() throws Exception {
        mockMvc.perform(get("/admin/banned-words").with(user(new CustomUserDetails(admin))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Danh sách có sẵn")))
                .andExpect(content().string(containsString("mất dạy")));
        mockMvc.perform(get("/admin/banned-words").with(user(new CustomUserDetails(staff))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/banned-words").with(csrf()).with(user(new CustomUserDetails(staff))).param("word", "xyz"))
                .andExpect(status().isForbidden());
    }

    @Test
    void addAccentedPhrase_blocksCommentsImmediately_unaccentedStillAllowed() throws Exception {
        comment("Nhân viên như hạch", "successMessage", "");
        mockMvc.perform(post("/admin/banned-words").with(csrf()).with(user(new CustomUserDetails(admin)))
                        .param("word", "  NHƯ   HẠCH ").param("note", "chê nhân viên"))
                .andExpect(flash().attribute("successMessage", containsString("như hạch")));
        BannedWord w = bannedWordRepository.findByWordAndKind("như hạch", BannedWord.Kind.BLOCK).orElseThrow();
        assertThat(w.getCreatedBy()).isEqualTo("Admin Tu Cam");
        comment("Lễ tân như hạch", "errorMessage", "thô tục");
        comment("Le tan nhu hach", "successMessage", "");

        mockMvc.perform(post("/admin/banned-words").with(csrf()).with(user(new CustomUserDetails(admin))).param("word", "như hạch"))
                .andExpect(flash().attribute("errorMessage", containsString("đã có")));

        // Xoa -> het chan
        mockMvc.perform(post("/admin/banned-words/" + w.getId() + "/delete").with(csrf()).with(user(new CustomUserDetails(admin))));
        comment("Bảo vệ như hạch", "successMessage", "");
    }

    @Test
    void plainWord_clashingWithNormalText_needsConfirmation() throws Exception {
        mockMvc.perform(post("/admin/banned-words").with(csrf()).with(user(new CustomUserDetails(admin))).param("word", "lon"))
                .andExpect(flash().attributeExists("clash"))
                .andExpect(flash().attributeCount(2));
        assertThat(bannedWordRepository.findByWordAndKind("lon", BannedWord.Kind.BLOCK)).isEmpty();
        assertThat(bannedWordService.collisions("lon", false)).anyMatch(c -> c.equals("lớn"));

        mockMvc.perform(post("/admin/banned-words").with(csrf()).with(user(new CustomUserDetails(admin)))
                        .param("word", "lon").param("confirm", "true"))
                .andExpect(flash().attributeExists("successMessage"));
        comment("Phòng lớn quá", "errorMessage", "thô tục");

        // Tu khong trung chu nao tren trang -> them luon khong hoi
        mockMvc.perform(post("/admin/banned-words").with(csrf()).with(user(new CustomUserDetails(admin))).param("word", "zuzuxaba"))
                .andExpect(flash().attributeExists("successMessage"));
    }

    @Test
    void allowBuiltin_thenBlockAgain() throws Exception {
        comment("đồ mất dạy", "errorMessage", "thô tục");
        mockMvc.perform(post("/admin/banned-words/allow").with(csrf()).with(user(new CustomUserDetails(admin))).param("text", "mất dạy"))
                .andExpect(flash().attribute("successMessage", containsString("bỏ chặn")));
        comment("đồ mất dạy", "successMessage", "");
        mockMvc.perform(get("/admin/banned-words").with(user(new CustomUserDetails(admin))))
                .andExpect(content().string(containsString("bw-chip off")));

        mockMvc.perform(post("/admin/banned-words").with(csrf()).with(user(new CustomUserDetails(admin)))
                .param("word", "mất dạy").param("confirm", "true"));
        assertThat(bannedWordRepository.findByWordAndKind("mất dạy", BannedWord.Kind.ALLOW)).isEmpty();
        comment("thằng mất dạy", "errorMessage", "thô tục");

        mockMvc.perform(post("/admin/banned-words/allow").with(csrf()).with(user(new CustomUserDetails(admin))).param("text", "khongcotrongfile"))
                .andExpect(flash().attributeExists("errorMessage"));
    }

    @Test
    void testBox_showsMatchedWord() throws Exception {
        mockMvc.perform(get("/admin/banned-words").param("test", "Lễ tân đ.m quá").with(user(new CustomUserDetails(admin))))
                .andExpect(content().string(containsString("Bị chặn")))
                .andExpect(content().string(containsString("<mark class=\"bw\">dm</mark>")));
        mockMvc.perform(get("/admin/banned-words").param("test", "Phòng sạch, view biển").with(user(new CustomUserDetails(admin))))
                .andExpect(content().string(containsString("Hợp lệ")));
    }

    // Binh luan / danh gia dang truoc khi co tu cam: hien trong danh sach quet, an 1 bam (bam lai khong lam hien lai)
    @Test
    void scan_listsOldContent_andHides() throws Exception {
        ReviewComment old = commentRepository.save(ReviewComment.builder().review(review).user(fan)
                .content("Đánh giá láo, đồ khốn nạn OLDBAD").createdAt(LocalDateTime.now().minusDays(3)).build());
        review.setComment("Phòng như cứt OLDREVIEW");
        reviewRepository.save(review);

        mockMvc.perform(get("/admin/banned-words").with(user(new CustomUserDetails(admin))))
                .andExpect(content().string(containsString("OLDBAD")))
                .andExpect(content().string(containsString("OLDREVIEW")));

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/admin/banned-words/hide-comment/" + old.getId()).with(csrf()).with(user(new CustomUserDetails(admin))))
                    .andExpect(status().is3xxRedirection());
            mockMvc.perform(post("/admin/banned-words/hide-review/" + review.getId()).with(csrf()).with(user(new CustomUserDetails(admin))));
        }
        assertThat(commentRepository.findById(old.getId()).orElseThrow().isHidden()).isTrue();
        assertThat(reviewRepository.findById(review.getId()).orElseThrow().isHidden()).isTrue();
        mockMvc.perform(get("/admin/banned-words").with(user(new CustomUserDetails(admin))))
                .andExpect(content().string(not(containsString("OLDBAD"))))
                .andExpect(content().string(not(containsString("OLDREVIEW"))));
    }
}
