package com.commercecore.backend.service;

import com.commercecore.backend.dto.address.AddressRequest;
import com.commercecore.backend.dto.address.AddressResponse;

import java.util.List;

public interface AddressService {
    AddressResponse create(Long userId, AddressRequest request);
    AddressResponse update(Long userId, Long addressId, AddressRequest request);
    void delete(Long userId, Long addressId);
    List<AddressResponse> getAllForUser(Long userId);
    AddressResponse getById(Long userId, Long addressId);
}
