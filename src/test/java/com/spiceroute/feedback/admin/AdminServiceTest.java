
package com.spiceroute.feedback.admin;

import com.spiceroute.feedback.branch.BranchRequest;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.subscription.SubscriptionLimitService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class AdminServiceTest {

    @Mock
    private AdminRepository adminRepo;

    @Mock
    private RestaurantRepository restaurants;

    @Mock
    private BranchRepository branches;

    @Mock
    private DiningTableRepository tables;

    @Mock
    private SubscriptionLimitService subscriptionLimits;

    @InjectMocks
    private AdminService service;

    private UUID restaurantId;

    @BeforeEach
    void setUp() {
        restaurantId = UUID.randomUUID();
    }

    @Test
    void cannotCreateBranchForSuspendedRestaurant() {
        Restaurant restaurant = new Restaurant();
        restaurant.setStatus(RestaurantStatus.SUSPENDED);

        when(restaurants.findById(restaurantId))
                .thenReturn(Optional.of(restaurant));

        BranchRequest request = new BranchRequest(
                "New Branch",
                "Dhaka",
                true,
                restaurantId
        );

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.createBranch(restaurantId, request)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());

        verify(subscriptionLimits, never())
                .requireCanAddBranch(any());

        verify(branches, never()).save(any());
    }
}
