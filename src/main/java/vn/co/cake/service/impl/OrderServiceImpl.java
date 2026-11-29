package vn.co.cake.service.impl;

import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import vn.co.cake.common.DateConst;
import vn.co.cake.constants.OrderConstants;
import vn.co.cake.entity.Account;
import vn.co.cake.entity.District;
import vn.co.cake.entity.Order;
import vn.co.cake.entity.OrderItem;
import vn.co.cake.entity.OrderSequence;
import vn.co.cake.entity.Product;
import vn.co.cake.entity.Province;
import vn.co.cake.entity.Variation;
import vn.co.cake.entity.Voucher;
import vn.co.cake.entity.Ward;
import vn.co.cake.enums.OrderStatus;
import vn.co.cake.exception.CommonServletException;
import vn.co.cake.exception.PriceChangedException;
import vn.co.cake.payment.support.CheckoutQuote;
import vn.co.cake.payment.repository.InventoryReservationRepository;
import vn.co.cake.repository.AccountRepository;
import vn.co.cake.repository.CartRepository;
import vn.co.cake.repository.DistrictRepository;
import vn.co.cake.repository.OrderItemRepository;
import vn.co.cake.repository.OrderRepository;
import vn.co.cake.repository.OrderSequenceRepository;
import vn.co.cake.repository.ProductRepository;
import vn.co.cake.repository.ProvinceRepository;
import vn.co.cake.repository.VariationRepository;
import vn.co.cake.repository.VoucherRepository;
import vn.co.cake.repository.WardRepository;
import vn.co.cake.request.OrderDetailRequest;
import vn.co.cake.request.SearchRequest;
import vn.co.cake.service.OrderService;
import vn.co.cake.utils.DateUtil;
import vn.co.cake.utils.OrderPricingUtil;
import vn.co.cake.utils.StringUtil;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@Transactional(rollbackFor = Exception.class)
public class OrderServiceImpl implements OrderService {
    private final OrderRepository orderRepository;
    private final AccountRepository accountRepository;
    private final CartRepository cartRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderSequenceRepository orderSequenceRepository;
    private final ProductRepository productRepository;
    private final ProvinceRepository provinceRepository;
    private final DistrictRepository districtRepository;
    private final WardRepository wardRepository;
    private final VoucherRepository voucherRepository;
    private final VariationRepository variationRepository;
    private final InventoryReservationRepository inventoryReservationRepository;

    public OrderServiceImpl(OrderRepository orderRepository,
                            AccountRepository accountRepository,
                            CartRepository cartRepository,
                            OrderItemRepository orderItemRepository,
                            OrderSequenceRepository orderSequenceRepository,
                            ProductRepository productRepository,
                            ProvinceRepository provinceRepository,
                            DistrictRepository districtRepository,
                            WardRepository wardRepository,
                            VoucherRepository voucherRepository,
                            VariationRepository variationRepository,
                            InventoryReservationRepository inventoryReservationRepository) {
        this.orderRepository = orderRepository;
        this.accountRepository = accountRepository;
        this.cartRepository = cartRepository;
        this.orderItemRepository = orderItemRepository;
        this.orderSequenceRepository = orderSequenceRepository;
        this.productRepository = productRepository;
        this.provinceRepository = provinceRepository;
        this.districtRepository = districtRepository;
        this.wardRepository = wardRepository;
        this.voucherRepository = voucherRepository;
        this.variationRepository = variationRepository;
        this.inventoryReservationRepository = inventoryReservationRepository;
    }
    @Override
    public Page<Order> findAllByCondition(SearchRequest searchForm, Pageable pageable) {
        return orderRepository.findAllByCondition(searchForm, pageable);
    }

    @Override
    public Page<Order> findAllSyncFailOrders(SearchRequest searchRequest, Pageable pageable) {
        return orderRepository.findAllSyncFailOrders(searchRequest, pageable);
    }
    
    @Override
    public String generateOrderCode() {
        return this.getCodeMaxOrder();
    }

    @Override
    public BigDecimal calculateGrandTotal(List<vn.co.cake.dto.OrderItem> newOrderItems) {
        BigDecimal totalPriceOrder = calculateItemsSubtotal(newOrderItems);
        Voucher shippingFee = voucherRepository.findFirstByCodeAndDeletedIsFalse(OrderConstants.VOUCHER_SHIPPING_FEE);
        long merchandise = CheckoutQuote.of(totalPriceOrder, null, 0).getMerchandise();
        int fee = 0;
        if (shippingFee != null && merchandise < OrderConstants.FREE_SHIPPING_THRESHOLD) {
            fee = shippingFee.getShippingFee();
        }
        return BigDecimal.valueOf(CheckoutQuote.of(totalPriceOrder, null, fee).getPayable());
    }

    @Override
    public BigDecimal calculateItemsSubtotal(List<vn.co.cake.dto.OrderItem> orderItems) {
        return getTotalPriceOrder(orderItems, 0L);
    }

    @Override
    public Order create(Long accountId, List<vn.co.cake.dto.OrderItem> newOrderItems, OrderDetailRequest request) throws CommonServletException {
        Account account = accountRepository.findByIdAndDeletedFalse(accountId);
        if (Objects.isNull(account)) {
            throw new CommonServletException("please login before order");
        }

        if (CollectionUtils.isEmpty(newOrderItems)) {
            throw new CommonServletException("Order failed!");
        }

        List<vn.co.cake.dto.OrderItem> itemOrders = newOrderItems.stream().filter(orderItem -> orderItem.getQuantity() > 0).collect(Collectors.toList());
        List<String> variationIds = itemOrders.stream().map(vn.co.cake.dto.OrderItem::getVariationId).collect(Collectors.toList());

        List<Variation> variations = variationRepository.findAllByVariationIdIn(variationIds);
        Map<String, Variation> variationMap = variations.stream().collect(Collectors.toMap(Variation::getVariationId, variation -> variation));
        if (CollectionUtils.isEmpty(itemOrders)) {
            throw new CommonServletException("Order failed!");
        }

        Order order = new Order();
        order.setCode(this.getCodeMaxOrder());
        return persistNewOrder(accountId, newOrderItems, request, order, account, itemOrders, variationMap);
    }

    @Override
    public Order createWithOrderCode(Long accountId, List<vn.co.cake.dto.OrderItem> newOrderItems,
                                     OrderDetailRequest request, String orderCode) throws CommonServletException {
        Account account = accountRepository.findByIdAndDeletedFalse(accountId);
        if (Objects.isNull(account)) {
            throw new CommonServletException("please login before order");
        }
        if (CollectionUtils.isEmpty(newOrderItems)) {
            throw new CommonServletException("Order failed!");
        }
        List<vn.co.cake.dto.OrderItem> itemOrders = newOrderItems.stream()
                .filter(orderItem -> orderItem.getQuantity() > 0).collect(Collectors.toList());
        List<String> variationIds = itemOrders.stream().map(vn.co.cake.dto.OrderItem::getVariationId).collect(Collectors.toList());
        List<Variation> variations = variationRepository.findAllByVariationIdIn(variationIds);
        Map<String, Variation> variationMap = variations.stream()
                .collect(Collectors.toMap(Variation::getVariationId, variation -> variation));
        if (CollectionUtils.isEmpty(itemOrders)) {
            throw new CommonServletException("Order failed!");
        }
        Order order = new Order();
        order.setCode(orderCode);
        return persistNewOrder(accountId, newOrderItems, request, order, account, itemOrders, variationMap);
    }

    private Order persistNewOrder(Long accountId, List<vn.co.cake.dto.OrderItem> newOrderItems, OrderDetailRequest request,
                                  Order order, Account account, List<vn.co.cake.dto.OrderItem> itemOrders,
                                  Map<String, Variation> variationMap) throws CommonServletException {
        // 1) Kiểm tra hợp lệ + tồn kho TRƯỚC khi ghi bất kỳ dòng nào: lỗi nghiệp vụ không để lại đơn rỗng.
        Date now = new Date();
        List<OrderItem> orderItems = new ArrayList<>();
        for (vn.co.cake.dto.OrderItem cartItemRequest : itemOrders) {
            Variation variation = variationMap.get(cartItemRequest.getVariationId());
            if (Objects.isNull(variation)) {
                throw new CommonServletException("Sản phẩm order không tồn tại!");
            }

            long remain = variation.getRemainQuantity() != null ? variation.getRemainQuantity() : 0L;
            long reserved = inventoryReservationRepository.sumActiveQuantityExcludingOrder(
                    variation.getId(), 0L, now);
            if (remain - reserved < cartItemRequest.getQuantity()) {
                throw new CommonServletException(String.format("Sản phẩm [%s] đã bán hết! Vui lòng xóa khỏi giỏ hàng và thử lại", variation.getName()));
            }

            Product product = productRepository.findFirstByProductPancakeIdAndDeletedIsFalse(variation.getPancakeProductId());
            if (Objects.isNull(product)) {
                throw new CommonServletException("Sản phẩm không tồn tại trong hệ thống!");
            }

            OrderItem orderItem = new OrderItem();
            orderItem.setVariation(variation);
            orderItem.setPrice(OrderPricingUtil.resolveListUnitPrice(product, variation));
            orderItem.setFinalPrice(OrderPricingUtil.resolveSellingUnitPrice(product, variation));
            orderItem.setDiscountPrice(OrderPricingUtil.resolveUnitDiscount(product, variation));
            orderItem.setQuantity(cartItemRequest.getQuantity());
            orderItem.setOption(cartItemRequest.getOption());
            orderItems.add(orderItem);
        }

        // 2) Ghi đơn + items. Tiền hàng là tổng giá bán; voucher và ship nằm riêng.
        CheckoutQuote quote = CheckoutQuote.of(calculateItemsSubtotal(itemOrders), voucherPercent(request), shippingFeeAmount());
        if (request.getMerchandise() != null && request.getMerchandise() != quote.getMerchandise()) {
            throw new PriceChangedException();
        }
        order.setAccount(account);
        order.setPaymentMethod(request.getPaymentMethod());
        order.setStatus(OrderStatus.NEW.getValue());
        order.setShippingAddress(this.getAddressShipping(request));
        order.setTotalAmount(BigDecimal.valueOf(quote.getMerchandise()));
        order.setVoucherDiscount(BigDecimal.valueOf(quote.getVoucherDiscount()));
        order.setShippingFee(BigDecimal.valueOf(quote.getShippingFee()));

        order.setFullName(request.getFullName());
        order.setEmail(request.getEmail());
        order.setNote(request.getNote());
        order.setPhone(request.getPhone());
        order.setVoucher(request.getVoucher());
        orderRepository.save(order);

        for (OrderItem orderItem : orderItems) {
            orderItem.setOrder(order);
        }
        orderItemRepository.saveAll(orderItems);
        order.setOrderItems(orderItems);

        return order;
    }

    @Override
    public Order detail(String code) {
        Order order = orderRepository.findFirstByCode(code);
        if (order != null) {
            // Tải orderItems trong session (tránh LazyInitializationException khi build OrderDetailResponse ở controller).
            order.getOrderItems().size();
        }
        return order;
    }

    @Override
    public Order detail(Long accountId) {
        Order order = orderRepository.findFirstByAccountIdOrderByCreatedDesc(accountId);
        if (order != null) {
            order.getOrderItems().size();
        }
        return order;
    }

    @Override
    public void delete(String code) throws CommonServletException {
        Order order = orderRepository.findFirstByCode(code);
        if (Objects.isNull(order)) {
            throw new CommonServletException("Order not found with code: " + code);
        }
        order.setDeleted(true);
        orderRepository.save(order);
    }

    private Integer voucherPercent(OrderDetailRequest request) {
        if (request == null || StringUtils.isBlank(request.getVoucher())) {
            return null;
        }
        Voucher voucher = voucherRepository.findFirstByCodeAndDeletedIsFalse(request.getVoucher().trim());
        return voucher == null ? null : voucher.getDiscountPercent();
    }

    private Integer shippingFeeAmount() {
        Voucher shippingFee = voucherRepository.findFirstByCodeAndDeletedIsFalse(OrderConstants.VOUCHER_SHIPPING_FEE);
        return shippingFee == null ? null : shippingFee.getShippingFee();
    }

    private BigDecimal getTotalPriceOrder(List<vn.co.cake.dto.OrderItem> orderItems, long discountPrice) {
        if (CollectionUtils.isEmpty(orderItems)) {
            return BigDecimal.ZERO;
        }
        List<String> variationIds = orderItems.stream()
                .map(vn.co.cake.dto.OrderItem::getVariationId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        if (CollectionUtils.isEmpty(variationIds)) {
            return BigDecimal.ZERO;
        }
        Map<String, Variation> variationMap = variationRepository.findAllByVariationIdIn(variationIds).stream()
                .collect(Collectors.toMap(Variation::getVariationId, v -> v, (a, b) -> a));

        long sum = 0;
        for (vn.co.cake.dto.OrderItem cartItem : orderItems) {
            if (cartItem.getQuantity() <= 0) {
                continue;
            }
            Variation variation = variationMap.get(cartItem.getVariationId());
            if (variation == null) {
                continue;
            }
            Product product = productRepository.findFirstByProductPancakeIdAndDeletedIsFalse(variation.getPancakeProductId());
            BigDecimal unitPrice = OrderPricingUtil.resolveSellingUnitPrice(product, variation);
            sum += unitPrice.multiply(BigDecimal.valueOf(cartItem.getQuantity()))
                    .setScale(0, RoundingMode.HALF_UP).longValue();
        }
        sum -= discountPrice;
        return BigDecimal.valueOf(Math.max(sum, 0));
    }

    private String getCodeMaxOrder() {
        // Phải nằm trong transaction đang mở; khóa được giữ tới khi commit/rollback.
        orderSequenceRepository.lockForCodeGeneration();
        int maxOrder = 1;
        String dateOrder = DateUtil.dateToString(DateUtil.now(), DateConst.YYMMDD);
        OrderSequence orderSequence = orderSequenceRepository.findFirstByDate(dateOrder);
        if (Objects.isNull(orderSequence)) {
            orderSequence = new OrderSequence();
            orderSequence.setMaxOrder(maxOrder);
            orderSequence.setDate(dateOrder);
            orderSequenceRepository.save(orderSequence);
        } else {
            maxOrder = orderSequence.getMaxOrder() + 1;
            orderSequence.setMaxOrder(maxOrder);
            orderSequenceRepository.save(orderSequence);

        }
        BigDecimal bigDecimal = new BigDecimal(maxOrder);
        String leadingZeros = StringUtil.formatWithLeadingZeros(bigDecimal);
        return dateOrder + leadingZeros;
    }
    
    private String getAddressShipping(OrderDetailRequest request) {
        Province province = provinceRepository.findFirstByCode(request.getProvince());
        District district = districtRepository.findFirstByCode(request.getDistrict());
        Ward ward = wardRepository.findFirstByCode(request.getWard());
        
        StringBuilder builder = new StringBuilder();
        if (StringUtils.isNotEmpty(request.getAddress())) {
            builder.append(request.getAddress()).append(StringUtils.SPACE);
        }
        if (Objects.nonNull(ward)) {
            builder.append(ward.getPathWithType());
        } else {
            if (Objects.nonNull(district)) {
                builder.append(district.getPathWithType());
            } else if (Objects.nonNull(province)) {
                builder.append(province.getNameWithType());
            }
        }

        return builder.toString();
    }
}
