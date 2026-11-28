package com.commercecore.backend.service;

import com.commercecore.backend.dto.cart.CartResponse;
import com.commercecore.backend.dto.wishlist.AddWishlistItemRequest;
import com.commercecore.backend.dto.wishlist.WishlistResponse;

public interface WishlistService {
    WishlistResponse getWishlist(Long userId);
    WishlistResponse addItem(Long userId, AddWishlistItemRequest request);
    WishlistResponse removeItem(Long userId, Long itemId);
    CartResponse moveToCart(Long userId, Long itemId);
}
