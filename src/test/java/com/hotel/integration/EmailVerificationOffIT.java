package com.hotel.integration;

import com.hotel.entity.User;
import com.hotel.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Tat xac thuc email (app.security.email-verification=false): dang ky xong dang nhap duoc ngay
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "app.security.email-verification=false")
class EmailVerificationOffIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;

    @Test
    void registration_activeImmediately_canLogin() throws Exception {
        mockMvc.perform(post("/register").with(csrf())
                        .param("fullName", "Khach Khong Kich Hoat").param("email", "khongkichhoat@mail.com")
                        .param("phoneNumber", "0934111333")
                        .param("password", "MatKhau123").param("confirmPassword", "MatKhau123"))
                .andExpect(redirectedUrl("/login?registeredActive=true"));

        User user = userRepository.findByEmail("khongkichhoat@mail.com").orElseThrow();
        assertThat(user.isEmailVerified()).isTrue();
        assertThat(user.getEmailVerifyToken()).isNull();

        mockMvc.perform(get("/login").param("registeredActive", "true"))
                .andExpect(content().string(containsString("Mời bạn đăng nhập")));
        mockMvc.perform(post("/login").with(csrf()).param("username", "khongkichhoat@mail.com").param("password", "MatKhau123"))
                .andExpect(redirectedUrl("/customer/rooms"));
    }
}
