package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.domain.UserAvatar;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserProfileServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID RESTAURANT_ID = UUID.randomUUID();

    @Mock
    private UserRepository users;

    @Mock
    private RestaurantRepository restaurants;

    @Mock
    private UserAvatarRepository avatars;

    @InjectMocks
    private UserProfileService service;

    private User user;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthPrincipal(USER_ID, "owner@example.com", Role.OWNER, RESTAURANT_ID),
                        "authenticated",
                        List.of()
                )
        );

        user = mock(User.class);
        when(users.findById(USER_ID)).thenReturn(Optional.of(user));
        when(user.getId()).thenReturn(USER_ID);
        when(user.getName()).thenReturn("Restaurant Owner");
        when(user.getEmail()).thenReturn("owner@example.com");
        when(user.getRole()).thenReturn(Role.OWNER);
        when(user.getRestaurantId()).thenReturn(RESTAURANT_ID);
        when(user.isActive()).thenReturn(true);
        when(user.getCreatedAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"));
        when(user.isEmailNotifications()).thenReturn(true);
        when(user.isPushNotifications()).thenReturn(false);
        when(user.isWeeklyReports()).thenReturn(true);
        when(user.isMarketingEmails()).thenReturn(false);

        Restaurant restaurant = mock(Restaurant.class);
        when(restaurant.getName()).thenReturn("Danda");
        when(restaurants.findById(RESTAURANT_ID)).thenReturn(Optional.of(restaurant));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void getProfileReturnsPersistedAccountStatusAndRestaurantDetails() {
        UserProfileResponse response = service.getProfile();

        assertEquals(USER_ID, response.id());
        assertEquals("Restaurant Owner", response.name());
        assertEquals("owner@example.com", response.email());
        assertEquals(Role.OWNER, response.role());
        assertTrue(response.active());
        assertEquals("Danda", response.restaurantName());
        assertTrue(response.emailNotifications());
        assertFalse(response.pushNotifications());
        assertFalse(response.hasAvatar());
        verify(avatars).existsById(USER_ID);
    }

    @Test
    void updateProfilePersistsOnlyEditablePersonalFields() {
        service.updateProfile(new UpdateUserProfileRequest("  New Name  ", "  +8801700000000  "));

        verify(user).setName("New Name");
        verify(user).setPhone("+8801700000000");
        verify(user, never()).setEmail(anyString());
    }

    @Test
    void updateNotificationsPersistsAllFourPreferences() {
        service.updateNotifications(new NotificationPreferencesRequest(false, true, false, true));

        verify(user).setEmailNotifications(false);
        verify(user).setPushNotifications(true);
        verify(user).setWeeklyReports(false);
        verify(user).setMarketingEmails(true);
    }

    @Test
    void uploadAvatarRejectsUnsupportedMimeType() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "avatar.gif", "image/gif", new byte[]{1, 2, 3}
        );

        assertThrows(
                com.spiceroute.feedback.common.ApiException.class,
                () -> service.uploadAvatar(file)
        );
        verify(avatars, never()).save(any(UserAvatar.class));
    }

    @Test
    void uploadAvatarRejectsEmptyFile() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "avatar.png", "image/png", new byte[0]
        );

        assertThrows(
                com.spiceroute.feedback.common.ApiException.class,
                () -> service.uploadAvatar(file)
        );
        verify(avatars, never()).save(any(UserAvatar.class));
    }
}
