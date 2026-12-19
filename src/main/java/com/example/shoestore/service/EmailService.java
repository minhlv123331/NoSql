package com.example.shoestore.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

@Slf4j
@Service
public class EmailService {

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final String mailUsername;
    private final String mailPassword;
    private final String mailProvider;
    private final String mailApiKey;
    private final String mailFrom;
    private final String resendEndpoint;
    private final HttpClient httpClient;

    @Autowired
    public EmailService(
            @Autowired(required = false) JavaMailSender mailSender,
            TemplateEngine templateEngine,
            @Value("${spring.mail.username:}") String mailUsername,
            @Value("${spring.mail.password:}") String mailPassword,
            @Value("${mail.provider:smtp}") String mailProvider,
            @Value("${MAIL_API_KEY:}") String mailApiKey,
            @Value("${MAIL_FROM:}") String mailFrom,
            @Value("${mail.resend.endpoint:https://api.resend.com/emails}") String resendEndpoint) {
        this.mailSender = mailSender;
        this.templateEngine = templateEngine;
        this.mailUsername = mailUsername;
        this.mailPassword = mailPassword;
        this.mailProvider = normalizeProvider(mailProvider);
        this.mailApiKey = mailApiKey;
        this.mailFrom = mailFrom;
        this.resendEndpoint = resendEndpoint;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public EmailService(
            JavaMailSender mailSender,
            TemplateEngine templateEngine,
            String mailProvider,
            String mailUsername,
            String mailPassword,
            String mailApiKey,
            String mailFrom,
            HttpClient httpClient,
            String resendEndpoint) {
        this.mailSender = mailSender;
        this.templateEngine = templateEngine;
        this.mailUsername = mailUsername;
        this.mailPassword = mailPassword;
        this.mailProvider = normalizeProvider(mailProvider);
        this.mailApiKey = mailApiKey;
        this.mailFrom = mailFrom;
        this.resendEndpoint = resendEndpoint;
        this.httpClient = httpClient;
    }

    public EmailService(JavaMailSender mailSender, TemplateEngine templateEngine, String mailUsername, String mailPassword) {
        this(mailSender, templateEngine, "smtp", mailUsername, mailPassword, "", "",
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                "https://api.resend.com/emails");
    }

    public boolean isMailConfigured() {
        if ("api".equals(mailProvider)) {
            return mailApiKey != null && !mailApiKey.isBlank()
                    && mailFrom != null && !mailFrom.isBlank();
        }
        return "smtp".equals(mailProvider)
                && mailSender != null
                && mailUsername != null && !mailUsername.isBlank()
                && mailPassword != null && !mailPassword.isBlank();
    }

    @Async
    public CompletableFuture<Boolean> sendOtpEmail(String toEmail, String fullName, String otpCode, int expiryMinutes) {
        if (!isMailConfigured()) {
            log.warn("Không thể gửi email OTP tới {}: thiếu cấu hình mail provider {}.", toEmail, mailProvider);
            return CompletableFuture.completedFuture(false);
        }

        try {
            Context context = new Context();
            context.setVariable("fullName", (fullName != null && !fullName.isBlank()) ? fullName.trim() : "bạn");
            context.setVariable("otpCode", otpCode);
            context.setVariable("expiryMinutes", expiryMinutes);

            String htmlContent = templateEngine.process("email/verify-otp", context);
            boolean sent = "api".equals(mailProvider)
                    ? sendThroughResendApi(toEmail, htmlContent)
                    : sendThroughSmtp(toEmail, fullName, htmlContent);

            if (sent) {
                log.info("Đã gửi email OTP xác thực tài khoản tới {}", toEmail);
            }
            return CompletableFuture.completedFuture(sent);
        } catch (Exception ex) {
            log.error("Lỗi khi gửi email OTP tới {}: {}", toEmail, ex.getMessage(), ex);
            return CompletableFuture.completedFuture(false);
        }
    }

    private boolean sendThroughSmtp(String toEmail, String fullName, String htmlContent) throws Exception {
        MimeMessage mimeMessage = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(
                mimeMessage,
                MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                StandardCharsets.UTF_8.name()
        );
        helper.setFrom(mailUsername, "SneakPeak Store");
        helper.setTo(toEmail);
        helper.setSubject("[SneakPeak] Mã xác nhận tài khoản");
        helper.setText(htmlContent, true);
        mailSender.send(mimeMessage);
        return true;
    }

    private boolean sendThroughResendApi(String toEmail, String htmlContent) {
        try {
            String payload = "{"
                    + "\"from\":\"" + escapeJson(mailFrom) + "\","
                    + "\"to\":[\"" + escapeJson(toEmail) + "\"],"
                    + "\"subject\":\"[SneakPeak] Mã xác nhận tài khoản\","
                    + "\"html\":\"" + escapeJson(htmlContent) + "\""
                    + "}";
            HttpRequest request = HttpRequest.newBuilder(URI.create(resendEndpoint))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + mailApiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                return true;
            }

            String responseBody = response.body();
            if (responseBody != null && responseBody.length() > 500) {
                responseBody = responseBody.substring(0, 500);
            }
            log.error(
                    "Resend trả lỗi HTTP {} khi gửi email OTP tới {}. Chi tiết: {}",
                    response.statusCode(),
                    toEmail,
                    responseBody == null ? "(không có nội dung phản hồi)" : responseBody
            );
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("Gửi email OTP qua Resend bị gián đoạn");
            return false;
        } catch (Exception ex) {
            log.error("Gửi email OTP qua Resend thất bại: {}", ex.getMessage());
            return false;
        }
    }

    private static String normalizeProvider(String provider) {
        if (provider == null) {
            return "smtp";
        }
        String normalized = provider.trim().toLowerCase();
        return "api".equals(normalized) ? "api" : "smtp";
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\b", "\\b")
                .replace("\f", "\\f")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
