// Giỏ hàng: server (DB) là nguồn sự thật. Mọi thao tác gọi /api/cart rồi render lại theo phản hồi.
const MAX_QUANTITY = 30;

const cartInfo = document.getElementById('cart-info');
const totalBill = document.getElementById('total-bill');
const totalBillTemp = document.getElementById('total-bill-temp');

let cart = { items: JSON.parse(document.getElementById('orderItems-default').value || '[]') };

// Mỗi dòng gửi tuần tự (hàng đợi) để request cũ không thể đến sau request mới và ghi đè.
let requestQueue = Promise.resolve();

function formatMoney(value) {
    return Math.round(Number(value)).toLocaleString('en-US') + 'VND';
}

function lineKey(item) {
    return item.variationId;
}

function apiCall(method, path, body) {
    const run = () => fetch('/api/cart' + path, {
        method: method,
        headers: { 'Content-Type': 'application/json' },
        credentials: 'same-origin',
        body: body === undefined ? undefined : JSON.stringify(body)
    }).then(response => response.json().catch(() => ({})).then(data => {
        if (!response.ok) {
            throw new Error(data.message || 'Cập nhật giỏ hàng thất bại!');
        }
        return data;
    }));
    const result = requestQueue.then(run, run);
    requestQueue = result.catch(() => {});
    return result;
}

function applyCart(data) {
    cart = data;
    renderCart();
    if (typeof updateHeaderBagCount === 'function') {
        updateHeaderBagCount(data.totalQuantity);
    }
}

function reloadCart() {
    return apiCall('GET', '').then(applyCart).catch(() => {});
}

function changeQuantity(item, quantity) {
    apiCall('PUT', '/items/' + encodeURIComponent(item.variationId), { quantity: quantity })
        .then(data => {
            applyCart(data);
            showNotification('success', 'Cập nhật giỏ hàng thành công!');
        })
        .catch(error => {
            showNotification('error', error.message);
            reloadCart();
        });
}

function removeItem(item) {
    apiCall('DELETE', '/items/' + encodeURIComponent(item.variationId))
        .then(applyCart)
        .catch(error => {
            showNotification('error', error.message);
            reloadCart();
        });
}

function showEmptyCart() {
    document.getElementById('cart-empty').style.display = 'block';
    document.getElementById('cart-checkout').style.display = 'none';
    cartInfo.innerHTML = '';
}

function hideEmptyCart() {
    document.getElementById('cart-empty').style.display = 'none';
    document.getElementById('cart-checkout').style.display = '';
}

function updateTotals() {
    const total = cart.items.reduce((sum, item) => sum + item.quantity * item.price, 0);
    totalBillTemp.textContent = formatMoney(total);
    totalBill.textContent = formatMoney(total);
}

function renderCart() {
    cartInfo.innerHTML = '';
    if (!cart.items || cart.items.length === 0) {
        showEmptyCart();
        return;
    }
    hideEmptyCart();

    const wrapper = document.createElement('div');
    wrapper.classList.add('cart-info');
    const table = document.createElement('table');
    const body = document.createElement('tbody');
    wrapper.appendChild(table);
    table.appendChild(body);

    cart.items.forEach(item => {
        const key = lineKey(item);
        const row = document.createElement('tr');
        row.innerHTML = `
            <td>
              <label class="custom-control custom-checkbox">
                <input class="custom-control-input" type="checkbox" checked disabled>
                <span class="custom-control-indicator"></span>
              </label>
            </td>
            <td>
              <div class="cart-pro">
                <div class="cart-thumb"><img alt="product"></div>
                <div class="cart-content">
                  <h2 class="cart-title"></h2>
                  <p class="cart-text"></p>
                  <p class="cart-text"></p>
                </div>
              </div>
            </td>
            <td>
              <div class="input-group">
                <button type="button" class="btn btn-number btn-minus">
                  <img class="svg" src="/images/common/icon-minus.svg" alt="minus">
                </button>
                <input type="text" class="form-control input-number" min="1" max="${MAX_QUANTITY}">
                <button type="button" class="btn btn-number btn-plus">
                  <img class="svg" src="/images/common/icon-plus.svg" alt="plus">
                </button>
              </div>
              <ul class="cart-price"></ul>
            </td>
            <td><p class="cart-color"></p></td>
            <td>
              <div class="cart-btn">
                <button type="button" class="btn btn-outline-secondary delete-btn">Xóa Sản Phẩm</button>
              </div>
            </td>`;
        // Dữ liệu sản phẩm gán bằng textContent/thuộc tính (không chèn HTML thô từ server).
        row.querySelector('.cart-thumb img').src = item.image || '';
        row.querySelector('.cart-title').textContent = item.name || '';
        row.querySelector('.cart-color').textContent = item.option ? '[Option: ' + item.option + ']' : '';
        const priceBox = row.querySelector('.cart-price');
        const list = Number(item.listPrice);
        const unit = Number(item.price);
        const qty = Number(item.quantity) || 0;
        const hasDiscount = list > 0 && unit > 0 && unit < list;
        if (hasDiscount) {
            const listPrice = document.createElement('li');
            listPrice.className = 'cart-list-price';
            listPrice.textContent = formatMoney(list * qty);
            priceBox.appendChild(listPrice);
        }
        const saleRow = document.createElement('li');
        saleRow.className = 'cart-sale-row';
        const salePrice = document.createElement('span');
        salePrice.className = hasDiscount ? 'cart-sale-price' : 'cart-sale-price is-regular';
        salePrice.textContent = formatMoney(unit * qty);
        saleRow.appendChild(salePrice);
        if (hasDiscount) {
            const percent = Math.round((list - unit) * 100 / list);
            if (percent > 0) {
                const badge = document.createElement('span');
                badge.className = 'cart-discount-badge';
                badge.textContent = '-' + percent + '%';
                saleRow.appendChild(badge);
            }
        }
        priceBox.appendChild(saleRow);

        const minus = row.querySelector('.btn-minus');
        const plus = row.querySelector('.btn-plus');
        const input = row.querySelector('.input-number');
        input.name = item.option || '';
        input.value = item.quantity;
        minus.disabled = item.quantity <= 1;
        plus.disabled = item.quantity >= MAX_QUANTITY;

        minus.addEventListener('click', () => changeQuantity(item, item.quantity - 1));
        plus.addEventListener('click', () => changeQuantity(item, item.quantity + 1));
        input.addEventListener('change', () => {
            let quantity = parseInt(input.value, 10);
            if (isNaN(quantity) || quantity < 1) {
                quantity = 1;
            }
            changeQuantity(item, Math.min(quantity, MAX_QUANTITY));
        });
        row.querySelector('.delete-btn').addEventListener('click', () => removeItem(item));
        body.appendChild(row);
    });

    cartInfo.appendChild(wrapper);
    updateTotals();
}

function handleOrderClick() {
    const hasActiveProvinces = document.getElementById('hasActiveProvinces')?.value === 'true';
    if (!hasActiveProvinces) {
        showPopup('orderDisabled');
        return;
    }
    // Giỏ đã nằm trên server; trang thanh toán tự đọc giỏ (chưa đăng nhập sẽ được chuyển sang đăng nhập).
    window.location.href = '/payment-detail';
}

function showPopup(type) {
    if (type === 'orderDisabled') {
        document.getElementById('orderDisabledPopup').style.display = 'flex';
    } else {
        document.getElementById('removeToCardFail').style.display = 'flex';
    }
}

function closePopup(popupId) {
    document.getElementById(popupId).style.display = 'none';
}

function showNotification(type, message) {
    const notification = document.getElementById('notification');
    document.getElementById('notification-message').textContent = message;
    notification.className = `notification ${type} show`;
    setTimeout(() => {
        notification.className = 'notification';
    }, 2000);
}

renderCart();
