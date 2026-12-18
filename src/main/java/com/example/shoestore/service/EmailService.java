package com.example.shoestore.service;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class EmailService {

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final String mailUsername;
    private final String mailPassword;

    @Autowired
    public EmailService(
            @Autowired(required = false) JavaMailSender mailSender,
            TemplateEngine templateEngine,
            @Value("${spring.mail.username:}") String mailUsername,
            @Value("${spring.mail.password:}") String mailPassword) {
        this.mailSender = mailSender;
        this.templateEngine = templateEngine;
        this.mailUsername = mailUsername;
        this.mailPassword = mailPassword;
    }

    /**
     * Kiểm tra hệ thống đã được cấu hình tài khoản SMTP Gmail hay chưa.
     */
    public boolean isMailConfigured() {
        return mailSender != null
                && mailUsername != null && !mailUsername.isBlank()
                && mailPassword != null && !mailPassword.isBlank();
    }

    /**
     * Gửi email HTML chứa mã OTP bất đồng bộ (@Async) để không làm treo trang đăng ký/gửi lại mã.
     * Bắt toàn bộ lỗi trong @Async và log chi tiết phía server, không để lộ stacktrace ra giao diện.
     */
    @Async
    public CompletableFuture<Boolean> sendOtpEmail(String toEmail, String fullName, String otpCode, int expiryMinutes) {
        if (!isMailConfigured()) {
            log.warn("Không thể gửi email OTP tới {}: thiếu biến môi trường MAIL_USERNAME hoặc MAIL_PASSWORD.", toEmail);
            return CompletableFuture.completedFuture(false);
        }

        try {
            Context context = new Context();
            context.setVariable("fullName", (fullName != null && !fullName.isBlank()) ? fullName.trim() : "bạn");
            context.setVariable("otpCode", otpCode);
            context.setVariable("expiryMinutes", expiryMinutes);

            String htmlContent = templateEngine.process("email/verify-otp", context);

            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    mimeMessage,
                    MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(mailUsername, "SneakPeak Store");
            helper.setTo(toEmail);
            helper.setSubject("[SneakPeak] Mã xác nhận tài khoản: " + otpCode);
            helper.setText(htmlContent, true);

            mailSender.send(mimeMessage);
            log.info("Đã gửi email OTP xác thực tài khoản tới {}", toEmail);
            return CompletableFuture.completedFuture(true);
        } catch (Exception ex) {
            log.error("Lỗi khi gửi email OTP tới {}: {}", toEmail, ex.getMessage(), ex);
            return CompletableFuture.completedFuture(false);
        }
    }
}
