package com.example.shoestore.security;

import com.example.shoestore.model.User;
import com.example.shoestore.repository.UserRepository;
import com.example.shoestore.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    @Autowired
    public CustomUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        String cleanEmail = UserService.normalizeEmail(email);
        User user = userRepository.findByEmail(cleanEmail)
                .orElseThrow(() -> new UsernameNotFoundException("Không tìm thấy người dùng với email: " + cleanEmail));

        // Chặn user chỉ đăng nhập bằng Google (không có mật khẩu) để trả thông báo rõ ràng, tránh lỗi null password
        if (user.getPassword() == null || user.getPassword().isBlank()) {
            throw new OAuth2OnlyAccountException("Tài khoản này đăng nhập bằng Google");
        }

        return new CustomUserDetails(user);
    }
}
