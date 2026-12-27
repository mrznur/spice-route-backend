
package com.spiceroute.feedback.security;

import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.auth.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserRepository users;
    private final RestaurantRepository restaurants;

    public JwtAuthFilter(
            JwtService jwtService,
            UserRepository users,
            RestaurantRepository restaurants
    ) {
        this.jwtService = jwtService;
        this.users = users;
        this.restaurants = restaurants;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain
    ) throws ServletException, IOException {

        String accessToken = null;

        Cookie[] cookies = request.getCookies();

        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if ("accessToken".equals(cookie.getName())) {
                    accessToken = cookie.getValue();
                    break;
                }
            }
        }

        if (accessToken != null && !accessToken.isBlank()) {
            try {
                Claims claims = jwtService.parse(accessToken);

                if ("access".equals(claims.get("typ", String.class))) {
                    UUID userId = UUID.fromString(claims.getSubject());

                    User user = users.findById(userId).orElse(null);

                    if (user != null && user.isActive() && canAccessRestaurant(user)) {
                        if (user.isMustChangePassword() && !isAllowedDuringPasswordChange(request)) {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType("application/json");
                            response.getWriter().write("{\"status\":403,\"error\":\"Password change required before accessing this resource\"}");
                            return;
                        }

                        AuthPrincipal principal = new AuthPrincipal(
                                user.getId(),
                                user.getEmail(),
                                user.getRole(),
                                user.getRestaurantId()
                        );

                        var authentication = new UsernamePasswordAuthenticationToken(
                                principal,
                                null,
                                List.of(new SimpleGrantedAuthority(
                                        "ROLE_" + principal.role().name()
                                ))
                        );

                        SecurityContextHolder.getContext().setAuthentication(authentication);
                    }
                }
            } catch (JwtException | IllegalArgumentException ex) {
                SecurityContextHolder.clearContext();
            }
        }

        chain.doFilter(request, response);
    }

    private boolean isAllowedDuringPasswordChange(HttpServletRequest request) {
        String path = request.getServletPath();
        if ("OPTIONS".equals(request.getMethod())) return true;
        if ("GET".equals(request.getMethod()) && "/api/auth/csrf".equals(path)) return true;
        if (!"POST".equals(request.getMethod())) return false;
        return "/api/auth/change-password".equals(path)
                || "/api/auth/logout".equals(path)
                || "/api/auth/refresh".equals(path);
    }

    private boolean canAccessRestaurant(User user) {
    if (user.getRole() == null) {
        return false;
    }

    if (user.getRole() == com.spiceroute.feedback.domain.Role.SUPER_ADMIN) {
        return user.getRestaurantId() == null;
    }

    if (user.getRestaurantId() == null) {
        return false;
    }

    Restaurant restaurant = restaurants.findById(user.getRestaurantId())
            .orElse(null);

    return restaurant != null
            && restaurant.getStatus() != RestaurantStatus.SUSPENDED;
    }
}
