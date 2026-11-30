
package com.spiceroute.feedback.qr;

import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.security.SecurityConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = QrController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class})
class QrControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private QrDownloadService qrDownloadService;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID tableId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();

    private Cookie accessCookie(Role role) {
        UUID userId = UUID.randomUUID();

        User user = mock(User.class);

        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("test@spiceroute.local");
        when(user.getRole()).thenReturn(role);
        when(user.getRestaurantId()).thenReturn(
                role == Role.SUPER_ADMIN ? null : restaurantId
        );
        when(user.isActive()).thenReturn(true);

        when(users.findById(userId)).thenReturn(Optional.of(user));

        if (role != Role.SUPER_ADMIN) {
            Restaurant restaurant = mock(Restaurant.class);

            when(restaurant.getStatus()).thenReturn(RestaurantStatus.ACTIVE);

            when(restaurants.findById(restaurantId))
                    .thenReturn(Optional.of(restaurant));
        }

        return new Cookie(
                "accessToken",
                jwtService.createAccessToken(user)
        );
    }

    @Test
    void unauthenticatedUserCannotDownloadTablePng() throws Exception {
        mockMvc.perform(get("/api/tables/{id}/qr.png", tableId))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(qrDownloadService);
    }

    @Test
    void unauthenticatedUserCannotDownloadBranchPdf() throws Exception {
        mockMvc.perform(get("/api/branches/{branchId}/qr.pdf", branchId))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(qrDownloadService);
    }

    @Test
    void allThreeRolesCanRequestTablePng() throws Exception {
        byte[] png = new byte[]{1, 2, 3};

        when(qrDownloadService.tablePng(tableId))
                .thenReturn(new QrDownloadService.Download(
                        "qr-test-branch-table-1.png",
                        png
                ));

        for (Role role : List.of(
                Role.SUPER_ADMIN,
                Role.OWNER,
                Role.MANAGER
        )) {
            mockMvc.perform(
                            get("/api/tables/{id}/qr.png", tableId)
                                    .cookie(accessCookie(role))
                    )
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.IMAGE_PNG))
                    .andExpect(header().string(
                            "Content-Disposition",
                            org.hamcrest.Matchers.containsString(
                                    "qr-test-branch-table-1.png"
                            )
                    ))
                    .andExpect(content().bytes(png));
        }

        verify(qrDownloadService, times(3)).tablePng(tableId);
    }

    @Test
    void allThreeRolesCanRequestBranchPdf() throws Exception {
        byte[] pdf = new byte[]{4, 5, 6};

        when(qrDownloadService.branchPdf(branchId))
                .thenReturn(new QrDownloadService.Download(
                        "qr-test-branch.pdf",
                        pdf
                ));

        for (Role role : List.of(
                Role.SUPER_ADMIN,
                Role.OWNER,
                Role.MANAGER
        )) {
            mockMvc.perform(
                            get("/api/branches/{branchId}/qr.pdf", branchId)
                                    .cookie(accessCookie(role))
                    )
                    .andExpect(status().isOk())
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                    .andExpect(header().string(
                            "Content-Disposition",
                            org.hamcrest.Matchers.containsString(
                                    "qr-test-branch.pdf"
                            )
                    ))
                    .andExpect(content().bytes(pdf));
        }

        verify(qrDownloadService, times(3)).branchPdf(branchId);
    }
}
