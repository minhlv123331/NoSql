package com.example.shoestore.security;

import com.example.shoestore.model.User;
import com.example.shoestore.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

@Service
public class CustomOAuth2UserService extends DefaultOAuth2UserService {

    private final UserService userService;

    @Autowired
    public CustomOAuth2UserService(UserService userService) {
        this.userService = userService;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User oAuth2User = super.loadUser(userRequest);

        String email = UserService.normalizeEmail(oAuth2User.getAttribute("email"));
        Object verifiedAttr = oAuth2User.getAttribute("email_verified");
        boolean emailVerified = Boolean.TRUE.equals(verifiedAttr)
                || "true".equalsIgnoreCase(String.valueOf(verifiedAttr));

        if (email.isEmpty() || !emailVerified) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("email_not_verified", "Tài khoản Google của bạn chưa xác thực email.", null),
                    "Tài khoản Google của bạn chưa xác thực email."
            );
        }

        String fullName = oAuth2User.getAttribute("name");
        String avatarUrl = oAuth2User.getAttribute("picture");

        User user = userService.processOAuth2GoogleUser(email, fullName, avatarUrl, true);
        return new CustomUserDetails(user, oAuth2User.getAttributes(), null, null);
    }
}
