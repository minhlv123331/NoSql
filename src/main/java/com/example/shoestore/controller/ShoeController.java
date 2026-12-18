package com.example.shoestore.controller;

import com.example.shoestore.model.Shoe;
import com.example.shoestore.model.ShoeVariant;
import com.example.shoestore.service.ShoeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Controller
public class ShoeController {

    private final ShoeService shoeService;

    @Autowired
    public ShoeController(ShoeService shoeService) {
        this.shoeService = shoeService;
    }

    /**
     * Trang chủ Single-Page hiển thị Hero, Sản phẩm nổi bật, Danh mục lọc + phân trang, Chính sách, Thương hiệu và Liên hệ
     */
    @GetMapping({"/", "/shoes"})
    public String index(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "brand", required = false) String brand,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "size", required = false) String size,
            @RequestParam(value = "minPrice", required = false) Double minPrice,
            @RequestParam(value = "maxPrice", required = false) Double maxPrice,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "pageSize", defaultValue = "6") int pageSize,
            Model model) {

        model.addAttribute("isLandingPage", true);

        List<Shoe> featuredShoes = shoeService.getFeaturedShoes(4);
        model.addAttribute("featuredShoes", featuredShoes);
        model.addAttribute("heroShoe", featuredShoes.isEmpty() ? null : featuredShoes.get(0));
        model.addAttribute("totalCatalogShoes", shoeService.countTotalShoes());

        populateCatalogModel(keyword, brand, category, size, minPrice, maxPrice, page, pageSize, model);

        return "index";
    }

    /**
     * Endpoint trả về fragment danh sách giày cho lọc & phân trang AJAX không reload trang
     */
    @GetMapping("/shoes/fragment")
    public String catalogFragment(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "brand", required = false) String brand,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "size", required = false) String size,
            @RequestParam(value = "minPrice", required = false) Double minPrice,
            @RequestParam(value = "maxPrice", required = false) Double maxPrice,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "pageSize", defaultValue = "6") int pageSize,
            Model model) {

        populateCatalogModel(keyword, brand, category, size, minPrice, maxPrice, page, pageSize, model);
        return "index :: catalogResults";
    }

    /**
     * API JSON phục vụ Quick-View Modal chọn size/màu trước khi thêm vào giỏ hàng
     */
    @GetMapping("/shoes/{id}/quick-view")
    @ResponseBody
    public ResponseEntity<QuickViewShoeDto> quickViewShoe(@PathVariable("id") String id) {
        return shoeService.findById(id)
                .map(QuickViewShoeDto::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Xem chi tiết sản phẩm giày theo ID
     */
    @GetMapping("/shoes/{id}")
    public String shoeDetail(@PathVariable("id") String id, Model model) {
        Optional<Shoe> shoeOptional = shoeService.findById(id);
        if (shoeOptional.isEmpty()) {
            return "redirect:/?error=not_found";
        }

        Shoe shoe = shoeOptional.get();
        model.addAttribute("shoe", shoe);
        model.addAttribute("variants", shoe.getVariants());
        model.addAttribute("availableSizes", shoe.getAvailableSizes());
        model.addAttribute("totalStock", shoe.getTotalStock());

        return "shoe-detail";
    }

    private void populateCatalogModel(String keyword, String brand, String category, String size,
                                      Double minPrice, Double maxPrice, int page, int pageSize, Model model) {
        int safePage = Math.max(0, page);
        int safePageSize = pageSize > 0 ? Math.min(pageSize, 24) : 6;
        Pageable pageable = PageRequest.of(safePage, safePageSize);

        Page<Shoe> shoePage = shoeService.filterShoes(keyword, brand, category, minPrice, maxPrice, size, pageable);

        model.addAttribute("shoePage", shoePage);
        model.addAttribute("shoes", shoePage.getContent());
        model.addAttribute("currentPage", safePage);
        model.addAttribute("totalPages", shoePage.getTotalPages());
        model.addAttribute("totalElements", shoePage.getTotalElements());

        model.addAttribute("brands", shoeService.getAllBrands());
        model.addAttribute("categories", shoeService.getAllCategories());
        model.addAttribute("allSizes", shoeService.getAllStandardSizes());

        model.addAttribute("keyword", keyword != null ? keyword : "");
        model.addAttribute("selectedBrand", brand != null ? brand : "");
        model.addAttribute("selectedCategory", category != null ? category : "");
        model.addAttribute("selectedSize", size != null ? size : "");
        model.addAttribute("minPrice", minPrice);
        model.addAttribute("maxPrice", maxPrice);
    }

    public record QuickViewShoeDto(
            String id,
            String name,
            String brand,
            String category,
            double price,
            String imageUrl,
            String description,
            int totalStock,
            boolean outOfStock,
            List<ShoeVariant> variants
    ) {
        public static QuickViewShoeDto from(Shoe shoe) {
            List<ShoeVariant> safeVariants = shoe.getVariants() != null
                    ? shoe.getVariants()
                    : Collections.emptyList();
            return new QuickViewShoeDto(
                    shoe.getId(),
                    shoe.getName(),
                    shoe.getBrand(),
                    shoe.getCategory(),
                    shoe.getPrice(),
                    shoe.getImageUrl(),
                    shoe.getDescription(),
                    shoe.getTotalStock(),
                    shoe.isOutOfStock(),
                    safeVariants
            );
        }
    }
}
