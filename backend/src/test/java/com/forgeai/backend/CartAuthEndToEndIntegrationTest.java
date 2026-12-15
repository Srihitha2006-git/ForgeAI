package com.forgeai.backend;

import com.forgeai.backend.dto.LoginRequest;
import com.forgeai.backend.dto.LoginResponse;
import com.forgeai.backend.entity.Role;
import com.forgeai.backend.entity.User;
import com.forgeai.backend.repository.CartRepository;
import com.forgeai.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class CartAuthEndToEndIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CartRepository cartRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private final List<User> createdUsers = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (User user : createdUsers) {
            cartRepository.findByUser(user).ifPresent(cartRepository::delete);
            userRepository.findById(user.getId()).ifPresent(userRepository::delete);
        }
        createdUsers.clear();
    }

    @Test
    @DisplayName("Newly logged-in customer without existing cart gets 200 OK on GET /api/cart")
    void newlyLoggedInCustomerWithoutCartGets200OnGetCart() {
        String email = "fresh_cart_user_" + System.currentTimeMillis() + "@gmail.com";
        String rawPassword = "Password123!";

        User user = new User("Fresh Cart User", email, passwordEncoder.encode(rawPassword), Role.CUSTOMER);
        user = userRepository.save(user);
        createdUsers.add(user);

        assertThat(cartRepository.findByUser(user)).isEmpty();

        ResponseEntity<LoginResponse> loginResponse = restTemplate.postForEntity(
                "/api/auth/login",
                new LoginRequest(email, rawPassword),
                LoginResponse.class
        );
        assertThat(loginResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(loginResponse.getBody()).isNotNull();
        String token = loginResponse.getBody().getToken();
        assertThat(token).isNotBlank();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);

        ResponseEntity<String> cartResponse = restTemplate.exchange(
                "/api/cart",
                HttpMethod.GET,
                entity,
                String.class
        );

        assertThat(cartResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cartResponse.getBody()).contains("\"items\"");
    }

    @Test
    @DisplayName("Newly logged-in admin without existing cart gets 200 OK on GET /api/cart")
    void newlyLoggedInAdminWithoutCartGets200OnGetCart() {
        String email = "fresh_admin_cart_" + System.currentTimeMillis() + "@gmail.com";
        String rawPassword = "AdminPassword123!";

        User admin = new User("Fresh Admin User", email, passwordEncoder.encode(rawPassword), Role.ADMIN);
        admin = userRepository.save(admin);
        createdUsers.add(admin);

        ResponseEntity<LoginResponse> loginResponse = restTemplate.postForEntity(
                "/api/auth/login",
                new LoginRequest(email, rawPassword),
                LoginResponse.class
        );
        assertThat(loginResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        String token = loginResponse.getBody().getToken();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        ResponseEntity<String> cartResponse = restTemplate.exchange(
                "/api/cart",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class
        );

        assertThat(cartResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("Unauthenticated GET /api/cart returns 401 Unauthorized")
    void unauthenticatedGetCartReturns401() {
        ResponseEntity<String> cartResponse = restTemplate.getForEntity("/api/cart", String.class);
        assertThat(cartResponse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("Invalid Bearer token on GET /api/cart returns 401 Unauthorized")
    void invalidTokenGetCartReturns401() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("invalid.jwt.token");

        ResponseEntity<String> cartResponse = restTemplate.exchange(
                "/api/cart",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class
        );

        assertThat(cartResponse.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
