package com.spiceroute.feedback.repository;

import com.spiceroute.feedback.domain.MenuCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MenuCategoryRepository extends JpaRepository<MenuCategory, UUID> {
    List<MenuCategory> findByRestaurantIdOrderBySortOrderAscNameAsc(UUID restaurantId);
    List<MenuCategory> findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(UUID restaurantId);
    Optional<MenuCategory> findByIdAndRestaurantId(UUID id, UUID restaurantId);
    boolean existsByRestaurantIdAndNameIgnoreCase(UUID restaurantId, String name);
}
