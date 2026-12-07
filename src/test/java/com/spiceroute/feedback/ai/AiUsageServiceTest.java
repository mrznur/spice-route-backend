package com.spiceroute.feedback.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.repository.AiUsageLogRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

@ExtendWith(MockitoExtension.class)
class AiUsageServiceTest {

    private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

    @Mock
    private AiUsageLogRepository usageLogs;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void returnsTodayUsageAndDhakaResetBoundary() {
        UUID restaurantId = UUID.randomUUID();
        authenticateOwner(restaurantId);

        LocalDate today = LocalDate.now(DHAKA);
        Instant start = today.atStartOfDay(DHAKA).toInstant();
        Instant reset = today.plusDays(1).atStartOfDay(DHAKA).toInstant();

        when(usageLogs
                .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        restaurantId,
                        start,
                        reset
                ))
                .thenReturn(7L);

        AiUsageService service = new AiUsageService(
                usageLogs,
                20,
                "Asia/Dhaka"
        );

        AiUsageResponse response = service.getCurrentUsage();

        assertEquals(today, response.date());
        assertEquals(7L, response.usedToday());
        assertEquals(20, response.dailyLimit());
        assertEquals(13L, response.remaining());
        assertEquals(reset, response.resetsAt());
        assertEquals("Asia/Dhaka", response.timezone());

        verify(usageLogs)
                .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        restaurantId,
                        start,
                        reset
                );
    }

    @Test
    void remainingUsageNeverBecomesNegative() {
        UUID restaurantId = UUID.randomUUID();
        authenticateOwner(restaurantId);

        LocalDate today = LocalDate.now(DHAKA);
        Instant start = today.atStartOfDay(DHAKA).toInstant();
        Instant reset = today.plusDays(1).atStartOfDay(DHAKA).toInstant();

        when(usageLogs
                .countByRestaurantIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        restaurantId,
                        start,
                        reset
                ))
                .thenReturn(23L);

        AiUsageService service = new AiUsageService(
                usageLogs,
                20,
                "Asia/Dhaka"
        );

        AiUsageResponse response = service.getCurrentUsage();

        assertEquals(23L, response.usedToday());
        assertEquals(0L, response.remaining());
    }

    private void authenticateOwner(UUID restaurantId) {
        AuthPrincipal principal = new AuthPrincipal(
                UUID.randomUUID(),
                "owner@test.com",
                Role.OWNER,
                restaurantId
        );

        var authentication = new UsernamePasswordAuthenticationToken(
                principal,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_OWNER"))
        );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }
}
