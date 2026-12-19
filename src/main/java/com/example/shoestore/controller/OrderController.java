package com.example.shoestore.controller;

import com.example.shoestore.model.Cart;
import com.example.shoestore.model.Order;
import com.example.shoestore.model.OrderStatus;
import com.example.shoestore.security.CustomUserDetails;
import com.example.shoestore.service.CartService;
import com.example.shoestore.service.OrderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Controller
public class OrderController {

    private final OrderService orderService;
    private final CartService cartService;

    @Value("${payment.bank.code:ICB}")
    private String paymentBankCode = "ICB";

    @Value("${payment.bank.name:VietinBank}")
    private String paymentBankName = "VietinBank";

    @Value("${payment.bank.account:102880014931}")
    private String paymentBankAccount = "102880014931";

    @Autowired
    public OrderController(OrderService orderService, CartService cartService) {
        this.orderService = orderService;
        this.cartService = cartService;
    }

    /**
     * Màn hình Đặt hàng (Checkout)
     */
    @GetMapping("/checkout")
    public String checkoutPage(@AuthenticationPrincipal CustomUserDetails userDetails, Model model) {
        if (userDetails == null) {
            return "redirect:/login";
        }

        Cart cart = cartService.getCartByUserId(userDetails.getId());
        if (cart == null || cart.getItems() == null || cart.getItems().isEmpty()) {
            return "redirect:/cart";
        }

        model.addAttribute("cart", cart);
        model.addAttribute("user", userDetails.getUser());

        return "checkout";
    }

    /**
     * Xử lý xác nhận đặt hàng
     */
    @PostMapping("/checkout")
    public Object processCheckout(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam("customerName") String customerName,
            @RequestParam("customerPhone") String customerPhone,
            @RequestParam("shippingAddress") String shippingAddress,
            @RequestParam(value = "note", required = false) String note,
            @RequestParam(value = "paymentMethod", defaultValue = "COD") String paymentMethod,
            @RequestHeader(value = "Accept", required = false) String accept,
            RedirectAttributes redirectAttributes) {

        if (userDetails == null) {
            return "redirect:/login";
        }

        try {
            Order order = orderService.placeOrder(
                    userDetails.getId(),
                    customerName,
                    customerPhone,
                    shippingAddress,
                    note,
                    paymentMethod
            );
            if (order.isPaymentPending()) {
                if (accept != null && accept.contains(MediaType.APPLICATION_JSON_VALUE)) {
                    return ResponseEntity.ok(Map.of(
                            "orderId", order.getId(),
                            "orderCode", order.getOrderCode(),
                            "amount", Math.round(order.getTotalAmount()),
                            "qrUrl", buildPaymentQrUrl(order),
                            "paymentReference", buildPaymentReference(order),
                            "statusUrl", "/orders/" + order.getId() + "/payment-status",
                            "trackingUrl", "/orders/" + order.getId(),
                            "cancelUrl", "/checkout/orders/" + order.getId() + "/cancel-payment",
                            "bankName", paymentBankName,
                            "bankAccount", paymentBankAccount));
                }
                return "redirect:/orders/" + order.getId() + "?showPayment=true";
            }
            return "redirect:/orders/" + order.getId() + "?success=true";
        } catch (Exception e) {
            if (accept != null && accept.contains(MediaType.APPLICATION_JSON_VALUE)) {
                return ResponseEntity.badRequest().body(Map.of("message",
                        e.getMessage() != null ? e.getMessage() : "Không thể tạo đơn hàng."));
            }
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/checkout";
        }
    }

    /**
     * Danh sách lịch sử & theo dõi đơn hàng của người dùng
     */
    @GetMapping("/orders")
    public String listOrders(
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @RequestParam(value = "status", required = false) OrderStatus status,
            @RequestParam(value = "keyword", required = false) String keyword,
            Model model) {
        if (userDetails == null) {
            return "redirect:/login";
        }

        List<Order> allUserOrders = orderService.getOrdersByUserId(userDetails.getId());
        List<Order> filteredOrders = orderService.filterOrdersForUser(allUserOrders, status, keyword);

        model.addAttribute("orders", filteredOrders);
        model.addAttribute("totalOrdersCount", allUserOrders.size());
        model.addAttribute("statusCounts", orderService.getStatusCounts(allUserOrders));
        model.addAttribute("selectedStatus", status);
        model.addAttribute("allStatuses", OrderStatus.values());
        model.addAttribute("keyword", keyword != null ? keyword : "");

        return "orders";
    }

    /**
     * Xem chi tiết 1 đơn hàng cụ thể
     */
    @GetMapping("/orders/{id}")
    public String orderDetail(
            @PathVariable("id") String id,
            @RequestParam(value = "success", required = false) Boolean success,
            @RequestParam(value = "showPayment", required = false) Boolean showPayment,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            Model model,
            RedirectAttributes redirectAttributes) {

        if (userDetails == null) {
            return "redirect:/login";
        }

        try {
            Order order = orderService.getOrderDetailForUser(id, userDetails.getId());
            model.addAttribute("order", order);
            model.addAttribute("showPaymentModal", Boolean.TRUE.equals(showPayment) && order.isPaymentPending());
            model.addAttribute("paymentBankName", paymentBankName);
            model.addAttribute("paymentBankAccount", paymentBankAccount);
            model.addAttribute("paymentReference", buildPaymentReference(order));
            if (order.isPaymentPending()) {
                model.addAttribute("paymentQrUrl", buildPaymentQrUrl(order));
            }
            if (Boolean.TRUE.equals(success)) {
                model.addAttribute("successBanner", true);
            }
            return "order-detail";
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/orders";
        }
    }

    @GetMapping("/orders/{id}/payment-status")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> paymentStatus(
            @PathVariable("id") String id,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        if (userDetails == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("paid", false));
        }

        try {
            Order order = orderService.getOrderDetailForUser(id, userDetails.getId());
            return ResponseEntity.ok(Map.of("paid", order.isPaymentPaid()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("paid", false));
        }
    }

    private String buildPaymentQrUrl(Order order) {
        long amount = Math.round(order.getTotalAmount());
        String encodedPaymentReference = URLEncoder.encode(buildPaymentReference(order), StandardCharsets.UTF_8);
        return "https://img.vietqr.io/image/" + paymentBankCode + "-" + paymentBankAccount
                + "-compact2.png?amount=" + amount + "&addInfo=" + encodedPaymentReference;
    }

    private String buildPaymentReference(Order order) {
        return "SEVQR " + order.getOrderCode();
    }

    @PostMapping("/checkout/orders/{id}/cancel-payment")
    public String cancelUnpaidCheckout(
            @PathVariable("id") String id,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            RedirectAttributes redirectAttributes) {
        if (userDetails == null) {
            return "redirect:/login";
        }

        try {
            orderService.cancelOrderByUser(id, userDetails.getId());
            redirectAttributes.addFlashAttribute("successMessage", "Đơn chưa thanh toán đã được hủy.");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/cart";
    }

    /**
     * Khách hàng tự hủy đơn hàng (khi đơn còn ở trạng thái PENDING)
     */
    @PostMapping("/orders/{id}/cancel")
    public String cancelOrder(
            @PathVariable("id") String id,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            RedirectAttributes redirectAttributes) {

        if (userDetails == null) {
            return "redirect:/login";
        }

        try {
            orderService.cancelOrderByUser(id, userDetails.getId());
            redirectAttributes.addFlashAttribute("successMessage", "Bạn đã hủy đơn hàng thành công!");
        } catch (Exception e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
        }

        return "redirect:/orders/" + id;
    }
}
