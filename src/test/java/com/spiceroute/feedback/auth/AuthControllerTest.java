package com.spiceroute.feedback.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockCookie;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.http.HttpStatus;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ControllerAdvice
class TestExceptionHandler {
    @ExceptionHandler(com.spiceroute.feedback.common.ApiException.class)
    @ResponseStatus
    ResponseEntity<Map<String, Object>> handleApiException(com.spiceroute.feedback.common.ApiException ex) {
        return ResponseEntity.status(ex.getStatus())
                .body(Map.of("status", ex.getStatus().value(), "error", ex.getMessage()));
    }
}

class AuthControllerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper = new ObjectMapper();

    private AuthService authService = mock(AuthService.class);
    private AuthCookieService authCookieService = new AuthCookieService(false, "Lax", 15, 7);

    private AuthController authController;

    private RegisterRequest registerRequest;
    private LoginRequest loginRequest;

    @BeforeEach
    void setUp() {
        authController = new AuthController(authService, authCookieService);
        mockMvc = MockMvcBuilders.standaloneSetup(authController)
                .setControllerAdvice(new TestExceptionHandler())
                .build();

        registerRequest = new RegisterRequest(
                "John Doe",
                "john@example.com",
                "password123",
                "Test Restaurant"
        );
        loginRequest = new LoginRequest("john@example.com", "password123");
    }

    @Test
    void registerOwnerReturnsCreatedWithUserInfoAndSetsAuthCookies() throws Exception {
        AuthResponse.UserInfo userInfo = new AuthResponse.UserInfo(
                java.util.UUID.randomUUID(),
                "John Doe",
                "john@example.com",
                com.spiceroute.feedback.domain.Role.OWNER,
                java.util.UUID.randomUUID(),
            false
        );
        AuthResponse authResponse = new AuthResponse(
                "access-token",
                "refresh-token",
                userInfo
        );

        when(authService.registerOwner(any(RegisterRequest.class), anyString()))
                .thenReturn(authResponse);

        MvcResult result = mockMvc.perform(post("/api/auth/register-owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("John Doe"))
                .andExpect(jsonPath("$.email").value("john@example.com"))
                .andExpect(jsonPath("$.role").value("OWNER"))
                .andExpect(header().exists("Set-Cookie"))
                .andReturn();

        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");
        assertTrue(setCookieHeaders.stream().anyMatch(h -> h.contains("accessToken=access-token") && h.contains("HttpOnly")));
        assertTrue(setCookieHeaders.stream().anyMatch(h -> h.contains("refreshToken=refresh-token") && h.contains("HttpOnly")));
    }

    @Test
    void registerOwnerReturnsCreatedWithoutTokensForUnverifiedOwner() throws Exception {
        AuthResponse.UserInfo userInfo = new AuthResponse.UserInfo(
                java.util.UUID.randomUUID(),
                "John Doe",
                "john@example.com",
                com.spiceroute.feedback.domain.Role.OWNER,
                java.util.UUID.randomUUID(),
            false
        );
        // No tokens for unverified owner
        AuthResponse authResponse = new AuthResponse(
                null,
                null,
                userInfo
        );

        when(authService.registerOwner(any(RegisterRequest.class), anyString()))
                .thenReturn(authResponse);

        MvcResult result = mockMvc.perform(post("/api/auth/register-owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("John Doe"))
                .andExpect(jsonPath("$.email").value("john@example.com"))
                .andExpect(jsonPath("$.role").value("OWNER"))
                .andReturn();

        // No cookies should be set for unverified owner
        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");
        if (setCookieHeaders != null) {
            assertTrue(setCookieHeaders.stream().noneMatch(h -> h.contains("accessToken") && !h.contains("Max-Age=0")));
        }
    }

    @Test
    void registerOwnerWithInvalidEmailReturnsBadRequest() throws Exception {
        RegisterRequest invalidRequest = new RegisterRequest(
                "John Doe",
                "invalid-email",
                "password123",
                "Test Restaurant"
        );

        mockMvc.perform(post("/api/auth/register-owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest());

        verify(authService, never()).registerOwner(any(), anyString());
    }

    @Test
    void registerOwnerWithMissingFieldsReturnsBadRequest() throws Exception {
        String invalidJson = "{}";

        mockMvc.perform(post("/api/auth/register-owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidJson))
                .andExpect(status().isBadRequest());

        verify(authService, never()).registerOwner(any(), anyString());
    }

    @Test
    void loginReturnsOkWithUserInfoAndSetsAuthCookies() throws Exception {
        AuthResponse.UserInfo userInfo = new AuthResponse.UserInfo(
                java.util.UUID.randomUUID(),
                "John Doe",
                "john@example.com",
                com.spiceroute.feedback.domain.Role.OWNER,
                java.util.UUID.randomUUID(),
            false
        );
        AuthResponse authResponse = new AuthResponse(
                "access-token",
                "refresh-token",
                userInfo
        );

        when(authService.login(any(LoginRequest.class))).thenReturn(authResponse);

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("John Doe"))
                .andExpect(jsonPath("$.email").value("john@example.com"))
                .andExpect(jsonPath("$.role").value("OWNER"))
                .andExpect(header().exists("Set-Cookie"))
                .andReturn();

        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");
        assertTrue(setCookieHeaders.stream().anyMatch(h -> h.contains("accessToken=access-token") && h.contains("HttpOnly")));
        assertTrue(setCookieHeaders.stream().anyMatch(h -> h.contains("refreshToken=refresh-token") && h.contains("HttpOnly")));
    }

    @Test
    void loginWithInvalidCredentialsReturnsUnauthorized() throws Exception {
        when(authService.login(any(LoginRequest.class)))
                .thenThrow(new com.spiceroute.feedback.common.ApiException(
                        org.springframework.http.HttpStatus.UNAUTHORIZED,
                        "Invalid email or password"
                ));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Invalid email or password"));
    }

    @Test
    void loginWithMissingFieldsReturnsBadRequest() throws Exception {
        String invalidJson = "{}";

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidJson))
                .andExpect(status().isBadRequest());

        verify(authService, never()).login(any());
    }

    @Test
    void verifyEmailReturnsOk() throws Exception {
        AuthController.VerifyEmailRequest request = new AuthController.VerifyEmailRequest("valid-token");

        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        verify(authService).verifyEmail("valid-token");
    }

    @Test
    void verifyEmailWithInvalidTokenReturnsBadRequest() throws Exception {
        AuthController.VerifyEmailRequest request = new AuthController.VerifyEmailRequest("invalid-token");

        doThrow(new com.spiceroute.feedback.common.ApiException(
                org.springframework.http.HttpStatus.BAD_REQUEST,
                "Invalid or expired verification token"
        )).when(authService).verifyEmail("invalid-token");

        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Invalid or expired verification token"));
    }

    @Test
    void resendVerificationReturnsOk() throws Exception {
        AuthController.ResendVerificationRequest request = new AuthController.ResendVerificationRequest("john@example.com");

        mockMvc.perform(post("/api/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        verify(authService).resendVerificationEmail("john@example.com");
    }

    @Test
    void resendVerificationWithInvalidEmailReturnsBadRequest() throws Exception {
        String invalidJson = "{\"email\": \"invalid-email\"}";

        mockMvc.perform(post("/api/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidJson))
                .andExpect(status().isBadRequest());

        verify(authService, never()).resendVerificationEmail(anyString());
    }


    @Test
    void changePasswordReturnsNoContentAndClearsAuthCookies() throws Exception {
        String request = """
                {
                    "currentPassword": "Current123!",
                    "newPassword": "NewPassword123!"
                }
                """;

        MvcResult result = mockMvc.perform(post("/api/auth/change-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isNoContent())
                .andExpect(header().exists("Set-Cookie"))
                .andExpect(content().string(""))
                .andReturn();

        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");

        assertTrue(setCookieHeaders.stream()
                .anyMatch(h -> h.contains("accessToken") && h.contains("Max-Age=0")));

        assertTrue(setCookieHeaders.stream()
                .anyMatch(h -> h.contains("refreshToken") && h.contains("Max-Age=0")));

        verify(authService).changePassword("Current123!", "NewPassword123!");
    }

    @Test
    void getActiveSessionsReturnsSessionsForCurrentRefreshCookie() throws Exception {
        java.util.UUID sessionId = java.util.UUID.randomUUID();
        java.time.Instant createdAt = java.time.Instant.parse("2026-12-13T10:00:00Z");
        java.time.Instant expiresAt = java.time.Instant.parse("2026-12-20T10:00:00Z");

        when(authService.getActiveSessions("current-refresh-token"))
                .thenReturn(List.of(
                        new AuthService.SessionInfo(
                                sessionId,
                                createdAt,
                                expiresAt,
                                true
                        )
                ));

        mockMvc.perform(get("/api/auth/sessions")
                        .cookie(new MockCookie("refreshToken", "current-refresh-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(sessionId.toString()))
                .andExpect(jsonPath("$[0].createdAt").value(1797156000))
                .andExpect(jsonPath("$[0].expiresAt").value(1797760800))
                .andExpect(jsonPath("$[0].current").value(true));

        verify(authService).getActiveSessions("current-refresh-token");
    }

    @Test
    void revokeOtherSessionsReturnsRevokedCount() throws Exception {
        when(authService.revokeOtherSessions("current-refresh-token"))
                .thenReturn(2);

        mockMvc.perform(post("/api/auth/sessions/revoke-others")
                        .cookie(new MockCookie("refreshToken", "current-refresh-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedCount").value(2));

        verify(authService).revokeOtherSessions("current-refresh-token");
    }

    @Test
    void refreshWithValidCookieReturnsOkAndRotatesTokens() throws Exception {
        AuthResponse.UserInfo userInfo = new AuthResponse.UserInfo(
                java.util.UUID.randomUUID(),
                "John Doe",
                "john@example.com",
                com.spiceroute.feedback.domain.Role.OWNER,
                java.util.UUID.randomUUID(),
            false
        );
        AuthResponse authResponse = new AuthResponse(
                "new-access-token",
                "new-refresh-token",
                userInfo
        );

        when(authService.refresh(any(RefreshRequest.class))).thenReturn(authResponse);

        MvcResult result = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new MockCookie("refreshToken", "valid-refresh-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("John Doe"))
                .andExpect(jsonPath("$.email").value("john@example.com"))
                .andExpect(header().exists("Set-Cookie"))
                .andReturn();

        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");
        assertTrue(setCookieHeaders.stream().anyMatch(h -> h.contains("accessToken=new-access-token") && h.contains("HttpOnly")));
        assertTrue(setCookieHeaders.stream().anyMatch(h -> h.contains("refreshToken=new-refresh-token") && h.contains("HttpOnly")));

        verify(authService).refresh(argThat(req -> req.refreshToken().equals("valid-refresh-token")));
    }

    @Test
    void refreshWithoutCookieReturnsNoContentAndClearsCookies() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isNoContent())
                .andExpect(header().exists("Set-Cookie"))
                .andReturn();

        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");
        assertTrue(setCookieHeaders.stream().anyMatch(h -> h.contains("accessToken") && h.contains("Max-Age=0")));
        assertTrue(setCookieHeaders.stream().anyMatch(h -> h.contains("refreshToken") && h.contains("Max-Age=0")));

        verify(authService, never()).refresh(any());
    }


@Test
void refreshWithInvalidTokenReturnsUnauthorizedAndClearsCookies() throws Exception {
    when(authService.refresh(any(RefreshRequest.class)))
            .thenThrow(new com.spiceroute.feedback.common.ApiException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED,
                    "Invalid or expired refresh token"
            ));

    MvcResult result = mockMvc.perform(post("/api/auth/refresh")
                    .cookie(new MockCookie("refreshToken", "invalid-token")))
            .andExpect(status().isUnauthorized())
            .andExpect(header().exists("Set-Cookie"))
            .andExpect(content().string(""))
            .andReturn();

    List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");

    assertTrue(setCookieHeaders.stream()
            .anyMatch(h -> h.contains("accessToken") && h.contains("Max-Age=0")));

    assertTrue(setCookieHeaders.stream()
            .anyMatch(h -> h.contains("refreshToken") && h.contains("Max-Age=0")));

    verify(authService).refresh(argThat(req ->
            req.refreshToken().equals("invalid-token")
    ));
}


    @Test
    void cookiesHaveHttpOnlyFlag() throws Exception {
        AuthResponse.UserInfo userInfo = new AuthResponse.UserInfo(
                java.util.UUID.randomUUID(),
                "John Doe",
                "john@example.com",
                com.spiceroute.feedback.domain.Role.OWNER,
                java.util.UUID.randomUUID(),
            false
        );
        AuthResponse authResponse = new AuthResponse(
                "access-token",
                "refresh-token",
                userInfo
        );

        when(authService.login(any(LoginRequest.class))).thenReturn(authResponse);

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andReturn();

        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");
        assertTrue(setCookieHeaders.stream().allMatch(h -> h.contains("HttpOnly")));
    }

    @Test
    void cookiesHaveSecureFlagWhenConfigured() throws Exception {
        AuthCookieService secureCookieService = new AuthCookieService(true, "Lax", 15, 7);
        AuthController secureController = new AuthController(authService, secureCookieService);
        MockMvc secureMockMvc = MockMvcBuilders.standaloneSetup(secureController)
                .setControllerAdvice(new TestExceptionHandler())
                .build();

        AuthResponse.UserInfo userInfo = new AuthResponse.UserInfo(
                java.util.UUID.randomUUID(),
                "John Doe",
                "john@example.com",
                com.spiceroute.feedback.domain.Role.OWNER,
                java.util.UUID.randomUUID(),
            false
        );
        AuthResponse authResponse = new AuthResponse(
                "access-token",
                "refresh-token",
                userInfo
        );

        when(authService.login(any(LoginRequest.class))).thenReturn(authResponse);

        MvcResult result = secureMockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andReturn();

        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");
        assertTrue(setCookieHeaders.stream().allMatch(h -> h.contains("Secure")));
    }

    @Test
    void cookiesHaveSameSiteAttribute() throws Exception {
        AuthResponse.UserInfo userInfo = new AuthResponse.UserInfo(
                java.util.UUID.randomUUID(),
                "John Doe",
                "john@example.com",
                com.spiceroute.feedback.domain.Role.OWNER,
                java.util.UUID.randomUUID(),
            false
        );
        AuthResponse authResponse = new AuthResponse(
                "access-token",
                "refresh-token",
                userInfo
        );

        when(authService.login(any(LoginRequest.class))).thenReturn(authResponse);

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andReturn();

        List<String> setCookieHeaders = result.getResponse().getHeaders("Set-Cookie");
        assertTrue(setCookieHeaders.stream().allMatch(h -> h.contains("SameSite")));
    }
}
