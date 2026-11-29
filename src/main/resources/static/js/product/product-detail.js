let outStock = document.getElementById('out-stock').value;
let accessory = document.getElementById('product-accessory').value;
let productPrice = document.getElementById('final-price').value;
let productIdInput = document.getElementById('product-id').value;
let productId = parseInt(productIdInput);

let productName = document.getElementById('product-name').value;

let variations = JSON.parse(document.getElementById('variations').value);

// Mobile
let selectedColorMobile = null;
let selectedSizeMobile = null;
let selectedTypeMobile = null;

// PC
let selectedColor = null;
let selectedSize = null;
let selectedType = null;

function hasTypeOptions() {
    return document.querySelectorAll('.type-button, .type-button-mobile').length > 0;
}

function hasColorOptions() {
    return document.querySelectorAll('.color-button, .color-button-mobile').length > 0;
}

function hasSizeOptions() {
    return document.querySelectorAll('.size-button, .size-button-mobile').length > 0;
}

function requireSelectionsDesktop() {
    if (accessory === 'false') {
        if (hasColorOptions() && !selectedColor) {
            showWarningPopup('fail');
            return false;
        }
        if (hasTypeOptions() && !selectedType) {
            showWarningPopup('fail');
            return false;
        }
        if (hasSizeOptions() && !selectedSize) {
            showWarningPopup('fail');
            return false;
        }
    }
    return true;
}

function requireSelectionsMobile() {
    if (accessory === 'false') {
        if (hasColorOptions() && !selectedColorMobile) {
            showWarningPopup('fail');
            return false;
        }
        if (hasTypeOptions() && !selectedTypeMobile) {
            showWarningPopup('fail');
            return false;
        }
        if (hasSizeOptions() && !selectedSizeMobile) {
            showWarningPopup('fail');
            return false;
        }
    }
    return true;
}

// ====================================== PC Thread =========================================

document.addEventListener('DOMContentLoaded', () => {
    preparePriceBlocks();
    captureProductPrices();
    showVariationPrice(null, null, null);
    resumePendingCartAdd();
    const colorButtons = document.querySelectorAll('.color-button');
    const sizeButtons = document.querySelectorAll('.size-button');
    const typeButtons = document.querySelectorAll('.type-button');
    const slider = document.getElementById('product-slider');
    const colorImageWrapper = document.getElementById('color-image-wrapper');
    const colorImage = document.getElementById('color-image');

    colorButtons.forEach(button => {
        button.addEventListener('click', function() {
            selectedColor = button.innerText;
            highlightButton(colorButtons, button);

            let matchingVariationPC = variations.filter(v =>  v.color === selectedColor);
            if (selectedSize != null) {
                matchingVariationPC = variations.filter(v =>  v.color === selectedColor && v.size === selectedSize);
            }
            if (hasTypeOptions() && selectedType != null) {
                matchingVariationPC = matchingVariationPC.filter(v => v.type === selectedType);
            }

            if (matchingVariationPC.length > 0) {
                if (matchingVariationPC[0].image !== null) {
                    slider.style.display = 'none';
                    colorImageWrapper.style.display = 'block';
                    colorImage.src = matchingVariationPC[0].image;
                }
            }

            setTimeout(() => {
                onColorClick(button.innerText);
            }, 100);
            showVariationPrice(selectedColor, selectedSize, selectedType);
        });
    });

    sizeButtons.forEach(button => {
        button.addEventListener('click', function() {
            selectedSize = button.innerText;
            highlightButtonSize(sizeButtons, button);

            setTimeout(() => {
                onSizeClick(button.innerText);

                let matchingVariations = variations.filter(v => v.size === selectedSize && v.color === selectedColor);
                if (hasTypeOptions() && selectedType != null) {
                    matchingVariations = matchingVariations.filter(v => v.type === selectedType);
                }
                if (matchingVariations.length > 0) {
                    if (matchingVariations[0].image !== null) {
                        slider.style.display = 'none';
                        colorImageWrapper.style.display = 'block';
                        colorImage.src = matchingVariations[0].image;
                    }
                }
                showVariationPrice(selectedColor, selectedSize, selectedType);
            }, 100);
        });
    });

    // PC type buttons
    typeButtons.forEach(button => {
        button.addEventListener('click', function() {
            selectedType = button.innerText;
            typeButtons.forEach(b => b.classList.remove('active'));
            button.classList.add('active');

            // Update display image based on selected type too
            let matching = variations.filter(v => (!selectedColor || v.color === selectedColor) && (!selectedSize || v.size === selectedSize));
            matching = matching.filter(v => v.type === selectedType);
            if (matching.length > 0 && matching[0].image !== null) {
                const slider = document.getElementById('product-slider');
                const colorImageWrapper = document.getElementById('color-image-wrapper');
                const colorImage = document.getElementById('color-image');
                slider.style.display = 'none';
                colorImageWrapper.style.display = 'block';
                colorImage.src = matching[0].image;
            }
            showVariationPrice(selectedColor, selectedSize, selectedType);
        });
    });

    function highlightButton(buttons, selectedButton) {
        buttons.forEach(button => button.classList.remove('active'));
        selectedButton.classList.add('active');
    }

    function highlightButtonSize(buttons, selectedButton) {
        sizeButtons.forEach(button => button.classList.remove('active'));
        buttons.forEach(button => {
            button.style.backgroundColor = '';
            button.style.color = '';
        });

        selectedButton.style.backgroundColor = '#6c757d';
        selectedButton.style.color = 'white';
    }

    updateVariationDisplay(variations);
});

function updateVariationDisplay(variations) {
    // Lưu trữ các màu sắc, kích thước, kiểu còn hàng
    const enabledColors = new Set();
    const enabledSizesByColor = {}; // Lưu trữ kích thước hợp lệ theo màu sắc
    const enabledSizes = new Set(); // Lưu trữ các size có remainQuantity > 0
    const enabledTypes = new Set();

    // Duyệt qua variations để xác định màu và kích thước còn hàng
    variations.forEach(variation => {
        if (variation.remainQuantity > 0) {
            enabledColors.add(variation.color); // Thêm màu vào Set nếu còn hàng

            // Kiểm tra và thêm kích thước vào danh sách của màu sắc tương ứng
            if (!enabledSizesByColor[variation.color]) {
                enabledSizesByColor[variation.color] = new Set();
            }
            enabledSizesByColor[variation.color].add(variation.size);

            enabledSizes.add(variation.size); // Thêm kích thước có sẵn vào Set
            if (variation.type) {
                enabledTypes.add(variation.type);
            }
        }
    });

    // Cập nhật trạng thái của tất cả các button màu sắc và kích thước
    const allColorElements = document.querySelectorAll('[id^="color-pc-"]');
    allColorElements.forEach(colorElement => {
        const color = colorElement.id.replace('color-pc-', '');
        
        if (enabledColors.has(color)) {
            colorElement.classList.remove('disabled'); // Bỏ disabled cho màu
        } else {
            colorElement.classList.add('disabled'); // Thêm disabled cho màu
        }
    });

    const allSizeElements = document.querySelectorAll('[id^="size-pc-"]');
    allSizeElements.forEach(sizeElement => {
        const size = sizeElement.id.replace('size-pc-', '');
        
        if (enabledSizes.has(size)) {
            sizeElement.classList.remove('disabled'); // Bỏ disabled cho kích thước
        } else {
            sizeElement.classList.add('disabled'); // Thêm disabled cho kích thước
        }
    });

    // Cập nhật trạng thái của tất cả các button kiểu nếu có
    const allTypeElements = document.querySelectorAll('.type-button');
    if (allTypeElements && allTypeElements.length > 0) {
        allTypeElements.forEach(typeElement => {
            const typeVal = typeElement.innerText;
            if (enabledTypes.has(typeVal)) {
                typeElement.classList.remove('disabled');
            } else {
                typeElement.classList.add('disabled');
            }
        });
    }
}

function onSizeClick(size) {
    // Ẩn hoặc vô hiệu hóa các button màu sắc không thuộc kích thước đã chọn
    const allColorElements = document.querySelectorAll('[id^="color-pc-"]');
    allColorElements.forEach(colorElement => {
        const color = colorElement.id.replace('color-pc-', '');
        
        // Lọc các variation có size đã chọn và màu phù hợp
        let matchingVariations = variations.filter(v => v.size === size && v.color === color);
        if (hasTypeOptions() && selectedType != null) {
            matchingVariations = matchingVariations.filter(v => v.type === selectedType);
        }
        
        if (matchingVariations.length === 0 || matchingVariations[0].remainQuantity <= 0) {
            colorElement.classList.add('disabled'); // Nếu không có variation hợp lệ thì vô hiệu hóa màu
        } else {
            colorElement.classList.remove('disabled'); // Hiển thị màu nếu có variation hợp lệ
        }
    });

    // Cập nhật khả dụng cho type theo size đã chọn và (nếu có) màu đã chọn
    const allTypeElements = document.querySelectorAll('.type-button');
    if (allTypeElements && allTypeElements.length > 0) {
        allTypeElements.forEach(typeElement => {
            const typeVal = typeElement.innerText;
            let matching = variations.filter(v => v.size === size);
            if (selectedColor) matching = matching.filter(v => v.color === selectedColor);
            const hasStock = matching.some(v => v.type === typeVal && v.remainQuantity > 0);
            if (hasStock) {
                typeElement.classList.remove('disabled');
            } else {
                typeElement.classList.add('disabled');
                typeElement.classList.remove('active');
                if (selectedType === typeVal) selectedType = null;
            }
        });
    }
}

function onColorClick(color) {
    // Ẩn hoặc vô hiệu hóa các button kích thước không thuộc màu đã chọn
    const allSizeElements = document.querySelectorAll('[id^="size-pc-"]');
    allSizeElements.forEach(sizeElement => {
        const size = sizeElement.id.replace('size-pc-', '');
        let matchingVariations = variations.filter(v => v.size === size && v.color === color);
        if (hasTypeOptions() && selectedType != null) {
            matchingVariations = matchingVariations.filter(v => v.type === selectedType);
        }
        
        if (matchingVariations.length === 0 || matchingVariations[0].remainQuantity <= 0) {
            sizeElement.classList.add('disabled'); // Nếu không có variation hợp lệ thì vô hiệu hóa kích thước
        } else {
            sizeElement.classList.remove('disabled'); // Hiển thị kích thước nếu có variation hợp lệ
        }
    });

    // Cập nhật khả dụng cho type theo màu đã chọn và (nếu có) size đã chọn
    const allTypeElements = document.querySelectorAll('.type-button');
    if (allTypeElements && allTypeElements.length > 0) {
        allTypeElements.forEach(typeElement => {
            const typeVal = typeElement.innerText;
            let matching = variations.filter(v => v.color === color);
            if (selectedSize) matching = matching.filter(v => v.size === selectedSize);
            const hasStock = matching.some(v => v.type === typeVal && v.remainQuantity > 0);
            if (hasStock) {
                typeElement.classList.remove('disabled');
            } else {
                typeElement.classList.add('disabled');
                typeElement.classList.remove('active');
                if (selectedType === typeVal) selectedType = null;
            }
        });
    }
}

// ===================== Thêm vào giỏ (desktop + mobile dùng chung, giỏ nằm trên server) =====================

function variationPriceIsValid(variation) {
    return variation && Number(variation.retailPrice) > 0 && Number(variation.finalPrice) > 0;
}

function formatVariationMoney(amount) {
    return Number(amount).toLocaleString('en-US') + 'VND';
}

function variationDiscountPercent(variation) {
    const list = Number(variation.retailPrice);
    const sell = Number(variation.finalPrice);
    if (!(list > 0) || !(sell > 0) || sell >= list) {
        return 0;
    }
    const stored = Number(variation.discount);
    if (!isNaN(stored) && stored > 0) {
        return Math.round(stored);
    }
    return Math.round((list - sell) * 100 / list);
}

let productPriceSnapshot = [];

function productDiscountPercent() {
    const listInput = document.getElementById('product-price');
    const sellInput = document.getElementById('final-price');
    const list = listInput ? Number(listInput.value) : 0;
    const sell = sellInput ? Number(sellInput.value) : 0;
    if (!(list > 0) || !(sell > 0) || sell >= list) {
        return 0;
    }
    return Math.round((list - sell) * 100 / list);
}

function ensureDiscountBadge(block) {
    const existing = block.querySelector('.js-discount-badge');
    if (existing) {
        return existing;
    }
    const sale = block.querySelector('.js-sale-price');
    const list = block.querySelector('.js-list-price');
    if (!sale) {
        return null;
    }
    let row = block.querySelector('.pro-price');
    if (!row) {
        row = document.createElement('div');
        row.className = 'pro-price';
        block.insertBefore(row, list || sale);
        if (list) {
            row.appendChild(list);
        }
        row.appendChild(sale);
    }
    const badge = document.createElement('span');
    badge.className = 'discount-badge js-discount-badge';
    badge.style.display = 'none';
    row.appendChild(badge);
    return badge;
}

function preparePriceBlocks() {
    const percent = productDiscountPercent();
    document.querySelectorAll('.pro-title').forEach(function (block) {
        const badge = ensureDiscountBadge(block);
        if (!badge || badge.textContent) {
            return;
        }
        const list = block.querySelector('.js-list-price');
        const amount = block.querySelector('.price');
        const ranged = amount && amount.textContent.indexOf(' - ') >= 0;
        const listHidden = list && list.style.display === 'none';
        if (percent > 0 && !listHidden && !ranged) {
            badge.textContent = '-' + percent + '%';
            badge.style.display = '';
        }
    });
}

function captureProductPrices() {
    productPriceSnapshot = Array.from(document.querySelectorAll('.pro-title')).map(function (block) {
        const list = block.querySelector('.js-list-price');
        const sale = block.querySelector('.js-sale-price');
        const amount = block.querySelector('.price');
        const badge = block.querySelector('.js-discount-badge');
        return {
            list: list,
            sale: sale,
            amount: amount,
            badge: badge,
            listText: list ? list.textContent : '',
            listDisplay: list ? list.style.display : '',
            saleStyle: sale ? sale.getAttribute('style') : '',
            amountText: amount ? amount.textContent : '',
            badgeText: badge ? badge.textContent : '',
            badgeDisplay: badge ? badge.style.display : ''
        };
    }).filter(function (row) { return row.amount; });
}

function paintProductPrices() {
    productPriceSnapshot.forEach(function (row) {
        row.amount.textContent = row.amountText;
        if (row.sale) {
            if (row.saleStyle) {
                row.sale.setAttribute('style', row.saleStyle);
            } else {
                row.sale.removeAttribute('style');
            }
        }
        if (row.list) {
            row.list.textContent = row.listText;
            row.list.style.display = row.listDisplay;
        }
        if (row.badge) {
            row.badge.textContent = row.badgeText;
            row.badge.style.display = row.badgeDisplay;
        }
    });
}

function paintDiscountBadge(row, percent) {
    if (!row.badge) {
        return;
    }
    if (percent > 0) {
        row.badge.textContent = '-' + percent + '%';
        row.badge.style.display = '';
    } else {
        row.badge.style.display = 'none';
    }
}

function paintVariationPrices(variation) {
    const list = Number(variation.retailPrice);
    const sell = Number(variation.finalPrice);
    const percent = variationDiscountPercent(variation);
    productPriceSnapshot.forEach(function (row) {
        row.amount.textContent = formatVariationMoney(sell);
        if (row.sale) {
            if (sell < list) {
                row.sale.style.color = 'red';
            } else {
                row.sale.style.color = '';
            }
        }
        if (row.list) {
            if (sell < list) {
                row.list.style.display = '';
                row.list.textContent = formatVariationMoney(list);
            } else {
                row.list.style.display = 'none';
            }
        }
        paintDiscountBadge(row, percent);
    });
}

function selectedVariation(color, size, type) {
    const useType = hasTypeOptions() && type;
    const matches = variations.filter(v =>
        (!color || v.color === color) && (!size || v.size === size) && (!useType || v.type === type));
    return matches.length === 1 ? matches[0] : null;
}

function showVariationPrice(color, size, type) {
    if (!productPriceSnapshot.length) {
        captureProductPrices();
    }
    const variation = selectedVariation(color, size, type);
    if (!variationPriceIsValid(variation)) {
        paintProductPrices();
        return;
    }
    paintVariationPrices(variation);
}

function findVariation(color, size, type) {
    if (accessory === 'true') {
        return variations[0];
    }
    const useType = hasTypeOptions() && type;
    return variations.find(v =>
        (!color || v.color === color) && (!size || v.size === size) && (!useType || v.type === type));
}

function trackAddToCart() {
    if (window.fbq) {
        fbq('track', 'AddToCart', {
            content_name: productName,
            content_ids: [productId],
            content_type: 'product',
            value: productPrice,
            currency: 'VND'
        });
    }
}

const PENDING_CART_KEY = 'pendingCartAdd';

function isLoggedIn() {
    const input = document.getElementById('is-login');
    return input && input.value === 'true';
}

function redirectToLoginForCart(variationId, goToCart) {
    sessionStorage.setItem(PENDING_CART_KEY, JSON.stringify({
        variationId: variationId,
        goToCart: !!goToCart
    }));
    const next = window.location.pathname + window.location.search;
    window.location.href = '/SA/SA001/login?next=' + encodeURIComponent(next);
}

function postCartItem(variationId, goToCart) {
    fetch('/api/cart/items', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({variationId: variationId, quantity: 1})
    })
    .then(response => {
        if (response.status === 401) {
            redirectToLoginForCart(variationId, goToCart);
            return null;
        }
        if (!response.ok) {
            throw new Error('add-to-cart failed: ' + response.status);
        }
        return response.json();
    })
    .then(cart => {
        if (!cart) {
            return;
        }
        trackAddToCart();
        if (typeof updateHeaderBagCount === 'function') {
            updateHeaderBagCount(cart.totalQuantity);
        }
        if (goToCart) {
            window.location.href = '/cart-detail';
        } else {
            setTimeout(() => showPopup('success'), 500);
        }
    })
    .catch(error => {
        showPopup('fail');
        console.error('addToCart error', error);
    });
}

function resumePendingCartAdd() {
    if (!isLoggedIn()) {
        return;
    }
    const raw = sessionStorage.getItem(PENDING_CART_KEY);
    if (!raw) {
        return;
    }
    sessionStorage.removeItem(PENDING_CART_KEY);
    let pending;
    try {
        pending = JSON.parse(raw);
    } catch (error) {
        return;
    }
    if (!pending || !pending.variationId) {
        return;
    }
    postCartItem(pending.variationId, pending.goToCart);
}

/** Gửi 1 sản phẩm lên giỏ server (cộng dồn); header cập nhật theo số lượng server trả về. */
function submitToCart(color, size, type, requireSelections, goToCart) {
    if (outStock === 'true') {
        showOutStockPopup('fail');
        return;
    }
    if (!requireSelections()) return;

    const variation = findVariation(color, size, type);
    if (!variation) {
        showPopup('fail');
        return;
    }
    if (!isLoggedIn()) {
        redirectToLoginForCart(variation.variationId, goToCart);
        return;
    }
    postCartItem(variation.variationId, goToCart);
}

function addToCart() {
    submitToCart(selectedColor, selectedSize, selectedType, requireSelectionsDesktop, false);
}

function buyNow() {
    submitToCart(selectedColor, selectedSize, selectedType, requireSelectionsDesktop, true);
}

// ====================================== Mobile Thread =========================================

document.addEventListener('DOMContentLoaded', () => {
    const colorButtonMobiles = document.querySelectorAll('.color-button-mobile');
    const sizeButtonMobiles = document.querySelectorAll('.size-button-mobile');
    const typeButtonMobiles = document.querySelectorAll('.type-button-mobile');
    const slider = document.getElementById('product-slider');
    const colorImageWrapper = document.getElementById('color-image-wrapper');
    const colorImage = document.getElementById('color-image');

    // Xử lý sự kiện click cho nút màu
    colorButtonMobiles.forEach(button => {
        button.addEventListener('click', function () {
            selectedColorMobile = button.innerText;
            highlightButtonMobile(colorButtonMobiles, button);

            let matchingVariations = variations.filter(v =>  v.color === selectedColorMobile);
            if (selectedSizeMobile != null) {
                matchingVariations = variations.filter(v =>  v.color === selectedColorMobile && v.size === selectedSizeMobile);
            }
            if (hasTypeOptions() && selectedTypeMobile != null) {
                matchingVariations = matchingVariations.filter(v => v.type === selectedTypeMobile);
            }

            if (matchingVariations.length > 0) {
                if (matchingVariations[0].image !== null) {
                    slider.style.display = 'none';
                    colorImageWrapper.style.display = 'block';
                    colorImage.src = matchingVariations[0].image;
                }

            }

            setTimeout(() => {
                onColorClickMobile(button.innerText);
            }, 100);
            showVariationPrice(selectedColorMobile, selectedSizeMobile, selectedTypeMobile);
        });
    });

    // Xử lý sự kiện click cho nút kích thước
    sizeButtonMobiles.forEach(button => {
        button.addEventListener('click', function () {
            selectedSizeMobile = button.innerText;
            highlightButtonSizeMobile(sizeButtonMobiles, button);

            setTimeout(() => {
                onSizeClickMobile(button.innerText);

                let matchingVariations = variations.filter(v => v.size === selectedSizeMobile && v.color === selectedColorMobile);
                if (hasTypeOptions() && selectedTypeMobile != null) {
                    matchingVariations = matchingVariations.filter(v => v.type === selectedTypeMobile);
                }
                if (matchingVariations.length > 0) {
                    if (matchingVariations[0].image !== null) {
                        slider.style.display = 'none';
                        colorImageWrapper.style.display = 'block';
                        colorImage.src = matchingVariations[0].image;
                    }
                }
                showVariationPrice(selectedColorMobile, selectedSizeMobile, selectedTypeMobile);
            }, 100);
        });
    });

    // Mobile type buttons
    typeButtonMobiles.forEach(button => {
        button.addEventListener('click', function () {
            selectedTypeMobile = button.innerText;
            typeButtonMobiles.forEach(b => b.classList.remove('active'));
            button.classList.add('active');

            let matching = variations.filter(v => (!selectedColorMobile || v.color === selectedColorMobile) && (!selectedSizeMobile || v.size === selectedSizeMobile));
            matching = matching.filter(v => v.type === selectedTypeMobile);
            if (matching.length > 0 && matching[0].image !== null) {
                const slider = document.getElementById('product-slider');
                const colorImageWrapper = document.getElementById('color-image-wrapper');
                const colorImage = document.getElementById('color-image');
                slider.style.display = 'none';
                colorImageWrapper.style.display = 'block';
                colorImage.src = matching[0].image;
            }
            showVariationPrice(selectedColorMobile, selectedSizeMobile, selectedTypeMobile);
        });
    });

    // Hàm làm nổi bật nút màu khi chọn
    function highlightButtonMobile(buttons, selectedButton) {
        buttons.forEach(button => button.classList.remove('active'));
        selectedButton.classList.add('active');
    }

    // Hàm làm nổi bật nút kích thước khi chọn
    function highlightButtonSizeMobile(buttons, selectedButton) {
        buttons.forEach(button => button.classList.remove('active'));
        buttons.forEach(button => {
            button.style.backgroundColor = '';
            button.style.color = '';
        });

        selectedButton.style.backgroundColor = '#6c757d';
        selectedButton.style.color = 'white';
    }

    // Cập nhật trạng thái cho các variations ban đầu
    updateVariationMobileDisplay(variations);
});

// Cập nhật hiển thị các variation trên mobile
function updateVariationMobileDisplay(variations) {
    // Lưu trữ các màu sắc, kích thước, kiểu còn hàng
    const enabledColors = new Set();
    const enabledSizesByColor = {}; // Lưu trữ kích thước hợp lệ theo màu sắc
    const enabledSizes = new Set(); // Lưu trữ các size có remainQuantity > 0
    const enabledTypes = new Set();

    // Duyệt qua variations để xác định màu và kích thước còn hàng
    variations.forEach(variation => {
        if (variation.remainQuantity > 0) {
            enabledColors.add(variation.color); // Thêm màu vào Set nếu còn hàng

            // Kiểm tra và thêm kích thước vào danh sách của màu sắc tương ứng
            if (!enabledSizesByColor[variation.color]) {
                enabledSizesByColor[variation.color] = new Set();
            }
            enabledSizesByColor[variation.color].add(variation.size);

            enabledSizes.add(variation.size); // Thêm kích thước có sẵn vào Set
            if (variation.type) {
                enabledTypes.add(variation.type);
            }
        }
    });

    // Cập nhật trạng thái của tất cả các button màu sắc và kích thước
    variations.forEach(variation => {
        const colorElement = document.getElementById(`color-${variation.color}`);
        const sizeElement = document.getElementById(`size-${variation.size}`);

        // Nếu màu sắc này có tồn tại trong enabledColors
        if (enabledColors.has(variation.color)) {
            if (colorElement) colorElement.classList.remove('disabled'); // Bỏ disabled cho màu
        } else {
            if (colorElement) colorElement.classList.add('disabled'); // Thêm disabled cho màu
        }

        // Nếu kích thước này có tồn tại trong enabledSizes
        if (enabledSizes.has(variation.size)) {
            if (sizeElement) sizeElement.classList.remove('disabled'); // Bỏ disabled cho kích thước
        } else {
            if (sizeElement) sizeElement.classList.add('disabled'); // Thêm disabled cho kích thước
        }
    });

    // Cập nhật trạng thái cho type trên mobile nếu có
    const allTypeElements = document.querySelectorAll('.type-button-mobile');
    if (allTypeElements && allTypeElements.length > 0) {
        allTypeElements.forEach(typeElement => {
            const typeVal = typeElement.innerText;
            if (enabledTypes.has(typeVal)) {
                typeElement.classList.remove('disabled');
            } else {
                typeElement.classList.add('disabled');
            }
        });
    }
}

// Xử lý khi click vào kích thước trên mobile
function onSizeClickMobile(size) {
    // Ẩn hoặc vô hiệu hóa các button màu sắc không thuộc kích thước đã chọn
    const allColorElements = document.querySelectorAll('[id^="color-"]');
    allColorElements.forEach(colorElement => {
        const color = colorElement.id.replace('color-', '');
        
        // Lọc các variation có size đã chọn và màu phù hợp
        let matchingVariations = variations.filter(v => v.size === size && v.color === color);
        if (hasTypeOptions() && selectedTypeMobile != null) {
            matchingVariations = matchingVariations.filter(v => v.type === selectedTypeMobile);
        }
        
        if (matchingVariations.length === 0 || matchingVariations[0].remainQuantity <= 0) {
            colorElement.classList.add('disabled'); // Nếu không có variation hợp lệ thì vô hiệu hóa màu
        } else {
            colorElement.classList.remove('disabled'); // Hiển thị màu nếu có variation hợp lệ
        }
    });

    // Cập nhật khả dụng cho type theo size đã chọn và (nếu có) màu đã chọn trên mobile
    const allTypeElements = document.querySelectorAll('.type-button-mobile');
    if (allTypeElements && allTypeElements.length > 0) {
        allTypeElements.forEach(typeElement => {
            const typeVal = typeElement.innerText;
            let matching = variations.filter(v => v.size === size);
            if (selectedColorMobile) matching = matching.filter(v => v.color === selectedColorMobile);
            const hasStock = matching.some(v => v.type === typeVal && v.remainQuantity > 0);
            if (hasStock) {
                typeElement.classList.remove('disabled');
            } else {
                typeElement.classList.add('disabled');
                typeElement.classList.remove('active');
                if (selectedTypeMobile === typeVal) selectedTypeMobile = null;
            }
        });
    }
}

// Xử lý khi click vào màu trên mobile
function onColorClickMobile(color) {
    // Ẩn hoặc vô hiệu hóa các button kích thước không thuộc màu đã chọn
    const allSizeElements = document.querySelectorAll('[id^="size-"]');
    allSizeElements.forEach(sizeElement => {
        const size = sizeElement.id.replace('size-', '');
        let matchingVariations = variations.filter(v => v.size === size && v.color === color);
        if (hasTypeOptions() && selectedTypeMobile != null) {
            matchingVariations = matchingVariations.filter(v => v.type === selectedTypeMobile);
        }
        
        if (matchingVariations.length === 0 || matchingVariations[0].remainQuantity <= 0) {
            sizeElement.classList.add('disabled'); // Nếu không có variation hợp lệ thì vô hiệu hóa kích thước
        } else {
            sizeElement.classList.remove('disabled'); // Hiển thị kích thước nếu có variation hợp lệ
        }
    });

    // Cập nhật khả dụng cho type theo màu đã chọn và (nếu có) size đã chọn trên mobile
    const allTypeElements = document.querySelectorAll('.type-button-mobile');
    if (allTypeElements && allTypeElements.length > 0) {
        allTypeElements.forEach(typeElement => {
            const typeVal = typeElement.innerText;
            let matching = variations.filter(v => v.color === color);
            if (selectedSizeMobile) matching = matching.filter(v => v.size === selectedSizeMobile);
            const hasStock = matching.some(v => v.type === typeVal && v.remainQuantity > 0);
            if (hasStock) {
                typeElement.classList.remove('disabled');
            } else {
                typeElement.classList.add('disabled');
                typeElement.classList.remove('active');
                if (selectedTypeMobile === typeVal) selectedTypeMobile = null;
            }
        });
    }
}

function addToCartMobile() {
    submitToCart(selectedColorMobile, selectedSizeMobile, selectedTypeMobile, requireSelectionsMobile, false);
}

function buyNowMobile() {
    submitToCart(selectedColorMobile, selectedSizeMobile, selectedTypeMobile, requireSelectionsMobile, true);
}

// ========================================== Common Thread =================================================

function showPopup(type) {
    if (type === 'success') {
        document.getElementById("addToCardSuccess").style.display = "flex";
    } else {
        document.getElementById("addToCardFail").style.display = "flex";
    }
}

function showWarningPopup() {
    document.getElementById("showWarningPopup").style.display = "flex";
}

function showOutStockPopup() {
    document.getElementById("showOutStockPopup").style.display = "flex";
}

// Hàm đóng popup
function closePopup(popupId) {
    reloadPage();
    document.getElementById(popupId).style.display = "none";
}

function reloadPage() {
    location.reload();
}

window.onload = function() {
    updateVariationDisplay(variations);
    updateVariationMobileDisplay(variations);
};