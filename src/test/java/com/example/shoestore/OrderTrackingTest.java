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
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.expression.spel.support.StandardEvaluationContext;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.access.expression.SecurityExpressionHandler;
import org.springframework.security.access.expression.SecurityExpressionRoot;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.FilterInvocation;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OrderTrackingTest {

    @Configuration
    @EnableWebMvc
    static class TestMvcConfig implements WebMvcConfigurer {
        static OrderService orderServiceBean;
        static SpringTemplateEngine templateEngineBean;

        @Bean
        SecurityExpressionHandler<FilterInvocation> filterInvocationSecurityExpressionHandler() {
            ExpressionParser parser = new SpelExpressionParser();
            return new SecurityExpressionHandler<>() {
                @Override
                public ExpressionParser getExpressionParser() {
                    return parser;
                }

                @Override
                public EvaluationContext createEvaluationContext(Authentication authentication, FilterInvocation invocation) {
                    return new StandardEvaluationContext(new SecurityExpressionRoot(authentication) {});
                }
            };
        }

        @Bean
        OrderController orderController() {
            return new OrderController(orderServiceBean, null);
        }

        @Bean
        ThymeleafViewResolver thymeleafViewResolver() {
            ThymeleafViewResolver vr = new ThymeleafViewResolver();
            vr.setTemplateEngine(templateEngineBean);
            vr.setCharacterEncoding("UTF-8");
            return vr;
        }

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new AuthenticationPrincipalArgumentResolver());
        }
    }

    private static OrderRepository inMemoryOrderRepo(Map<String, Order> store) {
        return (OrderRepository) Proxy.newProxyInstance(
                OrderRepository.class.getClassLoader(),
                new Class<?>[]{OrderRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        Order o = (Order) args[0];
                        if (o.getId() == null) {
                            o.setId("ord-new");
                        }
                        store.put(o.getId(), o);
                        yield o;
                    }
                    case "findById" -> Optional.ofNullable(store.get(args[0]));
                    case "findByIdAndUserId" -> Optional.ofNullable(store.get(args[0]))
                            .filter(o -> args[1].equals(o.getUserId()));
                    case "findByUserIdOrderByCreatedAtDesc" -> store.values().stream()
                            .filter(o -> args[0].equals(o.getUserId()))
                            .toList();
                    default -> null;
                }
        );
    }

    private static ShoeRepository inMemoryShoeRepo(Map<String, Shoe> store) {
        return (ShoeRepository) Proxy.newProxyInstance(
                ShoeRepository.class.getClassLoader(),
                new Class<?>[]{ShoeRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findById" -> Optional.ofNullable(store.get(args[0]));
                    case "save" -> {
                        Shoe s = (Shoe) args[0];
                        store.put(s.getId(), s);
                        yield s;
                    }
                    default -> null;
                }
        );
    }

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
        Map<String, Order> orderStore = new HashMap<>();
        Map<String, Shoe> shoeStore = new HashMap<>();
        Shoe shoe = Shoe.builder()
                .id("shoe-1")
                .name("Nike Air Force 1")
                .brand("Nike")
                .price(2500000)
                .variants(new ArrayList<>(List.of(new ShoeVariant("40", "Trắng", 5))))
                .build();
        shoeStore.put("shoe-1", shoe);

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

        CartService stubCartService = new CartService(null, null) {
            @Override
            public Cart getCartByUserId(String userId) {
                return cart;
            }

            @Override
            public void clearCart(String userId) {
                cart.getItems().clear();
            }
        };

        OrderService orderService = new OrderService(
                inMemoryOrderRepo(orderStore),
                stubCartService,
                inMemoryShoeRepo(shoeStore)
        );

        Order placed = orderService.placeOrder("user-1", "Nguyễn Văn A", "0912345678", "Hà Nội", "", "COD");
        assertEquals(OrderStatus.PENDING, placed.getStatus());
        assertEquals(1, placed.getStatusHistory().size());
        assertEquals(OrderStatus.PENDING, placed.getStatusHistory().get(0).getStatus());
        assertNotNull(placed.getPendingAt());

        Order confirmed = orderService.updateOrderStatus(placed.getId(), OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, confirmed.getStatus());
        assertEquals(2, confirmed.getStatusHistory().size());
        assertNotNull(confirmed.getConfirmedAt());
    }

    @Test
    void filterOrdersAndStatusCounts_filterByStatusAndKeyword() {
        OrderService orderService = new OrderService(null, null, null);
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

        Map<String, Order> orderStore = Map.of("ord-1", order);
        OrderService realOrderService = new OrderService(inMemoryOrderRepo(orderStore), null, null);

        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode("HTML");

        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.addDialect(new SpringSecurityDialect());

        TestMvcConfig.orderServiceBean = realOrderService;
        TestMvcConfig.templateEngineBean = engine;

        AnnotationConfigWebApplicationContext wac = new AnnotationConfigWebApplicationContext();
        wac.setServletContext(new MockServletContext());
        wac.register(TestMvcConfig.class);
        wac.refresh();

        RequestMappingHandlerAdapter adapter = wac.getBean(RequestMappingHandlerAdapter.class);
        List<HandlerMethodArgumentResolver> resolvers = new ArrayList<>();
        resolvers.add(new AuthenticationPrincipalArgumentResolver());
        if (adapter.getArgumentResolvers() != null) {
            resolvers.addAll(adapter.getArgumentResolvers());
        }
        adapter.setArgumentResolvers(resolvers);

        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(wac).build();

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
            mockMvc.perform(get("/orders"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(Matchers.containsString("Theo Dõi Đơn Hàng Của Tôi")))
                    .andExpect(content().string(Matchers.containsString("SP-TRACK001")));

            mockMvc.perform(get("/orders/ord-1").param("success", "true"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(Matchers.containsString("Tiến Trình Theo Dõi Đơn Hàng")))
                    .andExpect(content().string(Matchers.containsString("SP-TRACK001")))
                    .andExpect(content().string(Matchers.containsString("Nhật Ký Trạng Thái")));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
