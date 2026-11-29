package vn.co.cake.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.co.cake.dto.OrderItem;
import vn.co.cake.entity.Account;
import vn.co.cake.entity.Cart;
import vn.co.cake.entity.CartItem;
import vn.co.cake.entity.Product;
import vn.co.cake.entity.Variation;
import vn.co.cake.exception.CommonServletException;
import vn.co.cake.repository.AccountRepository;
import vn.co.cake.repository.CartItemRepository;
import vn.co.cake.repository.CartRepository;
import vn.co.cake.repository.ProductRepository;
import vn.co.cake.repository.VariationRepository;
import vn.co.cake.service.CartOwner;
import vn.co.cake.service.CartService;
import vn.co.cake.utils.OrderPricingUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@Transactional(readOnly = true)
public class CartServiceImpl implements CartService {

    static final int MAX_QUANTITY = 30;

    private static final String MSG_PRODUCT_INVALID = "Sản phẩm không còn tồn tại hoặc đã ngừng bán";

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final AccountRepository accountRepository;
    private final ProductRepository productRepository;
    private final VariationRepository variationRepository;

    public CartServiceImpl(CartRepository cartRepository,
                           CartItemRepository cartItemRepository,
                           AccountRepository accountRepository,
                           ProductRepository productRepository,
                           VariationRepository variationRepository) {
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.accountRepository = accountRepository;
        this.productRepository = productRepository;
        this.variationRepository = variationRepository;
    }

    @Override
    public List<OrderItem> getItems(CartOwner owner) {
        Cart cart = findCart(owner);
        if (cart == null) {
            return Collections.emptyList();
        }
        return toOrderItems(cartItemRepository.findAllWithVariation(cart.getCartId()));
    }

    @Override
    public int countItems(CartOwner owner) {
        long total = owner.isAccount()
                ? cartItemRepository.sumQuantityByAccount(owner.getAccountId())
                : cartItemRepository.sumQuantityByGuest(owner.getGuestToken());
        return (int) Math.min(total, Integer.MAX_VALUE);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addItem(CartOwner owner, String variationId, int quantity) throws CommonServletException {
        if (quantity < 1) {
            throw new CommonServletException("Số lượng không hợp lệ");
        }
        Variation variation = requireSellableVariation(variationId);
        Cart cart = lockOrCreateCart(owner);
        CartItem line = cartItemRepository.findLine(cart.getCartId(), variation.getId());
        int current = line != null ? line.getQuantity() : 0;
        saveLine(cart, line, variation, current + quantity);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void setQuantity(CartOwner owner, String variationId, int quantity) throws CommonServletException {
        if (quantity <= 0) {
            removeItem(owner, variationId);
            return;
        }
        Variation variation = requireSellableVariation(variationId);
        Cart cart = lockOrCreateCart(owner);
        saveLine(cart, cartItemRepository.findLine(cart.getCartId(), variation.getId()), variation, quantity);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeItem(CartOwner owner, String variationId) throws CommonServletException {
        Variation variation = variationRepository.findFirstByVariationId(variationId);
        if (variation == null) {
            return;
        }
        cartRepository.lockOwner(owner.lockKey());
        Cart cart = findCart(owner);
        if (cart == null) {
            return;
        }
        CartItem line = cartItemRepository.findLine(cart.getCartId(), variation.getId());
        if (line != null) {
            cartItemRepository.delete(line);
            touch(cart);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void clearCart(Long accountId) {
        CartOwner owner = CartOwner.ofAccount(accountId);
        cartRepository.lockOwner(owner.lockKey());
        Cart cart = findCart(owner);
        if (cart != null) {
            cartItemRepository.deleteAllByCartId(cart.getCartId());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void mergeGuestIntoAccount(String guestToken, Long accountId) throws CommonServletException {
        if (StringUtils.isBlank(guestToken) || accountId == null) {
            return;
        }
        CartOwner account = CartOwner.ofAccount(accountId);
        CartOwner guest = CartOwner.ofGuest(guestToken);
        // Thứ tự khóa cố định (tài khoản trước, khách sau) để không deadlock.
        cartRepository.lockOwner(account.lockKey());
        cartRepository.lockOwner(guest.lockKey());

        Cart guestCart = cartRepository.findFirstByGuestToken(guestToken);
        if (guestCart == null) {
            return;
        }
        Cart accountCart = lockOrCreateCart(account);
        for (CartItem guestLine : cartItemRepository.findAllWithVariation(guestCart.getCartId())) {
            CartItem accountLine = cartItemRepository.findLine(accountCart.getCartId(), guestLine.getVariation().getId());
            if (accountLine != null) {
                accountLine.setQuantity(clamp(accountLine.getQuantity() + guestLine.getQuantity()));
                cartItemRepository.save(accountLine);
                cartItemRepository.delete(guestLine);
            } else {
                guestLine.setCart(accountCart);
                cartItemRepository.save(guestLine);
            }
        }
        cartItemRepository.flush();
        cartRepository.delete(guestCart);
        touch(accountCart);
        log.info("Merged guest cart into accountId={}", accountId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int purgeStaleGuestCarts(int days) {
        Date before = new Date(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days));
        cartRepository.deleteItemsOfStaleGuestCarts(before);
        return cartRepository.deleteStaleGuestCarts(before);
    }

    private Cart findCart(CartOwner owner) {
        return owner.isAccount()
                ? cartRepository.findFirstByAccountIdOrderByCartIdAsc(owner.getAccountId())
                : cartRepository.findFirstByGuestToken(owner.getGuestToken());
    }

    /** Khóa theo chủ giỏ rồi tìm hoặc tạo giỏ: hai request song song không thể tạo hai giỏ. */
    private Cart lockOrCreateCart(CartOwner owner) throws CommonServletException {
        cartRepository.lockOwner(owner.lockKey());
        Cart cart = findCart(owner);
        if (cart != null) {
            return cart;
        }
        cart = new Cart();
        if (owner.isAccount()) {
            Account account = accountRepository.findFirstByIdAndDeletedIsFalse(owner.getAccountId());
            if (account == null) {
                throw new CommonServletException("Tài khoản không tồn tại");
            }
            cart.setAccount(account);
        } else {
            cart.setGuestToken(owner.getGuestToken());
        }
        return cartRepository.save(cart);
    }

    private void saveLine(Cart cart, CartItem line, Variation variation, int quantity) {
        if (line == null) {
            line = new CartItem();
            line.setCart(cart);
            line.setVariation(variation);
        }
        line.setQuantity(clamp(quantity));
        cartItemRepository.save(line);
        touch(cart);
    }

    /** Cập nhật mốc hoạt động của giỏ (dùng để dọn giỏ khách quá hạn). */
    private void touch(Cart cart) {
        cart.setUpdated(new Date());
        cartRepository.save(cart);
    }

    private Variation requireSellableVariation(String variationId) throws CommonServletException {
        Variation variation = StringUtils.isBlank(variationId) ? null : variationRepository.findFirstByVariationId(variationId);
        if (variation == null || variation.isDeleted()
                || productRepository.findFirstByProductPancakeIdAndDeletedIsFalse(variation.getPancakeProductId()) == null) {
            throw new CommonServletException(MSG_PRODUCT_INVALID);
        }
        return variation;
    }

    private static int clamp(int quantity) {
        return Math.max(1, Math.min(quantity, MAX_QUANTITY));
    }

    /** Dựng dòng hiển thị/đặt hàng từ dữ liệu hiện tại; bỏ dòng có sản phẩm/variation đã xóa. */
    private List<OrderItem> toOrderItems(List<CartItem> lines) {
        Map<String, Product> productCache = new HashMap<>();
        List<OrderItem> result = new ArrayList<>();
        for (CartItem line : lines) {
            Variation variation = line.getVariation();
            if (variation.isDeleted()) {
                continue;
            }
            Product product = productCache.computeIfAbsent(variation.getPancakeProductId(),
                    productRepository::findFirstByProductPancakeIdAndDeletedIsFalse);
            if (product == null) {
                continue;
            }
            OrderItem item = new OrderItem();
            item.setId(product.getId());
            item.setVariationId(variation.getVariationId());
            item.setName(variation.getName());
            item.setQuantity(line.getQuantity());
            item.setPrice(OrderPricingUtil.resolveSellingUnitPrice(product, variation));
            item.setListPrice(OrderPricingUtil.resolveListUnitPrice(product, variation));
            item.setImage(StringUtils.isNotEmpty(product.getImage()) ? product.getImage() : variation.getImage());
            item.setOption(buildOption(variation));
            result.add(item);
        }
        return result;
    }

    /** Nhãn lựa chọn thống nhất: màu[/kiểu]/size. */
    private static String buildOption(Variation variation) {
        List<String> parts = new ArrayList<>();
        for (String part : new String[]{variation.getColor(), variation.getType(), variation.getSize()}) {
            if (StringUtils.isNotBlank(part)) {
                parts.add(part.trim());
            }
        }
        return String.join("/", parts);
    }
}
