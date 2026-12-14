
package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.common.ApiException;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "Auth", description = "Register, login, refresh, logout and email verification")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthCookieService authCookieService;

    public AuthController(
            AuthService authService,
            AuthCookieService authCookieService
    ) {
        this.authService = authService;
        this.authCookieService = authCookieService;
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken csrfToken) {
        return Map.of("token", csrfToken.getToken());
    }

    @PostMapping("/register-owner")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<AuthResponse.UserInfo> register(
            @Valid @RequestBody RegisterRequest req,
            HttpServletRequest request
    ) {
        AuthResponse response = authService.registerOwner(
                req,
                request.getRemoteAddr()
        );

        HttpHeaders headers = new HttpHeaders();

        if (response.accessToken() != null && response.refreshToken() != null) {
            authCookieService.addAuthCookies(
                    headers,
                    response.accessToken(),
                    response.refreshToken()
            );
        }

        return ResponseEntity.status(HttpStatus.CREATED)
                .headers(headers)
                .body(response.user());
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse.UserInfo> login(
            @Valid @RequestBody LoginRequest req
    ) {
        AuthResponse response = authService.login(req);

        HttpHeaders headers = new HttpHeaders();
        authCookieService.addAuthCookies(
                headers,
                response.accessToken(),
                response.refreshToken()
        );

        return ResponseEntity.ok()
                .headers(headers)
                .body(response.user());
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Void> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest req
    ) {
        authService.verifyEmail(req.token());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<Void> resendVerification(
            @Valid @RequestBody ResendVerificationRequest req
    ) {
        authService.resendVerificationEmail(req.email());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.OK)
    public ResponseEntity<Void> requestPasswordReset(
            @Valid @RequestBody ForgotPasswordRequest req,
            HttpServletRequest request
    ) {
        authService.requestPasswordReset(req.email(), request.getRemoteAddr());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.OK)
    public ResponseEntity<Void> resetPassword(
            @Valid @RequestBody ResetPasswordRequest req
    ) {
        authService.resetPassword(req.token(), req.newPassword());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/change-password")
    public ResponseEntity<Void> changePassword(
            @Valid @RequestBody ChangePasswordRequest req
    ) {
        authService.changePassword(
                req.currentPassword(),
                req.newPassword()
        );

        // Password change revokes all refresh tokens, so clear this browser's cookies too.
        HttpHeaders headers = new HttpHeaders();
        authCookieService.clearAuthCookies(headers);

        return ResponseEntity.noContent()
                .headers(headers)
                .build();
    }

    @GetMapping("/sessions")
    public ResponseEntity<java.util.List<AuthService.SessionInfo>> sessions(
            @CookieValue(name = "refreshToken", required = false)
            String refreshToken
    ) {
        return ResponseEntity.ok(authService.getActiveSessions(refreshToken));
    }

    @PostMapping("/sessions/revoke-others")
    public ResponseEntity<Map<String, Integer>> revokeOtherSessions(
            @CookieValue(name = "refreshToken", required = false)
            String refreshToken
    ) {
        int revoked = authService.revokeOtherSessions(refreshToken);
        return ResponseEntity.ok(Map.of("revokedCount", revoked));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse.UserInfo> refresh(
            @CookieValue(name = "refreshToken", required = false)
            String refreshToken
    ) {
        if (refreshToken == null || refreshToken.isBlank()) {
            HttpHeaders headers = new HttpHeaders();
            authCookieService.clearAuthCookies(headers);

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .headers(headers)
                    .build();
        }

        final AuthResponse response;

        try {
            response = authService.refresh(
                    new RefreshRequest(refreshToken)
            );
        } catch (ApiException ex) {
            if (ex.getStatus() == HttpStatus.UNAUTHORIZED) {
                HttpHeaders headers = new HttpHeaders();
                authCookieService.clearAuthCookies(headers);

                return ResponseEntity.status(ex.getStatus())
                        .headers(headers)
                        .build();
            }

            throw ex;
        }

        HttpHeaders headers = new HttpHeaders();
        authCookieService.addAuthCookies(
                headers,
                response.accessToken(),
                response.refreshToken()
        );

        return ResponseEntity.ok()
                .headers(headers)
                .body(response.user());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = "refreshToken", required = false)
            String refreshToken
    ) {
        HttpHeaders headers = new HttpHeaders();

        try {
            authService.logout(refreshToken);
        } finally {
            authCookieService.clearAuthCookies(headers);
        }

        return ResponseEntity.noContent()
                .headers(headers)
                .build();
    }

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank String newPassword
    ) {}

    public record VerifyEmailRequest(
            @NotBlank String token
    ) {}

    public record ResendVerificationRequest(
            @NotBlank @Email String email
    ) {}

    public record ForgotPasswordRequest(
            @NotBlank @Email String email
    ) {}

    public record ResetPasswordRequest(
            @NotBlank String token,
            @NotBlank String newPassword
    ) {}
}
