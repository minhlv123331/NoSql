package com.example.shoestore;

import com.example.shoestore.controller.OrderController;
import com.example.shoestore.model.Cart;
import com.example.shoestore.model.CartItem;
import com.example.shoestore.model.Order;
import com.example.shoestore.model.OrderItem;
import com.example.shoestore.model.OrderStatus;
import com.example.shoestore.model.Shoe;
import com.example.shoestore.model.ShoeVariant;
import com.example.shoestore.model.User;
import com.example.shoestore.repository.OrderRepository;
import com.example.shoestore.repository.ShoeRepository;
import com.example.shoestore.security.CustomUserDetails;
import com.example.shoestore.service.CartService;
import com.example.shoestore.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class OrderTrackingTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CartService cartService;

    @Mock
    private ShoeRepository shoeRepository;

    @InjectMocks
    private OrderService orderService;

    @Test
    void orderProgressAndLegacyFallback_workCorrectly() {
        LocalDateTime created = LocalDateTime.of(2026, 12, 17, 10, 0);
        Order legacyOrder = Order.builder()
                .id("ord-1")
                .orderCode("SP-12345678")
                .status(OrderStatus.PENDING)
                .createdAt(created)
                .statusHistory(null)
                .build();

        assertEquals(1, legacyOrder.getProgressStep());
        assertEquals(created, legacyOrder.getPendingAt());
        assertNull(legacyOrder.getConfirmedAt());

        legacyOrder.setStatus(OrderStatus.SHIPPING);
        assertEquals(3, legacyOrder.getProgressStep());

        legacyOrder.setStatus(OrderStatus.CANCELLED);
        assertEquals(-1, legacyOrder.getProgressStep());
    }

    @Test
    void placeOrderAndUpdateStatus_recordTrackingHistory() {
        Shoe shoe = Shoe.builder()
                .id("shoe-1")
                .name("Nike Air Force 1")
                .brand("Nike")
                .price(2500000)
                .variants(new ArrayList<>(List.of(new ShoeVariant("40", "Trắng", 5))))
                .build();

        Cart cart = Cart.builder()
                .userId("user-1")
                .items(new ArrayList<>(List.of(CartItem.builder()
                        .shoeId("shoe-1")
                        .shoeName("Nike Air Force 1")
                        .brand("Nike")
                        .size("40")
                        .color("Trắng")
                        .price(2500000)
                        .quantity(2)
                        .build())))
                .build();

        when(cartService.getCartByUserId("user-1")).thenReturn(cart);
        when(shoeRepository.findById("shoe-1")).thenReturn(Optional.of(shoe));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order o = inv.getArgument(0);
            o.setId("ord-new");
            return o;
        });

        Order placed = orderService.placeOrder("user-1", "Nguyễn Văn A", "0912345678", "Hà Nội", "", "COD");
        assertEquals(OrderStatus.PENDING, placed.getStatus());
        assertEquals(1, placed.getStatusHistory().size());
        assertEquals(OrderStatus.PENDING, placed.getStatusHistory().get(0).getStatus());
        assertNotNull(placed.getPendingAt());

        when(orderRepository.findById("ord-new")).thenReturn(Optional.of(placed));
        Order confirmed = orderService.updateOrderStatus("ord-new", OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, confirmed.getStatus());
        assertEquals(2, confirmed.getStatusHistory().size());
        assertNotNull(confirmed.getConfirmedAt());
    }

    @Test
    void filterOrdersAndStatusCounts_filterByStatusAndKeyword() {
        Order o1 = Order.builder()
                .orderCode("SP-AAA11111")
                .status(OrderStatus.PENDING)
                .items(List.of(OrderItem.builder().shoeName("Nike Pegasus").quantity(1).price(1000).build()))
                .build();
        Order o2 = Order.builder()
                .orderCode("SP-BBB22222")
                .status(OrderStatus.SHIPPING)
                .items(List.of(OrderItem.builder().shoeName("Adidas Samba").quantity(1).price(2000).build()))
                .build();

        List<Order> all = List.of(o1, o2);
        Map<OrderStatus, Long> counts = orderService.getStatusCounts(all);
        assertEquals(1L, counts.get(OrderStatus.PENDING));
        assertEquals(1L, counts.get(OrderStatus.SHIPPING));
        assertEquals(0L, counts.get(OrderStatus.DELIVERED));

        assertEquals(1, orderService.filterOrdersForUser(all, OrderStatus.SHIPPING, null).size());
        assertEquals(1, orderService.filterOrdersForUser(all, null, "aaa11111").size());
        assertEquals(1, orderService.filterOrdersForUser(all, null, "Samba").size());
    }

    @Test
    void orderTrackingTemplates_renderWithoutErrors() throws Exception {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode("HTML");

        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());

        ThymeleafViewResolver viewResolver = new ThymeleafViewResolver();
        viewResolver.setTemplateEngine(engine);
        viewResolver.setCharacterEncoding("UTF-8");

        OrderService realOrderService = new OrderService(orderRepository, cartService, shoeRepository);
        OrderController controller = new OrderController(realOrderService, cartService);

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setViewResolvers(viewResolver)
                .build();

        User user = User.builder()
                .id("user-1")
                .email("user@gmail.com")
                .fullName("Nguyễn Văn A")
                .roles(Set.of("ROLE_USER"))
                .build();
        CustomUserDetails principal = new CustomUserDetails(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );

        try {
            Order order = Order.builder()
                    .id("ord-1")
                    .orderCode("SP-TRACK001")
                    .userId("user-1")
                    .customerName("Nguyễn Văn A")
                    .customerPhone("0912345678")
                    .shippingAddress("123 Nguyễn Huệ")
                    .paymentMethod("BANK_TRANSFER")
                    .status(OrderStatus.CONFIRMED)
                    .totalAmount(2890000)
                    .createdAt(LocalDateTime.now())
                    .items(List.of(OrderItem.builder()
                            .shoeId("shoe-1")
                            .shoeName("Nike Air Force 1")
                            .brand("Nike")
                            .size("40")
                            .color("Trắng")
                            .price(2890000)
                            .quantity(1)
                            .build()))
                    .build();
            order.addStatusHistory(OrderStatus.PENDING, "Đơn hàng đã được tiếp nhận");
            order.addStatusHistory(OrderStatus.CONFIRMED, "Cửa hàng đã xác nhận");

            when(orderRepository.findByUserIdOrderByCreatedAtDesc("user-1")).thenReturn(List.of(order));
            when(orderRepository.findByIdAndUserId("ord-1", "user-1")).thenReturn(Optional.of(order));

            mockMvc.perform(get("/orders"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("Theo Dõi Đơn Hàng Của Tôi")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("SP-TRACK001")));

            mockMvc.perform(get("/orders/ord-1").param("success", "true"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("Tiến Trình Theo Dõi Đơn Hàng")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("SP-TRACK001")))
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("Nhật Ký Trạng Thái")));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
