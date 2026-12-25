package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.domain.MenuItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MenuItemRepository extends JpaRepository<MenuItem, UUID> {
    List<MenuItem> findByRestaurantIdOrderBySortOrderAscNameAsc(UUID restaurantId);
    List<MenuItem> findByRestaurantIdAndCategoryIdOrderBySortOrderAscNameAsc(UUID restaurantId, UUID categoryId);
    List<MenuItem> findByRestaurantIdAndCategoryIdAndActiveTrueAndAvailableTrueOrderBySortOrderAscNameAsc(
            UUID restaurantId, UUID categoryId);
    List<MenuItem> findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
            UUID restaurantId, UUID categoryId);
    Optional<MenuItem> findByIdAndRestaurantId(UUID id, UUID restaurantId);
}
