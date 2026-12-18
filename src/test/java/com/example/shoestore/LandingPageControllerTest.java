package com.example.shoestore;

import com.example.shoestore.controller.ShoeController;
import com.example.shoestore.model.Shoe;
import com.example.shoestore.model.ShoeVariant;
import com.example.shoestore.service.ShoeService;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.thymeleaf.extras.springsecurity6.dialect.SpringSecurityDialect;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.util.List;
import java.util.Optional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LandingPageControllerTest {

    private static Shoe sampleShoe() {
        return Shoe.builder()
                .id("shoe-1")
                .name("Nike Air Force 1 '07 Triple White")
                .brand("Nike")
                .category("Sneaker")
                .price(2890000)
                .imageUrl("https://images.unsplash.com/photo-1595950653106-6c9ebd614d3a?w=800")
                .description("Thiết kế huyền thoại")
                .variants(List.of(
                        new ShoeVariant("39", "Trắng", 5),
                        new ShoeVariant("40", "Trắng", 0)
                ))
                .build();
    }

    private MockMvc buildMockMvc() {
        Shoe sample = sampleShoe();
        ShoeService stubService = new ShoeService(null, null) {
            @Override
            public List<Shoe> getFeaturedShoes(int limit) {
                return List.of(sample);
            }

            @Override
            public long countTotalShoes() {
                return 12L;
            }

            @Override
            public Page<Shoe> filterShoes(String keyword, String brand, String category,
                                          Double minPrice, Double maxPrice, String size, Pageable pageable) {
                return new PageImpl<>(List.of(sample), PageRequest.of(0, 6), 1);
            }

            @Override
            public List<String> getAllBrands() {
                return List.of("Nike", "Adidas");
            }

            @Override
            public List<String> getAllCategories() {
                return List.of("Sneaker", "Running");
            }

            @Override
            public List<String> getAllStandardSizes() {
                return List.of("38", "39", "40", "41", "42");
            }

            @Override
            public Optional<Shoe> findById(String id) {
                return "shoe-1".equals(id) ? Optional.of(sample) : Optional.empty();
            }
        };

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

        return MockMvcBuilders.standaloneSetup(new ShoeController(stubService))
                .setViewResolvers(viewResolver)
                .build();
    }

    @Test
    void landingPageAndFragmentAndQuickView_renderCorrectly() throws Exception {
        MockMvc mockMvc = buildMockMvc();

        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("id=\"hero\"")))
                .andExpect(content().string(Matchers.containsString("id=\"featured\"")))
                .andExpect(content().string(Matchers.containsString("id=\"catalog\"")))
                .andExpect(content().string(Matchers.containsString("id=\"policies\"")))
                .andExpect(content().string(Matchers.containsString("id=\"about\"")))
                .andExpect(content().string(Matchers.containsString("id=\"contact\"")))
                .andExpect(content().string(Matchers.containsString("id=\"quickViewModal\"")))
                .andExpect(content().string(Matchers.containsString("gsap@3.12.5/dist/gsap.min.js")))
                .andExpect(content().string(Matchers.containsString("Nike Air Force 1")));

        mockMvc.perform(get("/shoes/fragment").param("brand", "Nike"))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("id=\"catalogResultsContainer\"")))
                .andExpect(content().string(Matchers.containsString("Nike Air Force 1")));

        mockMvc.perform(get("/shoes/shoe-1/quick-view"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("shoe-1"))
                .andExpect(jsonPath("$.name").value("Nike Air Force 1 '07 Triple White"))
                .andExpect(jsonPath("$.variants[0].size").value("39"))
                .andExpect(jsonPath("$.variants[0].stock").value(5));
    }
}
