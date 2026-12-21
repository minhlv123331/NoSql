package com.example.shoestore;

import com.example.shoestore.controller.AdminController;
import com.example.shoestore.model.User;
import com.example.shoestore.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.util.List;
import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminUserManagementTest {

    @Test
    void adminUserListSearchesNameAndEmail() throws Exception {
        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findAll()).thenReturn(List.of(
                User.builder()
                        .id("user-1")
                        .fullName("Nguyen Van A")
                        .email("a@example.com")
                        .phone("0912345678")
                        .provider("LOCAL")
                        .emailVerified(true)
                        .roles(Set.of("ROLE_USER"))
                        .build(),
                User.builder()
                        .id("admin-1")
                        .fullName("Admin Store")
                        .email("admin@example.com")
                        .provider("LOCAL")
                        .emailVerified(true)
                        .roles(Set.of("ROLE_ADMIN"))
                        .build()
        ));

        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode("HTML");

        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);

        ThymeleafViewResolver viewResolver = new ThymeleafViewResolver();
        viewResolver.setTemplateEngine(engine);
        viewResolver.setCharacterEncoding("UTF-8");

        AdminController controller = new AdminController(null, null, userRepository);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setViewResolvers(viewResolver)
                .build();

        mockMvc.perform(get("/admin/users").param("keyword", "Admin"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Admin Store")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Nguyen Van A")
                )));
    }
}
