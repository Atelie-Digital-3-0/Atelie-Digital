package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.accounts.model.Account;
import br.com.ateliedigital.accounts.repository.AccountRepository;
import br.com.ateliedigital.exceptions.ResourceNotFoundException;
import br.com.ateliedigital.orders.entities.Order;
import br.com.ateliedigital.orders.repositories.OrderRepository;
import br.com.ateliedigital.orders.repositories.PaymentRepository;
import br.com.ateliedigital.store.service.StoreOwnership;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;
import java.util.UUID;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Comparator;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.stream.Collectors;

@Transactional(readOnly = true)
public class OrderReadServiceImpl implements OrderReadService {
    private final OrderRepository orders;
    private final StoreOwnership ownership;
    private final AccountRepository accounts;
    private final PaymentRepository payments;
    @Autowired
    public OrderReadServiceImpl(OrderRepository orders, StoreOwnership ownership, AccountRepository accounts, PaymentRepository payments) {
        this.orders = orders;
        this.ownership = ownership;
        this.accounts = accounts;
        this.payments = payments;
    }
    public OrderReadServiceImpl(OrderRepository orders, StoreOwnership ownership, AccountRepository accounts) {
        this(orders, ownership, accounts, null);
    }
    @Override public Page<View> customerOrders(UUID customerId, Pageable pageable) {
        validate(pageable);
        String customerName = accounts.findById(customerId).map(OrderReadServiceImpl::name).orElse(null);
        var page = orders.findByCheckoutCustomerId(customerId, pageable);
        var paymentMap = paymentsFor(page.getContent());
        return page.map(order -> view(order, customerName, paymentMap.get(order.checkout().id())));
    }
    @Override public Page<View> sellerOrders(UUID sellerId, Pageable pageable) {
        return sellerOrders(sellerId, null, pageable);
    }
    @Override public Page<View> sellerOrders(UUID sellerId, br.com.ateliedigital.orders.enums.OrderStatus status, Pageable pageable) {
        validate(pageable);
        UUID storeId = ownership.ownedStoreId(sellerId);
        var page = status == null ? orders.findByStoreId(storeId, pageable)
                : orders.findByStoreIdAndStatus(storeId, status, pageable);
        var customerIds = page.getContent().stream().map(order -> order.checkout().customerId()).distinct().toList();
        Map<UUID, String> names = accounts.findAllById(customerIds).stream()
                .collect(Collectors.toMap(Account::getId, OrderReadServiceImpl::name));
        var paymentMap = paymentsFor(page.getContent());
        return page.map(order -> view(order, names.get(order.checkout().customerId()), paymentMap.get(order.checkout().id())));
    }
    @Override public View customerOrder(UUID customerId, UUID orderId) {
        var order = orders.findByIdAndCheckoutCustomerId(orderId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return view(order, accounts.findById(customerId).map(OrderReadServiceImpl::name).orElse(null), latestPayment(order.checkout().id()));
    }
    @Override public View sellerOrder(UUID sellerId, UUID orderId) {
        var order = orders.findByIdAndStoreId(orderId, ownership.ownedStoreId(sellerId))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return view(order, accounts.findById(order.checkout().customerId()).map(OrderReadServiceImpl::name).orElse(null), latestPayment(order.checkout().id()));
    }
    @Override public DeliveryAddress sellerDeliveryAddress(UUID sellerId, UUID orderId) {
        var order = orders.findByIdAndStoreId(orderId, ownership.ownedStoreId(sellerId))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return new tools.jackson.databind.ObjectMapper().readValue(order.deliveryAddressSnapshot(), DeliveryAddress.class);
    }
    @Override public ShippingAddresses customerAddresses(UUID customerId, UUID orderId) {
        var order = orders.findByIdAndCheckoutCustomerId(orderId, customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return addresses(order);
    }
    @Override public ShippingAddresses sellerAddresses(UUID sellerId, UUID orderId) {
        var order = orders.findByIdAndStoreId(orderId, ownership.ownedStoreId(sellerId))
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return addresses(order);
    }
    private static void validate(Pageable pageable) {
        if (pageable == null || pageable.getPageSize() < 1 || pageable.getPageSize() > 100)
            throw new IllegalArgumentException("Invalid page size");
    }
    private View view(Order order, String customerName, br.com.ateliedigital.orders.entities.Payment payment) {
        var fee = feeFor(order, payment);
        return new View(order.id(), order.checkout().id(), order.storeId(), order.status(), order.productsAmount(),
                order.shippingAmount(), order.totalAmount(), order.commissionAmount(), fee.amount(), fee.estimated(), customerName);
    }
    private record Fee(long amount, boolean estimated) {}
    private Fee feeFor(Order order, br.com.ateliedigital.orders.entities.Payment payment) {
        if (payment == null) return new Fee(0, true);
        long checkoutProducts = order.checkout().productsAmount();
        long checkoutFee = payment.actualFee() == null ? payment.expectedFee() : payment.actualFee();
        long allocated = checkoutProducts <= 0 ? 0 : BigDecimal.valueOf(checkoutFee)
                .multiply(BigDecimal.valueOf(order.productsAmount()))
                .divide(BigDecimal.valueOf(checkoutProducts), 0, RoundingMode.DOWN).longValueExact();
        return new Fee(allocated, payment.actualFee() == null);
    }
    private br.com.ateliedigital.orders.entities.Payment latestPayment(UUID checkoutId) {
        if (payments == null) return null;
        return payments.findByCheckoutId(checkoutId).stream()
                .max(Comparator.comparingInt(br.com.ateliedigital.orders.entities.Payment::attemptNumber)).orElse(null);
    }
    private Map<UUID, br.com.ateliedigital.orders.entities.Payment> paymentsFor(List<Order> pageOrders) {
        if (payments == null || pageOrders.isEmpty()) return Map.of();
        var checkoutIds = pageOrders.stream().map(order -> order.checkout().id()).distinct().toList();
        return payments.findByCheckoutIdIn(checkoutIds).stream().collect(Collectors.groupingBy(
                payment -> payment.checkout().id(), Collectors.collectingAndThen(
                        Collectors.maxBy(Comparator.comparingInt(br.com.ateliedigital.orders.entities.Payment::attemptNumber)),
                        optional -> optional.orElseThrow())));
    }
    private static ShippingAddresses addresses(Order order) {
        var mapper = new tools.jackson.databind.ObjectMapper();
        try {
            return new ShippingAddresses(mapper.readValue(order.originSnapshot(), DeliveryAddress.class),
                    mapper.readValue(order.deliveryAddressSnapshot(), DeliveryAddress.class));
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid address snapshot", ex);
        }
    }
    private static String name(Account account) {
        return (account.getFirstName() + " " + account.getLastName()).trim();
    }
}
