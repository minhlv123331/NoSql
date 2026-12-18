/**
 * SNEAKPEAK LANDING PAGE SCRIPT
 * Bao gồm:
 * 1. Thanh tiến trình cuộn (transform: scaleX) + Header đổi nền blur/thu nhỏ khi cuộn
 * 2. Scroll Spy đánh dấu mục menu đang xem
 * 3. Animation GSAP + ScrollTrigger (tôn trọng prefers-reduced-motion, tối ưu mobile)
 * 4. Lọc & phân trang AJAX tại chỗ (giữ nguyên URL via history.replaceState, fallback GET)
 * 5. Quick-View Modal chọn size/màu trước khi POST /cart/add kèm CSRF token
 */
document.addEventListener('DOMContentLoaded', function () {
    const prefersReducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

    initScrollUI(prefersReducedMotion);
    initScrollSpy();
    initGsapAnimations(prefersReducedMotion);
    initAjaxCatalog(prefersReducedMotion);
    initQuickViewModal();
});

/**
 * 1. Thanh tiến trình cuộn đầu trang & hiệu ứng Header trong suốt -> blur thu gọn
 */
function initScrollUI(prefersReducedMotion) {
    const progressBar = document.getElementById('scrollProgressBar');
    const navbar = document.getElementById('mainLandingNavbar');
    let ticking = false;

    function updateOnScroll() {
        const scrollTop = window.scrollY || document.documentElement.scrollTop || 0;
        const docHeight = document.documentElement.scrollHeight - window.innerHeight;

        if (progressBar) {
            const ratio = docHeight > 0 ? Math.min(1, Math.max(0, scrollTop / docHeight)) : 0;
            progressBar.style.transform = `scaleX(${ratio})`;
        }

        if (navbar) {
            if (scrollTop > 40) {
                navbar.classList.add('is-scrolled');
            } else {
                navbar.classList.remove('is-scrolled');
            }
        }
        ticking = false;
    }

    window.addEventListener('scroll', function () {
        if (!ticking) {
            window.requestAnimationFrame(updateOnScroll);
            ticking = true;
        }
    }, { passive: true });

    updateOnScroll();

    // Đóng navbar collapse trên mobile sau khi bấm anchor link
    const navCollapse = document.getElementById('navContent');
    if (navCollapse) {
        navCollapse.querySelectorAll('a.scroll-spy-link').forEach(link => {
            link.addEventListener('click', () => {
                if (navCollapse.classList.contains('show') && window.bootstrap) {
                    const bsCollapse = bootstrap.Collapse.getOrCreateInstance(navCollapse);
                    bsCollapse.hide();
                }
            });
        });
    }
}

/**
 * 2. Scroll Spy tự động đánh dấu anchor link đang nằm trong khung nhìn
 */
function initScrollSpy() {
    const navLinks = Array.from(document.querySelectorAll('.scroll-spy-link[data-section]'));
    const sections = navLinks
        .map(link => document.getElementById(link.getAttribute('data-section')))
        .filter(Boolean);

    if (sections.length === 0) return;

    function setActiveLink(sectionId) {
        navLinks.forEach(link => {
            const isActive = link.getAttribute('data-section') === sectionId;
            link.classList.toggle('active', isActive);
        });
    }

    const observer = new IntersectionObserver((entries) => {
        entries.forEach(entry => {
            if (entry.isIntersecting) {
                setActiveLink(entry.target.id);
            }
        });
    }, {
        rootMargin: '-25% 0px -55% 0px',
        threshold: 0.01
    });

    sections.forEach(sec => observer.observe(sec));
}

/**
 * 3. Hiệu ứng GSAP + ScrollTrigger (chỉ animate transform và opacity)
 */
function initGsapAnimations(prefersReducedMotion) {
    if (prefersReducedMotion || typeof gsap === 'undefined' || typeof ScrollTrigger === 'undefined') {
        return;
    }

    gsap.registerPlugin(ScrollTrigger);

    const mm = gsap.matchMedia();

    mm.add({
        isDesktop: '(min-width: 768px)',
        isMobile: '(max-width: 767.98px)'
    }, (context) => {
        const { isMobile } = context.conditions;
        const slideOffset = isMobile ? 18 : 30;
        const animDuration = isMobile ? 0.55 : 0.75;

        // Hero: tiêu đề & nội dung xuất hiện theo từng lớp (stagger)
        gsap.from('.hero-stagger', {
            y: slideOffset,
            opacity: 0,
            duration: animDuration,
            stagger: 0.11,
            ease: 'power2.out',
            clearProps: 'transform,opacity'
        });

        // Hero: ảnh giày xuất hiện và có hiệu ứng parallax + xoay nhẹ theo thanh cuộn
        const heroShowcase = document.querySelector('#heroShowcaseCard');
        if (heroShowcase) {
            gsap.from(heroShowcase, {
                y: slideOffset + 8,
                scale: 0.94,
                opacity: 0,
                duration: 0.85,
                delay: 0.18,
                ease: 'power2.out',
                clearProps: 'transform,opacity'
            });

            gsap.to(heroShowcase, {
                y: isMobile ? -16 : -36,
                rotation: isMobile ? -2 : -5,
                ease: 'none',
                scrollTrigger: {
                    trigger: '#hero',
                    start: 'top top',
                    end: 'bottom top',
                    scrub: true
                }
            });
        }

        // Các section khác: fade-in + trượt lên nhẹ khi cuộn vào khung nhìn
        document.querySelectorAll('.reveal-section').forEach(section => {
            const items = section.querySelectorAll('.reveal-item');
            if (items.length === 0) return;

            gsap.from(items, {
                y: slideOffset,
                opacity: 0,
                duration: animDuration,
                stagger: isMobile ? 0.06 : 0.09,
                ease: 'power2.out',
                clearProps: 'transform,opacity',
                scrollTrigger: {
                    trigger: section,
                    start: 'top 84%',
                    once: true
                }
            });
        });
    });
}

/**
 * 4. Lọc và phân trang AJAX tại chỗ (không reload trang, giữ URL bằng history.replaceState)
 */
function initAjaxCatalog(prefersReducedMotion) {
    const filterForm = document.getElementById('filterForm');
    const catalogWrapper = document.getElementById('catalogResultsWrapper');
    if (!filterForm || !catalogWrapper) return;

    const resetBtn = document.getElementById('btnResetFilters');

    function buildQueryParams(pageOverride) {
        const formData = new FormData(filterForm);
        const params = new URLSearchParams();
        for (const [key, value] of formData.entries()) {
            const trimmed = typeof value === 'string' ? value.trim() : value;
            if (trimmed !== '') {
                params.set(key, trimmed);
            }
        }
        if (pageOverride !== undefined && pageOverride !== null && pageOverride !== '') {
            if (Number(pageOverride) > 0) {
                params.set('page', String(pageOverride));
            } else {
                params.delete('page');
            }
        }
        return params;
    }

    async function loadCatalog(params, scrollToCatalog) {
        catalogWrapper.classList.add('catalog-loading');
        try {
            const fragmentUrl = '/shoes/fragment' + (params.toString() ? '?' + params.toString() : '');
            const response = await fetch(fragmentUrl, {
                headers: { 'X-Requested-With': 'XMLHttpRequest' }
            });

            if (!response.ok) {
                throw new Error('HTTP ' + response.status);
            }

            const html = await response.text();
            catalogWrapper.innerHTML = html;

            // Cập nhật URL chia sẻ được bằng history.replaceState mà không reload
            const queryStr = params.toString();
            const newUrl = queryStr ? `/?${queryStr}#catalog` : '/#catalog';
            window.history.replaceState(null, '', newUrl);

            // Tạo hiệu ứng xuất hiện mượt cho các thẻ mới tải về
            if (!prefersReducedMotion && typeof gsap !== 'undefined') {
                const newCards = catalogWrapper.querySelectorAll('.product-card');
                if (newCards.length > 0) {
                    gsap.from(newCards, {
                        y: 18,
                        opacity: 0,
                        duration: 0.45,
                        stagger: 0.05,
                        ease: 'power2.out',
                        clearProps: 'transform,opacity'
                    });
                }
            }

            if (scrollToCatalog) {
                const catalogSection = document.getElementById('catalog');
                if (catalogSection) {
                    catalogSection.scrollIntoView({ behavior: prefersReducedMotion ? 'auto' : 'smooth' });
                }
            }
        } catch (err) {
            // Fallback: nếu fetch lỗi, điều hướng GET truyền thống tới #catalog
            const queryStr = params.toString();
            window.location.href = queryStr ? `/?${queryStr}#catalog` : '/#catalog';
        } finally {
            catalogWrapper.classList.remove('catalog-loading');
        }
    }

    filterForm.addEventListener('submit', function (e) {
        e.preventDefault();
        const params = buildQueryParams(0);
        loadCatalog(params, false);
    });

    // Tự động lọc khi bấm chọn radio size (không reload)
    filterForm.querySelectorAll('input[name="size"]').forEach(radio => {
        radio.addEventListener('change', function () {
            const params = buildQueryParams(0);
            loadCatalog(params, false);
        });
    });

    // Nút đặt lại bộ lọc
    if (resetBtn) {
        resetBtn.addEventListener('click', function (e) {
            e.preventDefault();
            filterForm.reset();
            const keywordInput = filterForm.querySelector('input[name="keyword"]');
            if (keywordInput) keywordInput.value = '';
            filterForm.querySelectorAll('select').forEach(sel => sel.value = '');
            const allSizeRadio = filterForm.querySelector('input[name="size"][value=""]');
            if (allSizeRadio) allSizeRadio.checked = true;
            filterForm.querySelectorAll('input[type="number"]').forEach(inp => inp.value = '');
            loadCatalog(new URLSearchParams(), false);
        });
    }

    // Event delegation cho các nút phân trang & nút xóa bộ lọc trong vùng kết quả AJAX
    catalogWrapper.addEventListener('click', function (e) {
        const pageLink = e.target.closest('a.ajax-page-link');
        if (pageLink) {
            e.preventDefault();
            const targetPage = pageLink.getAttribute('data-page') || '0';
            const params = buildQueryParams(targetPage);
            loadCatalog(params, true);
            return;
        }

        const clearFilterBtn = e.target.closest('a.ajax-clear-filters');
        if (clearFilterBtn && resetBtn) {
            e.preventDefault();
            resetBtn.click();
        }
    });
}

/**
 * 5. Quick-View Modal chọn size/màu và POST /cart/add (kèm CSRF token từ form Thymeleaf)
 */
function initQuickViewModal() {
    const modalEl = document.getElementById('quickViewModal');
    if (!modalEl || !window.bootstrap) return;

    const modal = bootstrap.Modal.getOrCreateInstance(modalEl);
    const form = document.getElementById('quickViewAddToCartForm');
    const authMarker = document.getElementById('authStatusMarker');
    const isAuthenticated = authMarker !== null && authMarker.dataset.authenticated === 'true';

    const loadingBox = document.getElementById('qvLoading');
    const contentBox = document.getElementById('qvContent');
    const errorBox = document.getElementById('qvError');

    const qvImage = document.getElementById('qvImage');
    const qvBrand = document.getElementById('qvBrand');
    const qvCategory = document.getElementById('qvCategory');
    const qvName = document.getElementById('qvName');
    const qvPrice = document.getElementById('qvPrice');
    const qvDescription = document.getElementById('qvDescription');
    const qvVariants = document.getElementById('qvVariants');
    const qvSelectedInfo = document.getElementById('qvSelectedInfo');
    const qvStockBadge = document.getElementById('qvStockBadge');
    const qvShoeIdInput = document.getElementById('qvShoeIdInput');
    const qvColorInput = document.getElementById('qvColorInput');
    const qvQuantityInput = document.getElementById('qvQuantityInput');
    const qvBtnMinus = document.getElementById('qvBtnMinus');
    const qvBtnPlus = document.getElementById('qvBtnPlus');
    const qvSubmitBtn = document.getElementById('qvSubmitBtn');
    const qvDetailLink = document.getElementById('qvDetailLink');

    const fallbackImg = 'https://images.unsplash.com/photo-1542291026-7eec264c27ff?w=800&auto=format&fit=crop&q=80';

    function formatVnd(amount) {
        return new Intl.NumberFormat('vi-VN').format(Math.round(amount || 0)) + ' đ';
    }

    function updateSelectedVariant(radio) {
        if (!radio) return;
        const size = radio.value;
        const color = radio.getAttribute('data-color') || '';
        const stock = parseInt(radio.getAttribute('data-stock'), 10) || 0;

        qvColorInput.value = color;
        qvStockBadge.textContent = `Còn ${stock} đôi`;
        qvSelectedInfo.textContent = `Đang chọn: Size ${size}${color ? ' - Màu ' + color : ''}`;
        qvQuantityInput.max = stock;
        if (parseInt(qvQuantityInput.value, 10) > stock) {
            qvQuantityInput.value = Math.max(1, stock);
        }
    }

    async function openQuickView(shoeId) {
        loadingBox.classList.remove('d-none');
        contentBox.classList.add('d-none');
        errorBox.classList.add('d-none');
        modal.show();

        try {
            const res = await fetch(`/shoes/${encodeURIComponent(shoeId)}/quick-view`);
            if (!res.ok) {
                throw new Error('Không thể tải thông tin sản phẩm.');
            }
            const shoe = await res.json();

            qvShoeIdInput.value = shoe.id;
            qvImage.src = shoe.imageUrl || fallbackImg;
            qvImage.alt = shoe.name || 'SneakPeak Shoe';
            qvImage.onerror = function () {
                this.onerror = null;
                this.src = fallbackImg;
            };
            qvBrand.textContent = shoe.brand || '';
            qvCategory.textContent = shoe.category || '';
            qvName.textContent = shoe.name || '';
            qvPrice.textContent = formatVnd(shoe.price);
            qvDescription.textContent = shoe.description || '';
            qvDetailLink.href = `/shoes/${encodeURIComponent(shoe.id)}`;
            qvQuantityInput.value = 1;

            // Render danh sách biến thể size/màu
            qvVariants.innerHTML = '';
            let firstAvailableRadio = null;
            const variants = Array.isArray(shoe.variants) ? shoe.variants : [];

            variants.forEach((v, idx) => {
                const wrapper = document.createElement('div');
                const input = document.createElement('input');
                const label = document.createElement('label');
                const inputId = `qv_var_${idx}`;

                input.type = 'radio';
                input.className = 'btn-check';
                input.id = inputId;
                input.autocomplete = 'off';

                if (v.stock > 0) {
                    input.name = 'size';
                    input.value = v.size;
                    input.required = true;
                    input.setAttribute('data-stock', v.stock);
                    input.setAttribute('data-color', v.color || '');

                    label.className = 'btn btn-outline-dark btn-sm px-3 py-2 rounded-3';
                    label.setAttribute('for', inputId);
                    label.innerHTML = `<span class="fw-bold">${escapeHtml(v.size)}</span>` +
                        (v.color ? `<small class="d-block text-muted" style="font-size:0.65rem;">${escapeHtml(v.color)}</small>` : '');

                    input.addEventListener('change', () => updateSelectedVariant(input));
                    if (!firstAvailableRadio) {
                        firstAvailableRadio = input;
                    }
                } else {
                    input.disabled = true;
                    label.className = 'btn btn-outline-secondary btn-sm px-3 py-2 rounded-3 opacity-50';
                    label.setAttribute('for', inputId);
                    label.style.textDecoration = 'line-through';
                    label.innerHTML = `<span class="fw-bold">${escapeHtml(v.size)}</span><small class="d-block text-danger" style="font-size:0.65rem;">Hết</small>`;
                }

                wrapper.appendChild(input);
                wrapper.appendChild(label);
                qvVariants.appendChild(wrapper);
            });

            if (firstAvailableRadio && !shoe.outOfStock) {
                firstAvailableRadio.checked = true;
                updateSelectedVariant(firstAvailableRadio);
                qvSubmitBtn.disabled = false;
                qvSubmitBtn.innerHTML = isAuthenticated
                    ? '<i class="bi bi-cart-plus me-2"></i> THÊM VÀO GIỎ HÀNG'
                    : '<i class="bi bi-box-arrow-in-right me-2"></i> ĐĂNG NHẬP ĐỂ THÊM VÀO GIỎ';
            } else {
                qvColorInput.value = '';
                qvStockBadge.textContent = 'Hết hàng';
                qvSelectedInfo.textContent = 'Sản phẩm hiện đã hết tất cả các size.';
                qvSubmitBtn.disabled = true;
                qvSubmitBtn.innerHTML = '<i class="bi bi-x-circle me-2"></i> TẠM HẾT HÀNG';
            }

            loadingBox.classList.add('d-none');
            contentBox.classList.remove('d-none');
        } catch (err) {
            loadingBox.classList.add('d-none');
            errorBox.textContent = err.message || 'Đã có lỗi xảy ra.';
            errorBox.classList.remove('d-none');
        }
    }

    // Event delegation cho nút "Thêm vào giỏ" trên cả #featured và #catalog
    document.addEventListener('click', function (e) {
        const quickBtn = e.target.closest('.btn-quick-view');
        if (!quickBtn) return;

        e.preventDefault();
        const shoeId = quickBtn.getAttribute('data-shoe-id');
        if (shoeId) {
            openQuickView(shoeId);
        }
    });

    if (qvBtnMinus) {
        qvBtnMinus.addEventListener('click', function () {
            const val = parseInt(qvQuantityInput.value, 10) || 1;
            if (val > 1) qvQuantityInput.value = val - 1;
        });
    }

    if (qvBtnPlus) {
        qvBtnPlus.addEventListener('click', function () {
            const val = parseInt(qvQuantityInput.value, 10) || 1;
            const max = parseInt(qvQuantityInput.max, 10) || 99;
            if (val < max) qvQuantityInput.value = val + 1;
        });
    }

    // Nếu chưa đăng nhập -> chuyển tới /login trước khi gửi POST /cart/add
    if (form) {
        form.addEventListener('submit', function (e) {
            if (!isAuthenticated) {
                e.preventDefault();
                window.location.href = '/login';
            }
        });
    }
}

function escapeHtml(str) {
    return String(str || '')
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#39;');
}
