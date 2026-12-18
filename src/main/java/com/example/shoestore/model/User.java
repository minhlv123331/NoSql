package com.example.shoestore.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "users")
public class User {
    @Id
    private String id;

    @Indexed(unique = true)
    private String email;

    private String password;

    private String fullName;

    private String phone;

    // Tùy chọn khi đăng ký; được nhập/xác nhận ở bước thanh toán
    private String address;

    private String avatarUrl;

    // Nguồn tài khoản: "LOCAL", "GOOGLE" hoặc "LOCAL,GOOGLE"
    @Builder.Default
    private String provider = "LOCAL";

    /**
     * Trạng thái xác thực email.
     * Lưu ý tương thích dữ liệu cũ: các user cũ chưa có trường này (null) được coi là đã xác thực (true).
     */
    private Boolean emailVerified;

    // Thông tin OTP xác thực email (lưu dạng băm kèm salt, không lưu plain text)
    private String otpCodeHash;

    private LocalDateTime otpExpiresAt;

    @Builder.Default
    private int otpFailedAttempts = 0;

    private LocalDateTime otpLastSentAt;

    @Builder.Default
    private Set<String> roles = new HashSet<>();

    /**
     * Kiểm tra user có phải Admin hay không
     */
    public boolean isAdmin() {
        return roles != null && roles.contains("ROLE_ADMIN");
    }

    /**
     * Kiểm tra email đã xác thực an toàn cho cả dữ liệu cũ (null -> true) và tài khoản mới (false -> chưa xác thực).
     */
    public boolean isEmailVerifiedSafe() {
        return emailVerified == null || Boolean.TRUE.equals(emailVerified);
    }

    /**
     * Kiểm tra tài khoản chỉ đăng nhập qua Google (chưa từng thiết lập mật khẩu)
     */
    public boolean isOAuth2OnlyAccount() {
        return (password == null || password.isBlank())
                && provider != null && provider.contains("GOOGLE");
    }
}
