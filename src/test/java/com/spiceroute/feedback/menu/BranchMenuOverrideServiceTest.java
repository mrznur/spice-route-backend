package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.BranchMenuItemOverride;
import com.spiceroute.feedback.domain.MenuItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BranchMenuOverrideServiceTest {
    private final BranchService branches = mock(BranchService.class);
    private final MenuItemRepository items = mock(MenuItemRepository.class);
    private final BranchMenuItemOverrideRepository overrides =
            mock(BranchMenuItemOverrideRepository.class);
    private final BranchMenuOverrideService service =
            new BranchMenuOverrideService(branches, items, overrides);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID itemId = UUID.randomUUID();
    private Branch branch;
    private MenuItem item;

    @BeforeEach
    void setUp() {
        branch = new Branch();
        branch.setRestaurantId(restaurantId);
        when(branches.requireAccessible(branchId)).thenReturn(branch);

        item = new MenuItem();
        item.setRestaurantId(restaurantId);
        item.setName("Chicken Biryani");
        item.setPrice(new BigDecimal("320.00"));
        item.setAvailable(true);
        when(items.findByIdAndRestaurantId(itemId, restaurantId))
                .thenReturn(Optional.of(item));
        when(overrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of());
    }

    @Test
    void updateReturnsEffectiveBranchPriceAndAvailability() {
        when(overrides.save(any(BranchMenuItemOverride.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        BranchMenuOverrideResponse response = service.update(branchId, itemId,
                new BranchMenuOverrideRequest(new BigDecimal("350.00"), false));

        assertEquals(new BigDecimal("320.00"), response.catalogPrice());
        assertEquals(new BigDecimal("350.00"), response.effectivePrice());
        assertFalse(response.effectiveAvailable());
        verify(overrides).save(argThat(saved ->
                branchId.equals(saved.getBranchId())
                        && itemId.equals(saved.getMenuItemId())
                        && new BigDecimal("350.00").equals(saved.getPrice())
                        && Boolean.FALSE.equals(saved.getAvailable())));
    }

    @Test
    void rejectsEmptyOverrideUpdate() {
        assertThrows(ApiException.class, () -> service.update(branchId, itemId,
                new BranchMenuOverrideRequest(null, null)));
        verify(overrides, never()).save(any());
    }

    @Test
    void rejectsMenuItemFromAnotherRestaurant() {
        when(items.findByIdAndRestaurantId(itemId, restaurantId))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> service.update(branchId, itemId,
                new BranchMenuOverrideRequest(new BigDecimal("350.00"), null)));
        verify(overrides, never()).save(any());
    }

    @Test
    void listFallsBackToCatalogWhenNoOverrideExists() {
        when(items.findByRestaurantIdOrderBySortOrderAscNameAsc(restaurantId))
                .thenReturn(List.of(item));

        List<BranchMenuOverrideResponse> result = service.list(branchId);

        assertEquals(1, result.size());
        assertEquals(new BigDecimal("320.00"), result.get(0).effectivePrice());
        assertTrue(result.get(0).effectiveAvailable());
    }

    @Test
    void resetDeletesOnlyTheRequestedBranchItemOverride() {
        BranchMenuItemOverride override = new BranchMenuItemOverride();
        when(overrides.findByBranchIdAndMenuItemIdIn(branchId, List.of(itemId)))
                .thenReturn(List.of(override));

        service.reset(branchId, itemId);

        verify(overrides).delete(override);
    }
}
