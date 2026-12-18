package com.example.shoestore.security;

import com.example.shoestore.service.UserService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Xử lý lỗi đăng nhập tùy biến:
 * - Tài khoản chưa xác thực email (DisabledException) -> báo rõ ràng và dẫn sang trang /verify-email
 * - Tài khoản Google chưa có mật khẩu -> báo dùng nút Tiếp tục với Google
 */
@Component
public class CustomAuthenticationFailureHandler extends SimpleUrlAuthenticationFailureHandler {

    @Override
    public void onAuthenticationFailure(HttpServletRequest request,
                                        HttpServletResponse response,
                                        AuthenticationException exception) throws IOException, ServletException {
        Throwable root = exception;
        if (exception instanceof InternalAuthenticationServiceException && exception.getCause() != null) {
            root = exception.getCause();
        }

        if (root instanceof DisabledException) {
            String email = UserService.normalizeEmail(request.getParameter("email"));
            if (!email.isEmpty()) {
                request.getSession(true).setAttribute("unverifiedEmail", email);
            }
            getRedirectStrategy().sendRedirect(request, response, "/login?unverified=true");
            return;
        }

        if (root instanceof OAuth2OnlyAccountException) {
            getRedirectStrategy().sendRedirect(request, response, "/login?googleOnly=true");
            return;
        }

        getRedirectStrategy().sendRedirect(request, response, "/login?error=true");
    }
}
