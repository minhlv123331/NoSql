package com.example.shoestore.controller;

import com.example.shoestore.security.CustomUserDetails;
import com.example.shoestore.service.CartService;
import com.example.shoestore.service.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class GlobalControllerAdvice {

    private final CartService cartService;
    private final OrderService orderService;

    @Autowired
    public GlobalControllerAdvice(CartService cartService, OrderService orderService) {
        this.cartService = cartService;
        this.orderService = orderService;
    }

    /**
     * Khởi tạo sẵn CSRF token trước khi render Thymeleaf nhằm tránh lỗi tạo session sau khi response đã commit
     */
    @ModelAttribute
    public void preloadCsrfToken(HttpServletRequest request) {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (token != null) {
            token.getToken();
        }
    }

    /**
     * Tự động đưa tổng số lượng món hàng trong giỏ vào Model của mọi View
     */
    @ModelAttribute("cartItemCount")
    public int getCartItemCount(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails != null && userDetails.getId() != null) {
            return cartService.getCartItemCount(userDetails.getId());
        }
        return 0;
    }

    /**
     * Tự động đưa số đơn hàng đang xử lý (chưa hoàn tất/hủy) vào Model của mọi View
     */
    @ModelAttribute("activeOrderCount")
    public long getActiveOrderCount(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails != null && userDetails.getId() != null) {
            return orderService.countActiveOrdersByUserId(userDetails.getId());
        }
        return 0L;
    }

    /**
     * Tự động đưa avatar URL (nếu đăng nhập Google) vào Model của mọi View
     */
    @ModelAttribute("currentUserAvatar")
    public String getCurrentUserAvatar(@AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails != null && userDetails.getAvatarUrl() != null && !userDetails.getAvatarUrl().isBlank()) {
            return userDetails.getAvatarUrl();
        }
        return null;
    }
}
