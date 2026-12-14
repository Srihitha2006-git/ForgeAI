package com.forgeai.backend.controller;

import com.forgeai.backend.config.JwtUtil;
import com.forgeai.backend.dto.LoginRequest;
import com.forgeai.backend.dto.LoginResponse;
import com.forgeai.backend.dto.RegisterRequest;
import com.forgeai.backend.dto.RegisterResponse;
import com.forgeai.backend.dto.ResendOtpRequest;
import com.forgeai.backend.dto.VerifyEmailRequest;
import com.forgeai.backend.entity.Role;
import com.forgeai.backend.entity.User;
import com.forgeai.backend.repository.UserRepository;
import com.forgeai.backend.service.EmailVerificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerificationService;

    @Autowired
    public AuthController(UserRepository userRepository,
                          PasswordEncoder passwordEncoder,
                          EmailVerificationService emailVerificationService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailVerificationService = emailVerificationService;
    }

    /**
     * Public user registration endpoint.
     * When email verification is enabled, validates fields, checks duplicates, generates a secure 6-digit OTP,
     * and sends it to the submitted Gmail address.
     */
    @PostMapping("/register")
    public ResponseEntity<?> registerUser(@RequestBody RegisterRequest request) {
        if (request == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Request body cannot be empty."));
        }
        if (request.getName() == null || request.getName().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Name is required."));
        }
        if (request.getEmail() == null || request.getEmail().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Email is required."));
        }
        if (request.getPassword() == null || request.getPassword().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Password is required."));
        }

        // When Email Verification is enabled, initiate verification flow
        if (emailVerificationService.isEmailVerificationEnabled()) {
            try {
                emailVerificationService.initiateRegistration(request.getName(), request.getEmail(), request.getPassword());
                Map<String, Object> response = new HashMap<>();
                response.put("message", "Verification code sent to your Gmail address.");
                response.put("email", emailVerificationService.normalizeEmail(request.getEmail()));
                response.put("otpRequired", true);
                response.put("expiresInSeconds", 300);
                return ResponseEntity.ok(response);
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
            } catch (IllegalStateException e) {
                if (e.getMessage() != null && e.getMessage().contains("Please wait")) {
                    return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(createErrorResponse(e.getMessage()));
                }
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse(e.getMessage()));
            } catch (Exception e) {
                Throwable cause = e;
                while (cause != null) {
                    if (cause instanceof IllegalStateException) {
                        if (cause.getMessage() != null && cause.getMessage().contains("Please wait")) {
                            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(createErrorResponse(cause.getMessage()));
                        }
                        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse(cause.getMessage()));
                    }
                    if (cause.getMessage() != null && (cause.getMessage().contains("SMTP") || cause.getMessage().contains("verification email"))) {
                        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse(cause.getMessage()));
                    }
                    cause = cause.getCause();
                }
                return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                        .body(createErrorResponse(e.getMessage() != null ? e.getMessage() : "Failed to initiate registration."));
            }
        }

        // Legacy / Direct registration fallback (when verification is disabled)
        String normalizedEmail = emailVerificationService.normalizeEmail(request.getEmail());
        try {
            emailVerificationService.validateEmail(normalizedEmail);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        }

        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Email is already in use."));
        }

        String hashedPassword = passwordEncoder.encode(request.getPassword().trim());
        User user = new User(request.getName().trim(), normalizedEmail, hashedPassword, Role.CUSTOMER);
        User savedUser = userRepository.save(user);

        String token = JwtUtil.generateToken(savedUser.getId(), savedUser.getEmail(), savedUser.getRole().name());
        RegisterResponse response = new RegisterResponse(
                savedUser.getId(),
                savedUser.getName(),
                savedUser.getEmail(),
                "User registered successfully.",
                token,
                savedUser.getRole().name()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Verifies the 6-digit OTP code, creates the active User account, and returns authentication JWT.
     */
    @PostMapping("/verify-email")
    public ResponseEntity<?> verifyEmail(@RequestBody VerifyEmailRequest request) {
        if (request == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Request body cannot be empty."));
        }
        if (request.getEmail() == null || request.getEmail().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Email is required."));
        }
        if (request.getOtp() == null || request.getOtp().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Verification code is required."));
        }

        try {
            User user = emailVerificationService.verifyOtpAndRegister(request.getEmail(), request.getOtp());
            String token = JwtUtil.generateToken(user.getId(), user.getEmail(), user.getRole().name());
            RegisterResponse response = new RegisterResponse(
                    user.getId(),
                    user.getName(),
                    user.getEmail(),
                    "Email verified and registration completed successfully.",
                    token,
                    user.getRole().name()
            );
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(createErrorResponse("Verification failed: " + e.getMessage()));
        }
    }

    /**
     * Resends a fresh 6-digit OTP code subject to rate limit cooldowns.
     */
    @PostMapping("/resend-otp")
    public ResponseEntity<?> resendOtp(@RequestBody ResendOtpRequest request) {
        if (request == null || request.getEmail() == null || request.getEmail().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Email is required."));
        }

        try {
            emailVerificationService.resendOtp(request.getEmail());
            Map<String, Object> response = new HashMap<>();
            response.put("message", "A new verification code has been sent to your Gmail address.");
            response.put("email", emailVerificationService.normalizeEmail(request.getEmail()));
            response.put("expiresInSeconds", 300);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(createErrorResponse(e.getMessage()));
        } catch (IllegalStateException e) {
            if (e.getMessage() != null && e.getMessage().contains("Please wait")) {
                return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(createErrorResponse(e.getMessage()));
            }
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(createErrorResponse(e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(createErrorResponse(e.getMessage() != null ? e.getMessage() : "Failed to resend verification code."));
        }
    }

    /**
     * Public user authentication endpoint. Rejects unverified accounts with 403 Forbidden.
     */
    @PostMapping("/login")
    public ResponseEntity<?> loginUser(@RequestBody LoginRequest request) {
        if (request == null) {
            return ResponseEntity.badRequest().body(createErrorResponse("Request body cannot be empty."));
        }
        if (request.getEmail() == null || request.getEmail().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Email is required."));
        }
        if (request.getPassword() == null || request.getPassword().trim().isEmpty()) {
            return ResponseEntity.badRequest().body(createErrorResponse("Password is required."));
        }

        String rawEmail = request.getEmail().trim();
        String normalizedEmail = emailVerificationService.normalizeEmail(rawEmail);

        // Find active user by normalized email or raw email
        Optional<User> optionalUser = userRepository.findByEmail(normalizedEmail);
        if (optionalUser.isEmpty()) {
            optionalUser = userRepository.findByEmail(rawEmail);
        }

        if (optionalUser.isEmpty()) {
            // Check if there is an unverified registration waiting for OTP verification
            if (emailVerificationService.hasPendingVerification(normalizedEmail)) {
                Map<String, Object> unverifiedError = new HashMap<>();
                unverifiedError.put("error", "Your email address has not been verified yet. Please complete OTP verification.");
                unverifiedError.put("unverified", true);
                unverifiedError.put("email", normalizedEmail);
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(unverifiedError);
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(createErrorResponse("Invalid email or password."));
        }

        User user = optionalUser.get();

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(createErrorResponse("Invalid email or password."));
        }

        Role userRole = user.getRole() != null ? user.getRole() : Role.CUSTOMER;
        String token = JwtUtil.generateToken(user.getId(), user.getEmail(), userRole.name());

        LoginResponse response = new LoginResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                "Login successful.",
                token,
                userRole.name()
        );

        return ResponseEntity.ok(response);
    }

    private Map<String, String> createErrorResponse(String message) {
        Map<String, String> errorMap = new HashMap<>();
        errorMap.put("error", message);
        return errorMap;
    }
}
