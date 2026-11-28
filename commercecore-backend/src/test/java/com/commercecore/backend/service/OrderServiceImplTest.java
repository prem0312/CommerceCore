package com.commercecore.backend.service;

import com.commercecore.backend.entity.Order;
import com.commercecore.backend.entity.OrderItem;
import com.commercecore.backend.entity.OrderStatus;
import com.commercecore.backend.entity.Payment;
import com.commercecore.backend.entity.Product;
import com.commercecore.backend.entity.User;
import com.commercecore.backend.exception.BadRequestException;
import com.commercecore.backend.mapper.OrderMapper;
import com.commercecore.backend.repository.AddressRepository;
import com.commercecore.backend.repository.CartRepository;
import com.commercecore.backend.repository.OrderRepository;
import com.commercecore.backend.repository.ProductRepository;
import com.commercecore.backend.repository.UserRepository;
import com.commercecore.backend.service.impl.OrderServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    @Mock private OrderRepository orderRepository;
    @Mock private CartRepository cartRepository;
    @Mock private AddressRepository addressRepository;
    @Mock private ProductRepository productRepository;
    @Mock private UserRepository userRepository;
    @Mock private PaymentService paymentService;
    @Mock private EmailService emailService;
    @Mock private OrderMapper orderMapper;

    @InjectMocks private OrderServiceImpl orderService;

    @Test
    void cancelOrder_restoresStockAndDemoPaymentAtMostOnce() {
        Order order = order(OrderStatus.CONFIRMED);
        Product product = Product.builder().name("Demo item").build();
        product.setId(12L);
        order.setItems(List.of(OrderItem.builder().product(product).quantity(2).build()));
        order.setPayment(Payment.builder().method(Payment.PaymentMethod.UPI)
                .status(Payment.PaymentStatus.SUCCESS).build());
        when(orderRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(order));
        when(productRepository.restoreStock(12L, 2)).thenReturn(1);
        when(orderRepository.save(order)).thenReturn(order);

        orderService.cancelOrder(3L, 8L, "Changed my mind");
        orderService.cancelOrder(3L, 8L, "Repeated request");

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(Payment.PaymentStatus.REFUNDED, order.getPayment().getStatus());
        verify(productRepository).restoreStock(12L, 2);
        verify(orderRepository).save(order);
    }

    @Test
    void cancelOrder_marksPendingCodUncollectedWhenCancelled() {
        Order order = order(OrderStatus.PENDING);
        order.setPayment(Payment.builder().method(Payment.PaymentMethod.COD)
                .status(Payment.PaymentStatus.PENDING).build());
        when(orderRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);

        orderService.cancelOrder(3L, 8L, "Changed my mind");

        assertEquals(Payment.PaymentStatus.FAILED, order.getPayment().getStatus());
        assertEquals("Order cancelled before delivery; no cash was collected.", order.getPayment().getFailureReason());
    }

    @Test
    void updateOrderStatus_rejectsInvalidTransition() {
        Order order = order(OrderStatus.PENDING);
        when(orderRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(order));

        assertThrows(BadRequestException.class, () -> orderService.updateOrderStatus(8L, "SHIPPED"));

        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void updateOrderStatus_sameStatusIsIdempotent() {
        Order order = order(OrderStatus.PENDING);
        when(orderRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(order));

        orderService.updateOrderStatus(8L, "PENDING");

        verify(orderRepository, never()).save(any(Order.class));
        verify(emailService, never()).sendOrderShippedEmail(any(), any());
        verify(emailService, never()).sendOrderDeliveredEmail(any(), any());
    }

    @Test
    void updateOrderStatus_marksCodCollectedWhenDelivered() {
        Order order = order(OrderStatus.SHIPPED);
        order.setPayment(Payment.builder().method(Payment.PaymentMethod.COD)
                .status(Payment.PaymentStatus.PENDING).build());
        when(orderRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);

        orderService.updateOrderStatus(8L, "DELIVERED");

        assertEquals(OrderStatus.DELIVERED, order.getStatus());
        assertEquals(Payment.PaymentStatus.SUCCESS, order.getPayment().getStatus());
        verify(emailService).sendOrderDeliveredEmail("customer@example.test", "ORD-TEST");
    }

    private Order order(OrderStatus status) {
        User owner = new User();
        owner.setId(3L);
        owner.setEmail("customer@example.test");
        Order order = Order.builder().status(status).orderNumber("ORD-TEST").user(owner).build();
        order.setId(8L);
        return order;
    }
}
