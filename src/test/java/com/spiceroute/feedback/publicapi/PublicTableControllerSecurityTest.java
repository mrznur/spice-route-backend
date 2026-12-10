
package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.GlobalExceptionHandler;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.JwtService;
import com.spiceroute.feedback.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@WebMvcTest(
        controllers = PublicTableController.class,
        excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class
)
@Import({SecurityConfig.class, JwtService.class, GlobalExceptionHandler.class})
class PublicTableControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PublicTableService service;

    @MockBean
    private UserRepository users;

    @MockBean
    private RestaurantRepository restaurants;

    @Test
    void unauthenticatedUserCanResolveActiveQrCode() throws Exception {
        when(service.resolve("valid-token"))
                .thenReturn(new PublicTableInfo(
                        "SpiceRoute Demo",
                        "Gulshan",
                        "Table 1",
                        "https://example.com/logo.png",
                        "#7A0E22",
                        "spiceroute-demo"
                ));

        mockMvc.perform(get("/api/public/tables/{qrToken}", "valid-token"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.restaurantName").value("SpiceRoute Demo"))
                .andExpect(jsonPath("$.branchName").value("Gulshan"))
                .andExpect(jsonPath("$.tableLabel").value("Table 1"))
                .andExpect(jsonPath("$.logoUrl").value("https://example.com/logo.png"))
                .andExpect(jsonPath("$.primaryColor").value("#7A0E22"));

        verify(service).resolve("valid-token");
    }

    @Test
    void unavailableQrCodeReturnsNotFoundWithoutAuthentication() throws Exception {
        when(service.resolve("inactive-token"))
                .thenThrow(new com.spiceroute.feedback.common.ApiException(
                        org.springframework.http.HttpStatus.NOT_FOUND,
                        "QR code not found or inactive"
                ));

        mockMvc.perform(get("/api/public/tables/{qrToken}", "inactive-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("QR code not found or inactive"));

        verify(service).resolve("inactive-token");
    }
}
