
package com.spiceroute.feedback.auth;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AuthCookieServiceTest {

    @Test
    void addAuthCookiesShouldSetSecureProductionAttributes() {
        AuthCookieService service = new AuthCookieService(
                true, "Strict", 15, 7
        );

        HttpHeaders headers = new HttpHeaders();

        service.addAuthCookies(headers, "access-value", "refresh-value");

        List<String> cookies = headers.get(HttpHeaders.SET_COOKIE);

        assertNotNull(cookies);
        assertEquals(2, cookies.size());

        String accessCookie = cookies.get(0);
        String refreshCookie = cookies.get(1);

        assertTrue(accessCookie.contains("accessToken=access-value"));
        assertTrue(accessCookie.contains("Max-Age=900"));
        assertTrue(accessCookie.contains("Path=/"));
        assertTrue(accessCookie.contains("HttpOnly"));
        assertTrue(accessCookie.contains("Secure"));
        assertTrue(accessCookie.contains("SameSite=Strict"));

        assertTrue(refreshCookie.contains("refreshToken=refresh-value"));
        assertTrue(refreshCookie.contains("Max-Age=604800"));
        assertTrue(refreshCookie.contains("Path=/"));
        assertTrue(refreshCookie.contains("HttpOnly"));
        assertTrue(refreshCookie.contains("Secure"));
        assertTrue(refreshCookie.contains("SameSite=Strict"));
    }

    @Test
    void addAuthCookiesShouldNotSetSecureForLocalDevelopment() {
        AuthCookieService service = new AuthCookieService(
                false, "Strict", 15, 7
        );

        HttpHeaders headers = new HttpHeaders();

        service.addAuthCookies(headers, "access-value", "refresh-value");

        List<String> cookies = headers.get(HttpHeaders.SET_COOKIE);

        assertNotNull(cookies);
        assertEquals(2, cookies.size());

        for (String cookie : cookies) {
            assertTrue(cookie.contains("HttpOnly"));
            assertTrue(cookie.contains("SameSite=Strict"));
            assertTrue(cookie.contains("Path=/"));
            assertFalse(cookie.contains("Secure"));
        }
    }

    @Test
    void clearAuthCookiesShouldExpireBothCookies() {
        AuthCookieService service = new AuthCookieService(
                true, "Strict", 15, 7
        );

        HttpHeaders headers = new HttpHeaders();

        service.clearAuthCookies(headers);

        List<String> cookies = headers.get(HttpHeaders.SET_COOKIE);

        assertNotNull(cookies);
        assertEquals(2, cookies.size());

        for (String cookie : cookies) {
            assertTrue(cookie.contains("Max-Age=0"));
            assertTrue(cookie.contains("Path=/"));
            assertTrue(cookie.contains("HttpOnly"));
            assertTrue(cookie.contains("Secure"));
            assertTrue(cookie.contains("SameSite=Strict"));
        }

        assertTrue(cookies.get(0).startsWith("accessToken="));
        assertTrue(cookies.get(1).startsWith("refreshToken="));
    }
}
