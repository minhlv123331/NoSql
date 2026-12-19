package com.example.shoestore.controller;

import com.example.shoestore.service.EmailService;
import com.example.shoestore.service.UserService;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AuthController {

    private final UserService userService;
    private final EmailService emailService;

    @Autowired
    public AuthController(UserService userService, EmailService emailService) {
        this.userService = userService;
        this.emailService = emailService;
    }

    /**
     * Hiển thị trang đăng nhập (hỗ trợ cả formLogin, Google OAuth2 và thông báo chưa xác thực email)
     */
    @GetMapping("/login")
    public String loginPage(
            @RequestParam(value = "error", required = false) String error,
            @RequestParam(value = "logout", required = false) String logout,
            @RequestParam(value = "registered", required = false) String registered,
            @RequestParam(value = "verified", required = false) String verified,
            @RequestParam(value = "unverified", required = false) String unverified,
            @RequestParam(value = "googleOnly", required = false) String googleOnly,
            @RequestParam(value = "oauth2Error", required = false) String oauth2Error,
            HttpSession session,
            Model model) {

        if (error != null) {
            model.addAttribute("errorMessage", "Email hoặc mật khẩu không chính xác. Vui lòng thử lại!");
        }
        if (googleOnly != null) {
            model.addAttribute("errorMessage", "Tài khoản này đăng nhập bằng Google. Vui lòng bấm nút \"Tiếp tục với Google\" bên dưới.");
        }
        if (oauth2Error != null) {
            model.addAttribute("errorMessage", "Đăng nhập bằng Google không thành công hoặc email Google chưa được xác thực. Vui lòng thử lại!");
        }
        if (unverified != null) {
            Object sessionEmail = session.getAttribute("unverifiedEmail");
            if (sessionEmail instanceof String unverifiedEmail && !unverifiedEmail.isBlank()) {
                model.addAttribute("unverifiedEmail", unverifiedEmail);
            }
            model.addAttribute("unverifiedMessage", "Tài khoản của bạn chưa xác thực email nên chưa thể đăng nhập bằng mật khẩu.");
        }
        if (logout != null) {
            model.addAttribute("successMessage", "Bạn đã đăng xuất tài khoản thành công!");
        }
        if (registered != null) {
            model.addAttribute("successMessage", "Đăng ký tài khoản thành công! Vui lòng đăng nhập.");
        }
        if (verified != null) {
            model.addAttribute("successMessage", "Xác thực email thành công! Bạn có thể đăng nhập ngay bây giờ.");
        }

        return "login";
    }

    /**
     * Hiển thị trang đăng ký
     */
    @GetMapping("/register")
    public String registerPage() {
        return "register";
    }

    /**
     * Xử lý đăng ký tài khoản mới (không dùng trường địa chỉ, tạo user chưa kích hoạt + gửi OTP qua email)
     */
    @PostMapping("/register")
    public String handleRegister(
            @RequestParam("fullName") String fullName,
            @RequestParam("email") String email,
            @RequestParam(value = "phone", required = false) String phone,
            @RequestParam("password") String password,
            @RequestParam("confirmPassword") String confirmPassword,
            HttpSession session,
            RedirectAttributes redirectAttributes,
            Model model) {

        String cleanEmail = UserService.normalizeEmail(email);

        // Giữ lại dữ liệu đã nhập nếu có lỗi validation
        model.addAttribute("fullName", fullName);
        model.addAttribute("email", email);
        model.addAttribute("phone", phone);

        // 1. Validate họ tên, email, mật khẩu bắt buộc
        if (fullName == null || fullName.trim().isEmpty() ||
            cleanEmail.isEmpty() ||
            password == null || password.isBlank()) {
            model.addAttribute("errorMessage", "Vui lòng nhập đầy đủ họ tên, email và mật khẩu!");
            return "register";
        }

        // 2. Validate định dạng email
        if (!UserService.isValidEmail(cleanEmail)) {
            model.addAttribute("errorMessage", "Địa chỉ email không đúng định dạng!");
            return "register";
        }

        // 3. Validate số điện thoại (tùy chọn, nếu nhập phải đủ 10 số bắt đầu bằng 0)
        if (!UserService.isValidOptionalVnPhone(phone)) {
            model.addAttribute("errorMessage", "Số điện thoại không hợp lệ (cần đúng 10 chữ số, bắt đầu bằng 0)!");
            return "register";
        }

        // 4. Validate độ dài mật khẩu & khớp mật khẩu xác nhận
        if (password.length() < 6) {
            model.addAttribute("errorMessage", "Mật khẩu phải có độ dài tối thiểu 6 ký tự!");
            return "register";
        }

        if (!password.equals(confirmPassword)) {
            model.addAttribute("errorMessage", "Mật khẩu xác nhận không khớp!");
            return "register";
        }

        try {
            UserService.RegistrationResult result =
                    userService.registerWithEmailVerification(fullName, cleanEmail, phone, password);

            session.setAttribute("pendingVerifyEmail", result.user().getEmail());
            redirectAttributes.addAttribute("email", result.user().getEmail());

            if (!result.otpGenerated()) {
                redirectAttributes.addFlashAttribute("mailWarning",
                        "Tài khoản đã được cập nhật. Vui lòng nhập mã đã gửi hoặc đợi "
                                + result.cooldownRemainingSeconds() + " giây để gửi lại mã.");
                return "redirect:/verify-email";
            }

            if (!emailService.isMailConfigured()) {
                redirectAttributes.addFlashAttribute("mailWarning",
                        "Chưa gửi được mã xác nhận qua email, vui lòng kiểm tra cấu hình SMTP hoặc bấm Gửi lại mã.");
            } else {
                boolean sent = emailService.sendOtpEmail(
                        result.user().getEmail(),
                        result.user().getFullName(),
                        result.rawOtp(),
                        UserService.OTP_EXPIRY_MINUTES
                ).join();
                if (sent) {
                    redirectAttributes.addFlashAttribute("infoMessage",
                            "Mã xác nhận 6 số đã được gửi tới email " + result.user().getEmail()
                                    + " (hiệu lực " + UserService.OTP_EXPIRY_MINUTES + " phút).");
                } else {
                    redirectAttributes.addFlashAttribute("mailWarning",
                            "Không gửi được mã xác nhận qua email. Kiểm tra cấu hình mail và Logs Render.");
                }
            }

            return "redirect:/verify-email";
        } catch (IllegalArgumentException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            return "register";
        } catch (Exception ex) {
            model.addAttribute("errorMessage", "Không thể tạo tài khoản lúc này. Vui lòng thử lại sau!");
            return "register";
        }
    }

    /**
     * Hiển thị trang nhập mã OTP xác thực email
     */
    @GetMapping("/verify-email")
    public String verifyEmailPage(
            @RequestParam(value = "email", required = false) String email,
            HttpSession session,
            Model model) {

        String resolvedEmail = UserService.normalizeEmail(email);
        if (resolvedEmail.isEmpty()) {
            Object pending = session.getAttribute("pendingVerifyEmail");
            if (pending instanceof String s && !s.isBlank()) {
                resolvedEmail = s;
            } else {
                Object unverified = session.getAttribute("unverifiedEmail");
                if (unverified instanceof String s && !s.isBlank()) {
                    resolvedEmail = s;
                }
            }
        } else {
            session.setAttribute("pendingVerifyEmail", resolvedEmail);
        }

        long cooldownSeconds = resolvedEmail.isEmpty()
                ? 0L
                : userService.getResendCooldownRemainingSeconds(resolvedEmail);

        model.addAttribute("email", resolvedEmail);
        model.addAttribute("cooldownSeconds", cooldownSeconds);
        return "verify-email";
    }

    /**
     * Kiểm tra mã OTP 6 số và kích hoạt tài khoản
     */
    @PostMapping("/verify-email")
    public String handleVerifyEmail(
            @RequestParam("email") String email,
            @RequestParam("otpCode") String otpCode,
            HttpSession session,
            RedirectAttributes redirectAttributes,
            Model model) {

        String cleanEmail = UserService.normalizeEmail(email);
        model.addAttribute("email", cleanEmail);

        if (cleanEmail.isEmpty() || !UserService.isValidEmail(cleanEmail)) {
            model.addAttribute("errorMessage", "Vui lòng nhập địa chỉ email hợp lệ cần xác thực!");
            model.addAttribute("cooldownSeconds", 0L);
            return "verify-email";
        }

        session.setAttribute("pendingVerifyEmail", cleanEmail);

        try {
            UserService.VerifyOtpOutcome outcome = userService.verifyEmailOtp(cleanEmail, otpCode);
            session.removeAttribute("pendingVerifyEmail");
            session.removeAttribute("unverifiedEmail");
            if (outcome == UserService.VerifyOtpOutcome.ALREADY_VERIFIED) {
                redirectAttributes.addFlashAttribute("successMessage",
                        "Email này đã được xác thực trước đó. Bạn có thể đăng nhập ngay!");
                return "redirect:/login";
            }
            return "redirect:/login?verified=true";
        } catch (IllegalArgumentException | IllegalStateException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("cooldownSeconds", userService.getResendCooldownRemainingSeconds(cleanEmail));
            return "verify-email";
        }
    }

    /**
     * Gửi lại mã OTP mới (áp dụng thời gian chờ 60 giây)
     */
    @PostMapping("/resend-code")
    public String handleResendCode(
            @RequestParam("email") String email,
            HttpSession session,
            RedirectAttributes redirectAttributes) {

        String cleanEmail = UserService.normalizeEmail(email);
        if (cleanEmail.isEmpty() || !UserService.isValidEmail(cleanEmail)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Vui lòng nhập địa chỉ email hợp lệ trước khi gửi lại mã!");
            return "redirect:/verify-email";
        }

        session.setAttribute("pendingVerifyEmail", cleanEmail);
        redirectAttributes.addAttribute("email", cleanEmail);

        try {
            UserService.ResendOtpResult result = userService.resendVerificationOtp(cleanEmail);
            if (!emailService.isMailConfigured()) {
                redirectAttributes.addFlashAttribute("mailWarning",
                        "Chưa gửi được mã xác nhận qua email, vui lòng kiểm tra cấu hình SMTP hoặc bấm Gửi lại mã.");
            } else {
                boolean sent = emailService.sendOtpEmail(
                        result.user().getEmail(),
                        result.user().getFullName(),
                        result.rawOtp(),
                        UserService.OTP_EXPIRY_MINUTES
                ).join();
                if (sent) {
                    redirectAttributes.addFlashAttribute("successMessage",
                            "Đã gửi mã xác nhận mới tới email " + result.user().getEmail()
                                    + " (hiệu lực " + UserService.OTP_EXPIRY_MINUTES + " phút).");
                } else {
                    redirectAttributes.addFlashAttribute("mailWarning",
                            "Không gửi được mã xác nhận qua email. Kiểm tra cấu hình mail và Logs Render.");
                }
            }
        } catch (UserService.OtpCooldownException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", ex.getMessage());
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("mailWarning", "Chưa gửi được mã, bấm Gửi lại mã.");
        }

        return "redirect:/verify-email";
    }
}
