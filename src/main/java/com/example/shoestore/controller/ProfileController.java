package com.example.shoestore.controller;

import com.example.shoestore.model.User;
import com.example.shoestore.repository.OrderRepository;
import com.example.shoestore.repository.UserRepository;
import com.example.shoestore.security.CustomUserDetails;
import com.example.shoestore.service.ShoeService;
import com.example.shoestore.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/profile")
public class ProfileController {

    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final PasswordEncoder passwordEncoder;
    private final ShoeService shoeService;

    @Autowired
    public ProfileController(UserRepository userRepository,
                             OrderRepository orderRepository,
                             PasswordEncoder passwordEncoder,
                             ShoeService shoeService) {
        this.userRepository = userRepository;
        this.orderRepository = orderRepository;
        this.passwordEncoder = passwordEncoder;
        this.shoeService = shoeService;
    }

    /**
     * Hiển thị trang hồ sơ cá nhân
     */
    @GetMapping
    public String profilePage(@AuthenticationPrincipal CustomUserDetails userDetails, Model model) {
        if (userDetails == null) {
            return "redirect:/login";
        }

        User currentUser = userRepository.findById(userDetails.getId())
                .orElse(userDetails.getUser());

        int orderCount = orderRepository.findByUserIdOrderByCreatedAtDesc(currentUser.getId()).size();

        model.addAttribute("user", currentUser);
        model.addAttribute("orderCount", orderCount);
        return "profile";
    }

    /**
     * Cập nhật thông tin cá nhân & ảnh đại diện
     */
    @PostMapping("/update")
    public String updateProfile(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam("fullName") String fullName,
            @RequestParam(value = "phone", required = false) String phone,
            @RequestParam(value = "address", required = false) String address,
            @RequestParam(value = "avatarUrl", required = false) String avatarUrl,
            @RequestParam(value = "avatarFile", required = false) MultipartFile avatarFile,
            RedirectAttributes redirectAttributes) {

        if (userDetails == null) {
            return "redirect:/login";
        }

        String cleanName = fullName != null ? fullName.trim() : "";
        if (cleanName.isEmpty()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Họ và tên không được để trống!");
            return "redirect:/profile";
        }

        if (!UserService.isValidOptionalVnPhone(phone)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Số điện thoại phải gồm đúng 10 chữ số và bắt đầu bằng số 0!");
            return "redirect:/profile";
        }

        User user = userRepository.findById(userDetails.getId())
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy tài khoản!"));

        user.setFullName(cleanName);
        user.setPhone(phone != null && !phone.trim().isEmpty() ? phone.trim() : null);
        user.setAddress(address != null && !address.trim().isEmpty() ? address.trim() : null);

        if (avatarFile != null && !avatarFile.isEmpty()) {
            String uploadedPath = shoeService.saveUploadedFile(avatarFile);
            user.setAvatarUrl(uploadedPath);
        } else if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
            user.setAvatarUrl(avatarUrl.trim());
        }

        User savedUser = userRepository.save(user);
        refreshSecurityContext(savedUser, userDetails);

        redirectAttributes.addFlashAttribute("successMessage", "Cập nhật thông tin hồ sơ thành công!");
        return "redirect:/profile";
    }

    /**
     * Đổi mật khẩu (chỉ dành cho tài khoản có mật khẩu local)
     */
    @PostMapping("/change-password")
    public String changePassword(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam("currentPassword") String currentPassword,
            @RequestParam("newPassword") String newPassword,
            @RequestParam("confirmNewPassword") String confirmNewPassword,
            RedirectAttributes redirectAttributes) {

        if (userDetails == null) {
            return "redirect:/login";
        }

        User user = userRepository.findById(userDetails.getId())
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy tài khoản!"));

        if (user.isOAuth2OnlyAccount()) {
            redirectAttributes.addFlashAttribute("errorMessage", "Tài khoản đăng nhập bằng Google không hỗ trợ đổi mật khẩu tại đây.");
            redirectAttributes.addFlashAttribute("activeTab", "password");
            return "redirect:/profile";
        }

        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            redirectAttributes.addFlashAttribute("errorMessage", "Mật khẩu hiện tại không chính xác!");
            redirectAttributes.addFlashAttribute("activeTab", "password");
            return "redirect:/profile";
        }

        if (newPassword == null || newPassword.length() < 6) {
            redirectAttributes.addFlashAttribute("errorMessage", "Mật khẩu mới phải có độ dài tối thiểu 6 ký tự!");
            redirectAttributes.addFlashAttribute("activeTab", "password");
            return "redirect:/profile";
        }

        if (!newPassword.equals(confirmNewPassword)) {
            redirectAttributes.addFlashAttribute("errorMessage", "Mật khẩu xác nhận không khớp!");
            redirectAttributes.addFlashAttribute("activeTab", "password");
            return "redirect:/profile";
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        User savedUser = userRepository.save(user);
        refreshSecurityContext(savedUser, userDetails);

        redirectAttributes.addFlashAttribute("successMessage", "Đổi mật khẩu thành công!");
        redirectAttributes.addFlashAttribute("activeTab", "password");
        return "redirect:/profile";
    }

    /**
     * Đồng bộ lại CustomUserDetails trong SecurityContextHolder để Navbar cập nhật ngay lập tức
     */
    private void refreshSecurityContext(User updatedUser, CustomUserDetails oldDetails) {
        Authentication currentAuth = SecurityContextHolder.getContext().getAuthentication();
        if (currentAuth == null) {
            return;
        }

        CustomUserDetails updatedPrincipal = new CustomUserDetails(
                updatedUser,
                oldDetails.getAttributes(),
                oldDetails.getIdToken(),
                oldDetails.getUserInfo()
        );

        Authentication newAuth;
        if (currentAuth instanceof OAuth2AuthenticationToken oauth2Token) {
            newAuth = new OAuth2AuthenticationToken(
                    updatedPrincipal,
                    updatedPrincipal.getAuthorities(),
                    oauth2Token.getAuthorizedClientRegistrationId()
            );
        } else {
            newAuth = new UsernamePasswordAuthenticationToken(
                    updatedPrincipal,
                    currentAuth.getCredentials(),
                    updatedPrincipal.getAuthorities()
            );
        }
        SecurityContextHolder.getContext().setAuthentication(newAuth);
    }
}
