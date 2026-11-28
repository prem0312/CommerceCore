package com.commercecore.backend.repository;

import com.commercecore.backend.entity.Role;
import com.commercecore.backend.entity.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Long> {
    Optional<Role> findByName(RoleName name);
}
