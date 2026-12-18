package com.example.shoestore.security;

import com.example.shoestore.model.User;
import com.example.shoestore.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

@Service
public class CustomOidcUserService extends OidcUserService {

    private final UserService userService;

    @Autowired
    public CustomOidcUserService(UserService userService) {
        this.userService = userService;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        OidcUser oidcUser = super.loadUser(userRequest);

        String email = UserService.normalizeEmail(oidcUser.getEmail());
        Object verifiedAttr = oidcUser.getAttribute("email_verified");
        boolean emailVerified = Boolean.TRUE.equals(verifiedAttr)
                || "true".equalsIgnoreCase(String.valueOf(verifiedAttr));

        if (email.isEmpty() || !emailVerified) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("email_not_verified", "Tài khoản Google của bạn chưa xác thực email.", null),
                    "Tài khoản Google của bạn chưa xác thực email."
            );
        }

        String fullName = oidcUser.getFullName();
        String avatarUrl = oidcUser.getPicture();

        User user = userService.processOAuth2GoogleUser(email, fullName, avatarUrl, true);
        return new CustomUserDetails(user, oidcUser.getAttributes(), oidcUser.getIdToken(), oidcUser.getUserInfo());
    }
}
