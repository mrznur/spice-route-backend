
package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublicTableServiceTest {

    private DiningTableRepository tables;
    private BranchRepository branches;
    private RestaurantRepository restaurants;
    private PublicTableService service;

    private final String qrToken = "test-qr-token";
    private final UUID branchId = UUID.randomUUID();
    private final UUID restaurantId = UUID.randomUUID();

    private DiningTable table;
    private Branch branch;
    private Restaurant restaurant;

    @BeforeEach
    void setUp() {
        tables = mock(DiningTableRepository.class);
        branches = mock(BranchRepository.class);
        restaurants = mock(RestaurantRepository.class);

        service = new PublicTableService(tables, branches, restaurants);

        table = new DiningTable();
        table.setRestaurantId(restaurantId);
        table.setBranchId(branchId);
        table.setLabel("Table 1");
        table.setQrToken(qrToken);
        table.setActive(true);

        branch = new Branch();
        branch.setRestaurantId(restaurantId);
        branch.setName("Gulshan");
        branch.setActive(true);

        restaurant = new Restaurant();
        restaurant.setName("SpiceRoute Demo");
        restaurant.setSlug("spiceroute-demo");
        restaurant.setLogoUrl("https://example.com/logo.png");
        restaurant.setPrimaryColor("#7A0E22");
        restaurant.setStatus(RestaurantStatus.ACTIVE);
    }

    @Test
    void resolvesActiveTableSuccessfully() {
        when(tables.findByQrToken(qrToken)).thenReturn(Optional.of(table));
        when(branches.findById(branchId)).thenReturn(Optional.of(branch));
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        PublicTableInfo result = service.resolve(qrToken);

        assertEquals("SpiceRoute Demo", result.restaurantName());
        assertEquals("Gulshan", result.branchName());
        assertEquals("Table 1", result.tableLabel());
        assertEquals("https://example.com/logo.png", result.logoUrl());
        assertEquals("#7A0E22", result.primaryColor());
    }

    @Test
    void unknownQrTokenReturnsNotFound() {
        when(tables.findByQrToken(qrToken)).thenReturn(Optional.empty());

        assertNotFound(() -> service.resolve(qrToken));

        verifyNoInteractions(branches, restaurants);
    }

    @Test
    void inactiveTableReturnsNotFound() {
        table.setActive(false);
        when(tables.findByQrToken(qrToken)).thenReturn(Optional.of(table));

        assertNotFound(() -> service.resolve(qrToken));

        verifyNoInteractions(branches, restaurants);
    }

    @Test
    void inactiveBranchReturnsNotFound() {
        branch.setActive(false);

        when(tables.findByQrToken(qrToken)).thenReturn(Optional.of(table));
        when(branches.findById(branchId)).thenReturn(Optional.of(branch));

        assertNotFound(() -> service.resolve(qrToken));

        verifyNoInteractions(restaurants);
    }

    @Test
    void suspendedRestaurantReturnsNotFound() {
        restaurant.setStatus(RestaurantStatus.SUSPENDED);

        when(tables.findByQrToken(qrToken)).thenReturn(Optional.of(table));
        when(branches.findById(branchId)).thenReturn(Optional.of(branch));
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        assertNotFound(() -> service.resolve(qrToken));
    }

    private void assertNotFound(Runnable action) {
        ApiException exception = assertThrows(ApiException.class, action::run);

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        assertEquals("QR code not found or inactive", exception.getMessage());
    }
}
