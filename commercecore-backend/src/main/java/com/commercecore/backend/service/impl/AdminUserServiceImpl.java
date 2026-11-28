package com.commercecore.backend.service.impl;

import com.commercecore.backend.dto.auth.UserResponse;
import com.commercecore.backend.entity.RoleName;
import com.commercecore.backend.mapper.UserMapper;
import com.commercecore.backend.repository.UserRepository;
import com.commercecore.backend.service.AdminUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminUserServiceImpl implements AdminUserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;

    @Override
    @Transactional(readOnly = true)
    public Page<UserResponse> getCustomers(Pageable pageable) {
        return userRepository.findByRolesName(RoleName.ROLE_CUSTOMER, pageable).map(userMapper::toUserResponse);
    }
}
