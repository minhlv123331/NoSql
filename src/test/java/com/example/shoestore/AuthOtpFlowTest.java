package com.example.shoestore;

import com.example.shoestore.controller.AuthController;
import com.example.shoestore.model.User;
import com.example.shoestore.repository.UserRepository;
import com.example.shoestore.security.CustomUserDetails;
import com.example.shoestore.security.CustomUserDetailsService;
import com.example.shoestore.security.OAuth2OnlyAccountException;
import com.example.shoestore.service.EmailService;
import com.example.shoestore.service.UserService;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.thymeleaf.context.Context;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AuthOtpFlowTest {

    private static UserRepository inMemoryUserRepo(Map<String, User> storeByEmail) {
        return (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(),
                new Class<?>[]{UserRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        User u = (User) args[0];
                        if (u.getId() == null) {
                            u.setId("u-" + (storeByEmail.size() + 1));
                        }
                        storeByEmail.put(u.getEmail(), u);
                        yield u;
                    }
                    case "findByEmail" -> Optional.ofNullable(storeByEmail.get(args[0]));
                    case "existsByEmail" -> storeByEmail.containsKey(args[0]);
                    default -> null;
                }
        );
    }

    private SpringTemplateEngine buildTemplateEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode("HTML");

        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());
        return engine;
    }

    @Test
    void legacyNullEmailVerified_isTreatedAsVerified_andGoogleOnlyAccountBlockedFromPasswordForm() {
        Map<String, User> store = new HashMap<>();
        User legacyAdmin = User.builder()
                .id("admin-1")
                .email("admin@gmail.com")
                .password("$2a$10$dummy")
                .emailVerified(null)
                .roles(Set.of("ROLE_ADMIN", "ROLE_USER"))
                .build();
        User googleOnly = User.builder()
                .id("google-1")
                .email("googleuser@gmail.com")
                .password(null)
                .provider("GOOGLE")
                .emailVerified(true)
                .roles(Set.of("ROLE_USER"))
                .build();
        store.put(legacyAdmin.getEmail(), legacyAdmin);
        store.put(googleOnly.getEmail(), googleOnly);

        CustomUserDetailsService detailsService = new CustomUserDetailsService(inMemoryUserRepo(store));

        CustomUserDetails adminDetails = (CustomUserDetails) detailsService.loadUserByUsername("  ADMIN@GMAIL.COM ");
        assertTrue(adminDetails.isEnabled());

        assertThrows(OAuth2OnlyAccountException.class,
                () -> detailsService.loadUserByUsername("GoogleUser@gmail.com"));
    }

    @Test
    void otpSecurity_expiry_max5Attempts_cooldown60s_singleUse_andReregister() {
        Map<String, User> store = new HashMap<>();
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        UserService userService = new UserService(inMemoryUserRepo(store), encoder);

        // 1. Validate SĐT VN tùy chọn
        assertThrows(IllegalArgumentException.class,
                () -> userService.registerWithEmailVerification("Nguyễn Văn A", "a@gmail.com", "12345", "123456"));

        // 2. Đăng ký thành công -> chưa kích hoạt, OTP lưu dạng băm không phải plain text
        UserService.RegistrationResult reg =
                userService.registerWithEmailVerification("Nguyễn Văn A", "  TestUser@Gmail.com ", "0912345678", "123456");
        User user = reg.user();
        assertEquals("testuser@gmail.com", user.getEmail());
        assertFalse(user.isEmailVerifiedSafe());
        assertNotNull(reg.rawOtp());
        assertEquals(6, reg.rawOtp().length());
        assertNotNull(user.getOtpCodeHash());
        assertNotEquals(reg.rawOtp(), user.getOtpCodeHash());
        assertFalse(user.getOtpCodeHash().contains(reg.rawOtp()));

        // 3. Không cho gửi lại ngay trong 60 giây
        UserService.OtpCooldownException cooldownEx = assertThrows(UserService.OtpCooldownException.class,
                () -> userService.resendVerificationOtp("testuser@gmail.com"));
        assertTrue(cooldownEx.getRemainingSeconds() > 0 && cooldownEx.getRemainingSeconds() <= 60);

        // 4. Đăng ký lại khi email chưa xác thực -> được phép cập nhật thông tin
        UserService.RegistrationResult rereg =
                userService.registerWithEmailVerification("Nguyễn Văn B", "testuser@gmail.com", "", "654321");
        assertEquals("Nguyễn Văn B", rereg.user().getFullName());
        assertFalse(rereg.otpGenerated());

        // 5. Nhập sai quá 5 lần -> vô hiệu hóa OTP
        String wrongOtp = "000000".equals(reg.rawOtp()) ? "999999" : "000000";
        for (int i = 0; i < 5; i++) {
            assertThrows(IllegalArgumentException.class,
                    () -> userService.verifyEmailOtp("testuser@gmail.com", wrongOtp));
        }
        assertNull(store.get("testuser@gmail.com").getOtpCodeHash());
        assertThrows(IllegalStateException.class,
                () -> userService.verifyEmailOtp("testuser@gmail.com", reg.rawOtp()));

        // 6. Hết 60 giây cooldown -> gửi lại mã mới và test hết hạn sau 10 phút
        store.get("testuser@gmail.com").setOtpLastSentAt(LocalDateTime.now().minusSeconds(61));
        UserService.ResendOtpResult resent = userService.resendVerificationOtp("testuser@gmail.com");
        assertEquals(0, resent.user().getOtpFailedAttempts());

        store.get("testuser@gmail.com").setOtpExpiresAt(LocalDateTime.now().minusMinutes(1));
        assertThrows(IllegalStateException.class,
                () -> userService.verifyEmailOtp("testuser@gmail.com", resent.rawOtp()));

        // 7. Cấp mã mới và xác thực thành công 1 lần duy nhất
        store.get("testuser@gmail.com").setOtpLastSentAt(LocalDateTime.now().minusSeconds(65));
        UserService.ResendOtpResult validResent = userService.resendVerificationOtp("testuser@gmail.com");
        UserService.VerifyOtpOutcome outcome = userService.verifyEmailOtp("testuser@gmail.com", validResent.rawOtp());
        assertEquals(UserService.VerifyOtpOutcome.VERIFIED_NOW, outcome);
        assertTrue(store.get("testuser@gmail.com").isEmailVerifiedSafe());
        assertNull(store.get("testuser@gmail.com").getOtpCodeHash());

        // Dùng lại mã cũ sau khi đã kích hoạt không còn hiệu lực kích hoạt mới (trả ALREADY_VERIFIED)
        assertEquals(UserService.VerifyOtpOutcome.ALREADY_VERIFIED,
                userService.verifyEmailOtp("testuser@gmail.com", validResent.rawOtp()));
    }

    @Test
    void googleOAuth2User_createsNewOrLinksExistingAccount() {
        Map<String, User> store = new HashMap<>();
        UserService userService = new UserService(inMemoryUserRepo(store), new BCryptPasswordEncoder());

        // Google email chưa xác thực -> từ chối
        assertThrows(IllegalArgumentException.class,
                () -> userService.processOAuth2GoogleUser("fake@gmail.com", "Fake", null, false));

        // Lần đầu đăng nhập Google -> tạo user mới emailVerified = true
        User gUser = userService.processOAuth2GoogleUser(
                "  NewGoogle@Gmail.com ", "Google User", "https://lh3.googleusercontent.com/avatar.png", true);
        assertEquals("newgoogle@gmail.com", gUser.getEmail());
        assertTrue(gUser.isEmailVerifiedSafe());
        assertEquals("GOOGLE", gUser.getProvider());
        assertEquals("https://lh3.googleusercontent.com/avatar.png", gUser.getAvatarUrl());

        // Tài khoản LOCAL có sẵn trùng email -> liên kết vào tài khoản đó, không tạo trùng
        User local = User.builder()
                .id("local-1")
                .email("same@gmail.com")
                .fullName("Local User")
                .password("$2a$10$hash")
                .provider("LOCAL")
                .emailVerified(false)
                .roles(Set.of("ROLE_USER"))
                .build();
        store.put(local.getEmail(), local);

        User linked = userService.processOAuth2GoogleUser(
                "SAME@gmail.com", "Google Name", "https://avatar/2.png", true);
        assertEquals("local-1", linked.getId());
        assertEquals("LOCAL,GOOGLE", linked.getProvider());
        assertTrue(linked.isEmailVerifiedSafe());
        assertEquals("https://avatar/2.png", linked.getAvatarUrl());
    }

    @Test
    void authViewsAndEmailTemplate_renderProperly() throws Exception {
        Map<String, User> store = new HashMap<>();
        UserService userService = new UserService(inMemoryUserRepo(store), new BCryptPasswordEncoder());
        SpringTemplateEngine engine = buildTemplateEngine();

        EmailService stubEmailService = new EmailService(null, engine, "", "") {
            @Override
            public boolean isMailConfigured() {
                return false;
            }

            @Override
            public CompletableFuture<Boolean> sendOtpEmail(String toEmail, String fullName, String otpCode, int expiryMinutes) {
                return CompletableFuture.completedFuture(false);
            }
        };

        ThymeleafViewResolver viewResolver = new ThymeleafViewResolver();
        viewResolver.setTemplateEngine(engine);
        viewResolver.setCharacterEncoding("UTF-8");

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(userService, stubEmailService))
                .setViewResolvers(viewResolver)
                .build();

        // /register không còn trường address, có nút Google và "hoặc"
        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.not(Matchers.containsString("name=\"address\""))))
                .andExpect(content().string(Matchers.containsString("/oauth2/authorization/google")))
                .andExpect(content().string(Matchers.containsString("Tiếp tục với Google")));

        // /login có nút Google và thông báo Google-only / unverified
        mockMvc.perform(get("/login").param("googleOnly", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("Tài khoản này đăng nhập bằng Google")))
                .andExpect(content().string(Matchers.containsString("/oauth2/authorization/google")));

        // Submit /register khi SMTP chưa cấu hình -> vẫn chuyển sang /verify-email kèm cảnh báo thân thiện
        mockMvc.perform(post("/register")
                        .param("fullName", "Nguyễn Văn C")
                        .param("email", "testc@gmail.com")
                        .param("phone", "0987654321")
                        .param("password", "123456")
                        .param("confirmPassword", "123456"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/verify-email?email=testc%40gmail.com"))
                .andExpect(flash().attributeExists("mailWarning"));

        // /verify-email render ô nhập 6 số & nút Gửi lại mã
        mockMvc.perform(get("/verify-email").param("email", "testc@gmail.com"))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("name=\"otpCode\"")))
                .andExpect(content().string(Matchers.containsString("Gửi lại mã")));

        // Template email/verify-otp render đẹp với mã OTP
        Context ctx = new Context();
        ctx.setVariable("fullName", "Nguyễn Văn C");
        ctx.setVariable("otpCode", "849201");
        ctx.setVariable("expiryMinutes", 10);
        String emailHtml = engine.process("email/verify-otp", ctx);
        assertTrue(emailHtml.contains("849201"));
        assertTrue(emailHtml.contains("SNEAK"));
    }
}
