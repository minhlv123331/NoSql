package com.example.shoestore.service;

import com.example.shoestore.model.User;
import com.example.shoestore.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class UserService {

    public static final int OTP_EXPIRY_MINUTES = 10;
    public static final int OTP_MAX_FAILED_ATTEMPTS = 5;
    public static final long OTP_RESEND_COOLDOWN_SECONDS = 60L;

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern VN_PHONE_PATTERN = Pattern.compile("^0\\d{9}$");
    private static final Pattern OTP_PATTERN = Pattern.compile("^\\d{6}$");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Autowired
    public UserService(UserRepository userRepository, @Lazy PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isValidEmail(String email) {
        String clean = normalizeEmail(email);
        return !clean.isEmpty() && EMAIL_PATTERN.matcher(clean).matches();
    }

    public static boolean isValidOptionalVnPhone(String phone) {
        if (phone == null || phone.trim().isEmpty()) {
            return true;
        }
        return VN_PHONE_PATTERN.matcher(phone.trim()).matches();
    }

    public Optional<User> findByEmail(String email) {
        String clean = normalizeEmail(email);
        if (clean.isEmpty()) return Optional.empty();
        return userRepository.findByEmail(clean);
    }

    public boolean existsByEmail(String email) {
        String clean = normalizeEmail(email);
        if (clean.isEmpty()) return false;
        return userRepository.existsByEmail(clean);
    }

    /**
     * Đăng ký tài khoản mới ở trạng thái chưa xác thực email và sinh mã OTP 6 số.
     * Nếu email đã tồn tại nhưng CHƯA xác thực thì cho phép cập nhật thông tin và cấp lại OTP.
     */
    public RegistrationResult registerWithEmailVerification(String fullName, String email, String phone, String rawPassword) {
        String cleanName = fullName != null ? fullName.trim() : "";
        String cleanEmail = normalizeEmail(email);
        String cleanPhone = (phone != null && !phone.trim().isEmpty()) ? phone.trim() : null;

        if (cleanName.isEmpty() || cleanEmail.isEmpty() || rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ họ tên, email và mật khẩu!");
        }
        if (!isValidEmail(cleanEmail)) {
            throw new IllegalArgumentException("Địa chỉ email không đúng định dạng!");
        }
        if (!isValidOptionalVnPhone(cleanPhone)) {
            throw new IllegalArgumentException("Số điện thoại phải gồm đúng 10 chữ số và bắt đầu bằng số 0!");
        }
        if (rawPassword.length() < 6) {
            throw new IllegalArgumentException("Mật khẩu phải có độ dài tối thiểu 6 ký tự!");
        }

        Optional<User> existingOpt = userRepository.findByEmail(cleanEmail);
        if (existingOpt.isPresent()) {
            User existing = existingOpt.get();
            if (existing.isEmailVerifiedSafe()) {
                throw new IllegalArgumentException("Email '" + cleanEmail + "' đã được sử dụng. Vui lòng đăng nhập hoặc chọn email khác!");
            }

            // Tài khoản cũ chưa xác thực: cập nhật thông tin đăng ký mới
            existing.setFullName(cleanName);
            existing.setPhone(cleanPhone);
            existing.setPassword(passwordEncoder.encode(rawPassword));
            existing.setEmailVerified(false);
            if (existing.getProvider() == null || existing.getProvider().isBlank()) {
                existing.setProvider("LOCAL");
            }
            if (existing.getRoles() == null || existing.getRoles().isEmpty()) {
                existing.setRoles(new HashSet<>(Set.of("ROLE_USER")));
            }

            long remaining = getResendCooldownRemainingSeconds(existing);
            if (remaining > 0 && existing.getOtpCodeHash() != null) {
                User saved = userRepository.save(existing);
                return new RegistrationResult(saved, null, false, remaining);
            }

            String rawOtp = assignNewOtp(existing);
            User saved = userRepository.save(existing);
            return new RegistrationResult(saved, rawOtp, true, 0L);
        }

        Set<String> roles = new HashSet<>();
        roles.add("ROLE_USER");

        User newUser = User.builder()
                .fullName(cleanName)
                .email(cleanEmail)
                .phone(cleanPhone)
                .password(passwordEncoder.encode(rawPassword))
                .provider("LOCAL")
                .emailVerified(false)
                .roles(roles)
                .build();

        String rawOtp = assignNewOtp(newUser);
        User saved = userRepository.save(newUser);
        return new RegistrationResult(saved, rawOtp, true, 0L);
    }

    /**
     * Giữ tương thích nếu có chỗ khác gọi đăng ký nhanh (mặc định chưa bật xác thực nếu không dùng OTP)
     */
    public User registerUser(String fullName, String email, String phone, String address, String rawPassword) {
        String cleanEmail = normalizeEmail(email);
        if (userRepository.existsByEmail(cleanEmail)) {
            throw new IllegalArgumentException("Email '" + cleanEmail + "' đã được sử dụng!");
        }

        Set<String> roles = new HashSet<>();
        roles.add("ROLE_USER");

        User user = User.builder()
                .fullName(fullName.trim())
                .email(cleanEmail)
                .phone(phone != null && !phone.trim().isEmpty() ? phone.trim() : null)
                .address(address != null && !address.trim().isEmpty() ? address.trim() : null)
                .password(passwordEncoder.encode(rawPassword))
                .provider("LOCAL")
                .emailVerified(true)
                .roles(roles)
                .build();

        return userRepository.save(user);
    }

    /**
     * Cấp lại mã OTP mới cho tài khoản chưa kích hoạt (kiểm tra thời gian chờ 60 giây).
     */
    public ResendOtpResult resendVerificationOtp(String email) {
        String cleanEmail = normalizeEmail(email);
        User user = userRepository.findByEmail(cleanEmail)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản với email '" + cleanEmail + "'."));

        if (user.isEmailVerifiedSafe()) {
            throw new IllegalStateException("Tài khoản này đã được xác thực email trước đó. Bạn có thể đăng nhập ngay!");
        }

        long remaining = getResendCooldownRemainingSeconds(user);
        if (remaining > 0) {
            throw new OtpCooldownException("Vui lòng đợi " + remaining + " giây trước khi yêu cầu gửi lại mã mới.", remaining);
        }

        String rawOtp = assignNewOtp(user);
        User saved = userRepository.save(user);
        return new ResendOtpResult(saved, rawOtp);
    }

    /**
     * Xác thực mã OTP 6 chữ số (kiểm tra hết hạn 10 phút, tối đa 5 lần sai, so sánh constant-time, dùng 1 lần).
     */
    public VerifyOtpOutcome verifyEmailOtp(String email, String rawOtp) {
        String cleanEmail = normalizeEmail(email);
        String cleanOtp = rawOtp != null ? rawOtp.trim() : "";

        User user = userRepository.findByEmail(cleanEmail)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy tài khoản với email này."));

        if (user.isEmailVerifiedSafe()) {
            return VerifyOtpOutcome.ALREADY_VERIFIED;
        }

        if (!OTP_PATTERN.matcher(cleanOtp).matches()) {
            throw new IllegalArgumentException("Vui lòng nhập đúng mã xác nhận gồm 6 chữ số.");
        }

        if (user.getOtpFailedAttempts() >= OTP_MAX_FAILED_ATTEMPTS || user.getOtpCodeHash() == null) {
            if (user.getOtpCodeHash() != null) {
                user.setOtpCodeHash(null);
                userRepository.save(user);
            }
            throw new IllegalStateException("Mã xác nhận đã bị vô hiệu hóa do nhập sai quá 5 lần hoặc chưa được cấp. Vui lòng bấm \"Gửi lại mã\".");
        }

        if (user.getOtpExpiresAt() == null || LocalDateTime.now().isAfter(user.getOtpExpiresAt())) {
            user.setOtpCodeHash(null);
            userRepository.save(user);
            throw new IllegalStateException("Mã xác nhận đã hết hạn (sau 10 phút). Vui lòng bấm \"Gửi lại mã\" để nhận mã mới.");
        }

        if (!verifyOtpHash(cleanOtp, user.getOtpCodeHash())) {
            int failed = user.getOtpFailedAttempts() + 1;
            user.setOtpFailedAttempts(failed);
            if (failed >= OTP_MAX_FAILED_ATTEMPTS) {
                user.setOtpCodeHash(null);
                userRepository.save(user);
                throw new IllegalArgumentException("Bạn đã nhập sai mã 5 lần. Mã hiện tại đã bị hủy, vui lòng bấm \"Gửi lại mã\" để nhận mã mới.");
            }
            userRepository.save(user);
            int remainingTries = OTP_MAX_FAILED_ATTEMPTS - failed;
            throw new IllegalArgumentException("Mã xác nhận không chính xác. Bạn còn " + remainingTries + " lần thử.");
        }

        // Đúng mã -> kích hoạt tài khoản và xóa dữ liệu OTP (chỉ dùng 1 lần)
        user.setEmailVerified(true);
        user.setOtpCodeHash(null);
        user.setOtpExpiresAt(null);
        user.setOtpFailedAttempts(0);
        userRepository.save(user);
        return VerifyOtpOutcome.VERIFIED_NOW;
    }

    /**
     * Tính số giây còn lại phải chờ trước khi được gửi lại mã OTP (cooldown 60 giây).
     */
    public long getResendCooldownRemainingSeconds(String email) {
        return findByEmail(email)
                .map(this::getResendCooldownRemainingSeconds)
                .orElse(0L);
    }

    public long getResendCooldownRemainingSeconds(User user) {
        if (user == null || user.getOtpLastSentAt() == null) {
            return 0L;
        }
        long elapsed = Duration.between(user.getOtpLastSentAt(), LocalDateTime.now()).getSeconds();
        if (elapsed < 0) {
            return OTP_RESEND_COOLDOWN_SECONDS;
        }
        long remaining = OTP_RESEND_COOLDOWN_SECONDS - elapsed;
        return Math.max(0L, remaining);
    }

    /**
     * Tạo mới hoặc liên kết tài khoản khi đăng nhập Google OAuth2.
     */
    public User processOAuth2GoogleUser(String email, String fullName, String avatarUrl, boolean googleEmailVerified) {
        String cleanEmail = normalizeEmail(email);
        if (cleanEmail.isEmpty() || !googleEmailVerified) {
            throw new IllegalArgumentException("Email từ Google chưa được xác thực hoặc không hợp lệ.");
        }

        String cleanName = (fullName != null && !fullName.trim().isEmpty()) ? fullName.trim() : cleanEmail;
        String cleanAvatar = (avatarUrl != null && !avatarUrl.trim().isEmpty()) ? avatarUrl.trim() : null;

        Optional<User> existingOpt = userRepository.findByEmail(cleanEmail);
        if (existingOpt.isPresent()) {
            User existing = existingOpt.get();
            existing.setEmailVerified(true);
            existing.setOtpCodeHash(null);
            existing.setOtpExpiresAt(null);
            existing.setOtpFailedAttempts(0);

            if (cleanAvatar != null) {
                existing.setAvatarUrl(cleanAvatar);
            }
            if (existing.getFullName() == null || existing.getFullName().isBlank()) {
                existing.setFullName(cleanName);
            }
            if (existing.getProvider() == null || existing.getProvider().isBlank()) {
                existing.setProvider("GOOGLE");
            } else if (!existing.getProvider().contains("GOOGLE")) {
                existing.setProvider(existing.getProvider() + ",GOOGLE");
            }
            if (existing.getRoles() == null || existing.getRoles().isEmpty()) {
                existing.setRoles(new HashSet<>(Set.of("ROLE_USER")));
            }
            return userRepository.save(existing);
        }

        Set<String> roles = new HashSet<>();
        roles.add("ROLE_USER");

        User newUser = User.builder()
                .email(cleanEmail)
                .fullName(cleanName)
                .avatarUrl(cleanAvatar)
                .provider("GOOGLE")
                .emailVerified(true)
                .roles(roles)
                .build();

        return userRepository.save(newUser);
    }

    public User save(User user) {
        return userRepository.save(user);
    }

    /**
     * Sinh mã OTP 6 số bằng SecureRandom, băm SHA-256 kèm salt ngẫu nhiên và lưu vào user.
     */
    private String assignNewOtp(User user) {
        String rawOtp = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        LocalDateTime now = LocalDateTime.now();
        user.setOtpCodeHash(hashOtpWithSalt(rawOtp));
        user.setOtpExpiresAt(now.plusMinutes(OTP_EXPIRY_MINUTES));
        user.setOtpFailedAttempts(0);
        user.setOtpLastSentAt(now);
        return rawOtp;
    }

    private static String hashOtpWithSalt(String rawOtp) {
        byte[] saltBytes = new byte[16];
        SECURE_RANDOM.nextBytes(saltBytes);
        String saltHex = HEX.formatHex(saltBytes);
        byte[] digest = sha256(saltHex + ":" + rawOtp);
        return saltHex + ":" + HEX.formatHex(digest);
    }

    /**
     * So sánh mã OTP nhập vào với hash đã lưu bằng MessageDigest.isEqual (constant-time).
     */
    private static boolean verifyOtpHash(String rawOtp, String storedHash) {
        if (rawOtp == null || storedHash == null) {
            return false;
        }
        String[] parts = storedHash.split(":", 2);
        if (parts.length != 2) {
            return false;
        }
        try {
            byte[] expectedHash = HEX.parseHex(parts[1]);
            byte[] actualHash = sha256(parts[0] + ":" + rawOtp);
            return MessageDigest.isEqual(expectedHash, actualHash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static byte[] sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Không tìm thấy thuật toán SHA-256", e);
        }
    }

    public record RegistrationResult(User user, String rawOtp, boolean otpGenerated, long cooldownRemainingSeconds) {}

    public record ResendOtpResult(User user, String rawOtp) {}

    public enum VerifyOtpOutcome {
        VERIFIED_NOW,
        ALREADY_VERIFIED
    }

    public static class OtpCooldownException extends RuntimeException {
        private final long remainingSeconds;

        public OtpCooldownException(String message, long remainingSeconds) {
            super(message);
            this.remainingSeconds = remainingSeconds;
        }

        public long getRemainingSeconds() {
            return remainingSeconds;
        }
    }
}
