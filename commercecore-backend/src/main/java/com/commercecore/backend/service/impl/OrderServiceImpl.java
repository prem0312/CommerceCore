package com.commercecore.backend.service.impl;

import com.commercecore.backend.dto.order.CheckoutRequest;
import com.commercecore.backend.dto.order.OrderResponse;
import com.commercecore.backend.entity.Address;
import com.commercecore.backend.entity.Cart;
import com.commercecore.backend.entity.CartItem;
import com.commercecore.backend.entity.Order;
import com.commercecore.backend.entity.OrderItem;
import com.commercecore.backend.entity.OrderStatus;
import com.commercecore.backend.entity.Payment;
import com.commercecore.backend.entity.Product;
import com.commercecore.backend.entity.User;
import com.commercecore.backend.exception.BadRequestException;
import com.commercecore.backend.exception.ResourceNotFoundException;
import com.commercecore.backend.mapper.OrderMapper;
import com.commercecore.backend.repository.AddressRepository;
import com.commercecore.backend.repository.CartRepository;
import com.commercecore.backend.repository.OrderRepository;
import com.commercecore.backend.repository.ProductRepository;
import com.commercecore.backend.repository.UserRepository;
import com.commercecore.backend.service.EmailService;
import com.commercecore.backend.service.OrderService;
import com.commercecore.backend.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;
import java.util.UUID;

/**
 * Business logic for the Order module: checkout (cart -> order, stock
 * deduction, mock payment, confirmation email, cart clearing), order
 * history/detail, customer-initiated cancellation, and admin status
 * transitions (with shipped/delivered emails).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final BigDecimal TAX_RATE = new BigDecimal("0.08");
    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("100.00");
    private static final BigDecimal FLAT_SHIPPING_FEE = new BigDecimal("9.99");
    private static final Map<OrderStatus, Set<OrderStatus>> VALID_TRANSITIONS = Map.of(
            OrderStatus.PENDING, Set.of(OrderStatus.CONFIRMED, OrderStatus.CANCELLED),
            OrderStatus.CONFIRMED, Set.of(OrderStatus.PACKED, OrderStatus.CANCELLED),
            OrderStatus.PACKED, Set.of(OrderStatus.SHIPPED),
            OrderStatus.SHIPPED, Set.of(OrderStatus.DELIVERED),
            OrderStatus.DELIVERED, Set.of(),
            OrderStatus.CANCELLED, Set.of()
    );
    private static final Set<OrderStatus> CANCELLABLE_STATUSES = Set.of(OrderStatus.PENDING, OrderStatus.CONFIRMED);

    private final OrderRepository orderRepository;
    private final CartRepository cartRepository;
    private final AddressRepository addressRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final PaymentService paymentService;
    private final EmailService emailService;
    private final OrderMapper orderMapper;

    @Override
    @Transactional
    public OrderResponse checkout(Long userId, CheckoutRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Cart cart = cartRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Cart not found for this user"));

        if (cart.getItems().isEmpty()) {
            throw new BadRequestException("Cannot checkout with an empty cart");
        }

        Address shippingAddress = getOwnedAddress(userId, request.getShippingAddressId());
        Address billingAddress = getOwnedAddress(userId, request.getBillingAddressId());

        // Validate stock and build order items up-front so we fail before touching anything
        List<OrderItem> orderItems = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        for (CartItem cartItem : cart.getItems()) {
            Product product = cartItem.getProduct();
            if (product.getStockQuantity() == null || product.getStockQuantity() < cartItem.getQuantity()) {
                throw new BadRequestException("Insufficient stock for '" + product.getName() + "'");
            }
            BigDecimal unitPrice = effectivePrice(product);
            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(cartItem.getQuantity()));
            subtotal = subtotal.add(lineTotal);

            orderItems.add(OrderItem.builder()
                    .product(product)
                    .productName(product.getName())
                    .unitPrice(unitPrice)
                    .quantity(cartItem.getQuantity())
                    .lineTotal(lineTotal)
                    .build());
        }

        BigDecimal tax = subtotal.multiply(TAX_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal shipping = subtotal.compareTo(FREE_SHIPPING_THRESHOLD) >= 0 ? BigDecimal.ZERO : FLAT_SHIPPING_FEE;
        BigDecimal grandTotal = subtotal.add(tax).add(shipping);

        Order order = Order.builder()
                .orderNumber(generateOrderNumber())
                .user(user)
                .shippingAddress(shippingAddress)
                .billingAddress(billingAddress)
                .subtotal(subtotal)
                .tax(tax)
                .shippingFee(shipping)
                .discount(BigDecimal.ZERO)
                .grandTotal(grandTotal)
                .status(OrderStatus.PENDING)
                .build();

        orderItems.forEach(item -> item.setOrder(order));
        order.setItems(orderItems);

        Order savedOrder = orderRepository.save(order);

        // Reserve in ascending product ID order so concurrent multi-item checkouts
        // acquire database row locks consistently and cannot oversell.
        Map<Long, Integer> quantitiesByProduct = quantitiesByProduct(cart.getItems());
        for (Map.Entry<Long, Integer> reservation : quantitiesByProduct.entrySet()) {
            if (productRepository.reserveStock(reservation.getKey(), reservation.getValue()) != 1) {
                throw new BadRequestException("Insufficient stock for one or more items. Refresh your cart and try again.");
            }
        }

        Payment payment = paymentService.processPayment(savedOrder, request.getPaymentMethod());
        savedOrder.setPayment(payment);
        savedOrder.setStatus(payment.getStatus() == Payment.PaymentStatus.SUCCESS ? OrderStatus.CONFIRMED : OrderStatus.PENDING);
        Order finalOrder = orderRepository.save(savedOrder);

        // Cart is only cleared after a successful order + payment attempt
        cart.getItems().clear();
        cartRepository.save(cart);

        String summaryHtml = buildOrderSummaryHtml(finalOrder);
        emailService.sendOrderConfirmationEmail(user, finalOrder.getOrderNumber(), summaryHtml);

        log.info("Customer order placed");
        return orderMapper.toResponse(finalOrder);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderResponse> getOrdersForUser(Long userId, Pageable pageable) {
        return orderRepository.findByUserId(userId, pageable).map(orderMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderResponse getOrderById(Long userId, Long orderId) {
        return orderMapper.toResponse(getOwnedOrder(userId, orderId));
    }

    @Override
    @Transactional(readOnly = true)
    public OrderResponse getOrderByNumber(Long userId, String orderNumber) {
        Order order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found: " + orderNumber));
        assertOwnership(order, userId);
        return orderMapper.toResponse(order);
    }

    @Override
    @Transactional
    public OrderResponse cancelOrder(Long userId, Long orderId, String reason) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));
        assertOwnership(order, userId);
        return orderMapper.toResponse(cancelOrderLocked(order, reason));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<OrderResponse> getAllOrders(Pageable pageable) {
        return orderRepository.findAll(pageable).map(orderMapper::toResponse);
    }

    @Override
    @Transactional
    public OrderResponse updateOrderStatus(Long orderId, String status) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

        OrderStatus newStatus = parseStatus(status);
        if (newStatus == order.getStatus()) {
            return orderMapper.toResponse(order);
        }
        if (!VALID_TRANSITIONS.get(order.getStatus()).contains(newStatus)) {
            throw new BadRequestException("Order cannot transition from " + order.getStatus() + " to " + newStatus);
        }
        if (newStatus == OrderStatus.CANCELLED) {
            return orderMapper.toResponse(cancelOrderLocked(order, "Cancelled by administrator"));
        }

        order.setStatus(newStatus);
        if (newStatus == OrderStatus.DELIVERED && order.getPayment() != null
                && order.getPayment().getMethod() == Payment.PaymentMethod.COD
                && order.getPayment().getStatus() == Payment.PaymentStatus.PENDING) {
            order.getPayment().setStatus(Payment.PaymentStatus.SUCCESS);
            order.getPayment().setPaidAt(java.time.LocalDateTime.now());
        }
        Order saved = orderRepository.save(order);

        if (newStatus == OrderStatus.SHIPPED) {
            emailService.sendOrderShippedEmail(order.getUser().getEmail(), order.getOrderNumber());
        } else if (newStatus == OrderStatus.DELIVERED) {
            emailService.sendOrderDeliveredEmail(order.getUser().getEmail(), order.getOrderNumber());
        }

        return orderMapper.toResponse(saved);
    }

    private Order cancelOrderLocked(Order order, String reason) {
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return order;
        }
        if (!CANCELLABLE_STATUSES.contains(order.getStatus())) {
            throw new BadRequestException("Order in status " + order.getStatus() + " can no longer be cancelled");
        }

        Map<Long, Integer> quantities = quantitiesByOrderItems(order.getItems());
        for (Map.Entry<Long, Integer> item : quantities.entrySet()) {
            if (productRepository.restoreStock(item.getKey(), item.getValue()) != 1) {
                throw new ResourceNotFoundException("Product not found while restoring cancelled order stock");
            }
        }

        Payment payment = order.getPayment();
        if (payment != null && payment.getStatus() == Payment.PaymentStatus.SUCCESS) {
            // Demo transaction state only. No money was collected or refunded.
            payment.setStatus(Payment.PaymentStatus.REFUNDED);
            payment.setRefundedAt(java.time.LocalDateTime.now());
        } else if (payment != null && payment.getMethod() == Payment.PaymentMethod.COD
                && payment.getStatus() == Payment.PaymentStatus.PENDING) {
            payment.setStatus(Payment.PaymentStatus.FAILED);
            payment.setFailureReason("Order cancelled before delivery; no cash was collected.");
        }
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancelledReason(reason);
        return orderRepository.save(order);
    }

    private Map<Long, Integer> quantitiesByProduct(List<CartItem> items) {
        Map<Long, Integer> quantities = new TreeMap<>();
        for (CartItem item : items) {
            quantities.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
        }
        return quantities;
    }

    private Map<Long, Integer> quantitiesByOrderItems(List<OrderItem> items) {
        Map<Long, Integer> quantities = new TreeMap<>();
        for (OrderItem item : items) {
            if (item.getProduct() != null) {
                quantities.merge(item.getProduct().getId(), item.getQuantity(), Integer::sum);
            }
        }
        return quantities;
    }

    private Address getOwnedAddress(Long userId, Long addressId) {
        Address address = addressRepository.findById(addressId)
                .orElseThrow(() -> new ResourceNotFoundException("Address not found with id: " + addressId));
        if (!address.getUser().getId().equals(userId)) {
            throw new BadRequestException("This address does not belong to the current user");
        }
        return address;
    }

    private Order getOwnedOrder(Long userId, Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));
        assertOwnership(order, userId);
        return order;
    }

    private void assertOwnership(Order order, Long userId) {
        if (!order.getUser().getId().equals(userId)) {
            throw new BadRequestException("This order does not belong to the current user");
        }
    }

    private OrderStatus parseStatus(String status) {
        try {
            return OrderStatus.valueOf(status.toUpperCase());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new BadRequestException("Invalid order status: " + status);
        }
    }

    private BigDecimal effectivePrice(Product product) {
        if (product.getDiscountPrice() != null
                && product.getDiscountPrice().compareTo(BigDecimal.ZERO) > 0
                && product.getDiscountPrice().compareTo(product.getPrice()) < 0) {
            return product.getDiscountPrice();
        }
        return product.getPrice();
    }

    private String generateOrderNumber() {
        String datePart = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String randomPart = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        return "ORD-" + datePart + "-" + randomPart;
    }

    private String buildOrderSummaryHtml(Order order) {
        StringBuilder sb = new StringBuilder("<table style='width:100%;border-collapse:collapse;'>");
        for (OrderItem item : order.getItems()) {
            sb.append("<tr><td style='padding:6px 0;'>").append(item.getProductName())
                    .append(" x ").append(item.getQuantity())
                    .append("</td><td style='padding:6px 0;text-align:right;'>₹")
                    .append(item.getLineTotal()).append("</td></tr>");
        }
        sb.append("<tr><td style='padding-top:10px;font-weight:600;'>Grand Total</td>")
                .append("<td style='padding-top:10px;text-align:right;font-weight:600;'>₹")
                .append(order.getGrandTotal()).append("</td></tr>");
        sb.append("</table>");
        return sb.toString();
    }
}
