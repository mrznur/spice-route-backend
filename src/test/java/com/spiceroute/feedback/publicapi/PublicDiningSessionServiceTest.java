package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningSession;
import com.spiceroute.feedback.domain.DiningSessionStatus;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.dining.DiningSessionRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PublicDiningSessionServiceTest {

    private final DiningTableRepository tables = mock(DiningTableRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final RestaurantRepository restaurants = mock(RestaurantRepository.class);
    private final DiningSessionRepository sessions = mock(DiningSessionRepository.class);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID tableId = UUID.randomUUID();
    private final String qrToken = "permanent-table-qr-token";

    private PublicDiningSessionService service;
    private DiningTable table;
    private Branch branch;
    private Restaurant restaurant;

    @BeforeEach
    void setUp() {
        service = new PublicDiningSessionService(tables, branches, restaurants, sessions);

        table = new DiningTable();
        table.setRestaurantId(restaurantId);
        table.setBranchId(branchId);
        table.setLabel("Table 1");
        table.setQrToken(qrToken);
        table.setActive(true);
        org.springframework.test.util.ReflectionTestUtils.setField(table, "id", tableId);

        branch = new Branch();
        branch.setRestaurantId(restaurantId);
        branch.setName("Gulshan");
        branch.setActive(true);

        restaurant = new Restaurant();
        restaurant.setName("SpiceRoute Demo");
        restaurant.setStatus(RestaurantStatus.ACTIVE);

        lenient().when(tables.findByQrToken(qrToken)).thenReturn(Optional.of(table));
        lenient().when(branches.findById(branchId)).thenReturn(Optional.of(branch));
        lenient().when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));
    }

    @Test
    void firstScanCreatesAndReturnsAnOpenSession() {
        DiningSession session = openSession("session-secret-1");
        when(sessions.findFirstByTableIdAndStatusOrderByOpenedAtDesc(
                tableId, DiningSessionStatus.OPEN)).thenReturn(Optional.of(session));

        PublicDiningSessionResponse response = service.openOrReuse(qrToken);

        assertEquals("session-secret-1", response.sessionToken());
        assertEquals("OPEN", response.status());
        assertEquals("SpiceRoute Demo", response.restaurantName());
        assertEquals("Gulshan", response.branchName());
        assertEquals("Table 1", response.tableLabel());
        verify(sessions).insertOpenIfAbsent(
                any(UUID.class), eq(restaurantId), eq(branchId), eq(tableId), anyString());
    }

    @Test
    void repeatedScanReusesTheExistingOpenSession() {
        DiningSession existing = openSession("same-session-secret");
        when(sessions.findFirstByTableIdAndStatusOrderByOpenedAtDesc(
                tableId, DiningSessionStatus.OPEN)).thenReturn(Optional.of(existing));

        PublicDiningSessionResponse first = service.openOrReuse(qrToken);
        PublicDiningSessionResponse second = service.openOrReuse(qrToken);

        assertEquals(first.sessionToken(), second.sessionToken());
        assertEquals("same-session-secret", second.sessionToken());
        verify(sessions, times(2)).insertOpenIfAbsent(
                any(UUID.class), eq(restaurantId), eq(branchId), eq(tableId), anyString());
        verify(sessions, times(2)).findFirstByTableIdAndStatusOrderByOpenedAtDesc(
                tableId, DiningSessionStatus.OPEN);
    }

    @Test
    void inactiveTableCannotOpenASession() {
        table.setActive(false);

        ApiException exception = assertThrows(
                ApiException.class, () -> service.openOrReuse(qrToken));

        assertEquals(404, exception.getStatus().value());
        verifyNoInteractions(sessions);
        verifyNoInteractions(branches, restaurants);
    }

    @Test
    void inactiveBranchCannotOpenASession() {
        branch.setActive(false);

        ApiException exception = assertThrows(
                ApiException.class, () -> service.openOrReuse(qrToken));

        assertEquals(404, exception.getStatus().value());
        verifyNoInteractions(sessions);
        verifyNoInteractions(restaurants);
    }

    @Test
    void rejectsBranchFromAnotherRestaurant() {
        branch.setRestaurantId(UUID.randomUUID());
        ApiException exception = assertThrows(ApiException.class, () -> service.openOrReuse(qrToken));
        assertEquals(404, exception.getStatus().value());
        verifyNoInteractions(sessions, restaurants);
    }

    @Test
    void suspendedRestaurantCannotOpenASession() {
        restaurant.setStatus(RestaurantStatus.SUSPENDED);

        ApiException exception = assertThrows(
                ApiException.class, () -> service.openOrReuse(qrToken));

        assertEquals(404, exception.getStatus().value());
        verifyNoInteractions(sessions);
    }

    private DiningSession openSession(String token) {
        DiningSession session = mock(DiningSession.class);
        when(session.getPublicToken()).thenReturn(token);
        when(session.getStatus()).thenReturn(DiningSessionStatus.OPEN);
        return session;
    }
}
