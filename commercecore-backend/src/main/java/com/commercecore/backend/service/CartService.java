package com.commercecore.backend.service;

import com.commercecore.backend.dto.cart.AddCartItemRequest;
import com.commercecore.backend.dto.cart.CartResponse;
import com.commercecore.backend.dto.cart.UpdateCartItemRequest;

public interface CartService {
    CartResponse getCart(Long userId);
    CartResponse addItem(Long userId, AddCartItemRequest request);
    CartResponse updateItem(Long userId, Long itemId, UpdateCartItemRequest request);
    CartResponse removeItem(Long userId, Long itemId);
    CartResponse clearCart(Long userId);
}
