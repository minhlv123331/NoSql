package com.example.shoestore.security;

import org.springframework.security.core.AuthenticationException;

/**
 * Ngoại lệ khi tài khoản chỉ đăng nhập bằng Google (chưa có mật khẩu) cố đăng nhập qua form email/mật khẩu.
 */
public class OAuth2OnlyAccountException extends AuthenticationException {
    public OAuth2OnlyAccountException(String msg) {
        super(msg);
    }
}
