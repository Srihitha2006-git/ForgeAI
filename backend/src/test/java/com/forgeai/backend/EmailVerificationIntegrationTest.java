package com.forgeai.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.forgeai.backend.dto.LoginRequest;
import com.forgeai.backend.dto.RegisterRequest;
import com.forgeai.backend.dto.ResendOtpRequest;
import com.forgeai.backend.dto.VerifyEmailRequest;
import com.forgeai.backend.entity.EmailVerification;
import com.forgeai.backend.entity.Role;
import com.forgeai.backend.entity.User;
import com.forgeai.backend.repository.EmailVerificationRepository;
import com.forgeai.backend.repository.UserRepository;
import com.forgeai.backend.service.EmailService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "auth.email-verification.enabled=true",
        "auth.registration.gmail-only=true",
        "auth.otp.expiration-minutes=5",
        "auth.otp.resend-cooldown-seconds=60",
        "auth.otp.max-attempts=5",
        "auth.otp.max-resends=5",
        "auth.email.test-mode=true"
})
public class EmailVerificationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EmailVerificationRepository emailVerificationRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EmailService emailService;

    private String testGmail;
    private final String testPassword = "Password123!";
    private final String testName = "Jane Doe";

    @BeforeEach
    void setUp() {
        emailService.clearTestState();
        testGmail = "testuser_" + System.currentTimeMillis() + "@gmail.com";
    }

    @AfterEach
    void tearDown() {
        emailService.setTestMode(true);
        emailService.clearTestState();
        if (testGmail != null) {
            userRepository.findByEmail(testGmail).ifPresent(userRepository::delete);
            emailVerificationRepository.findTopByEmailOrderByCreatedAtDesc(testGmail)
                    .ifPresent(emailVerificationRepository::delete);
        }
    }

    @Test
    @DisplayName("1. Valid Gmail registration initiates verification and dispatches OTP email")
    void testValidGmailRegistrationInitiatesVerification() throws Exception {
        RegisterRequest request = new RegisterRequest(testName, testGmail, testPassword);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.otpRequired", is(true)))
                .andExpect(jsonPath("$.email", is(testGmail)))
                .andExpect(jsonPath("$.message", containsString("Verification code sent")));

        // Verify email was dispatched
        assertThat(emailService.getSendCallCount()).isEqualTo(1);
        assertThat(emailService.getLastRecipientForTesting()).isEqualTo(testGmail);
        assertThat(emailService.getLastSentOtpForTesting()).hasSize(6);

        // Verify active user is NOT created yet
        assertThat(userRepository.findByEmail(testGmail)).isEmpty();

        // Verify pending record exists
        Optional<EmailVerification> pending = emailVerificationRepository.findTopByEmailAndVerifiedFalseOrderByCreatedAtDesc(testGmail);
        assertThat(pending).isPresent();
        assertThat(pending.get().getName()).isEqualTo(testName);
        assertThat(pending.get().isVerified()).isFalse();
    }

    @Test
    @DisplayName("2. Invalid email formats are rejected")
    void testInvalidEmailFormatsAreRejected() throws Exception {
        RegisterRequest request = new RegisterRequest(testName, "not-an-email", testPassword);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("Invalid email format")));

        assertThat(emailService.getSendCallCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("3. Non-Gmail domains are rejected when Gmail-only policy is enabled")
    void testNonGmailDomainsAreRejected() throws Exception {
        RegisterRequest request = new RegisterRequest(testName, "user@yahoo.com", testPassword);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("@gmail.com")));

        assertThat(emailService.getSendCallCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("4. Duplicate email registration is rejected")
    void testDuplicateEmailRegistrationIsRejected() throws Exception {
        // Pre-create an active user with this email
        User existingUser = new User(testName, testGmail, "hash", Role.CUSTOMER);
        userRepository.save(existingUser);

        RegisterRequest request = new RegisterRequest(testName, testGmail, testPassword);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("already in use")));

        assertThat(emailService.getSendCallCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("5. Correct OTP verifies the email and creates the active customer account")
    void testCorrectOtpVerifiesEmailAndCreatesAccount() throws Exception {
        // Step 1: Initiate registration
        RegisterRequest regRequest = new RegisterRequest(testName, testGmail, testPassword);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk());

        String capturedOtp = emailService.getLastSentOtpForTesting();
        assertThat(capturedOtp).isNotNull().hasSize(6);

        // Step 2: Verify OTP
        VerifyEmailRequest verifyRequest = new VerifyEmailRequest(testGmail, capturedOtp);
        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(verifyRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token", notNullValue()))
                .andExpect(jsonPath("$.email", is(testGmail)))
                .andExpect(jsonPath("$.role", is("CUSTOMER")));

        // Step 3: Verify active user now exists in DB
        Optional<User> activeUser = userRepository.findByEmail(testGmail);
        assertThat(activeUser).isPresent();
        assertThat(activeUser.get().getName()).isEqualTo(testName);
        assertThat(activeUser.get().getRole()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    @DisplayName("6. Incorrect and expired OTPs are rejected")
    void testIncorrectAndExpiredOtpsAreRejected() throws Exception {
        // Step 1: Initiate
        RegisterRequest regRequest = new RegisterRequest(testName, testGmail, testPassword);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk());

        // Step 2: Try incorrect OTP
        VerifyEmailRequest wrongOtpRequest = new VerifyEmailRequest(testGmail, "000000");
        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(wrongOtpRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("Invalid OTP code")));

        // Step 3: Expire the pending verification artificially
        EmailVerification pending = emailVerificationRepository.findTopByEmailAndVerifiedFalseOrderByCreatedAtDesc(testGmail).orElseThrow();
        pending.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        emailVerificationRepository.save(pending);

        // Step 4: Verify with any code -> should be rejected as expired
        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(wrongOtpRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("expired")));
    }

    @Test
    @DisplayName("7. Reused OTP is rejected")
    void testReusedOtpIsRejected() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(testName, testGmail, testPassword);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk());

        String capturedOtp = emailService.getLastSentOtpForTesting();
        assertThat(capturedOtp).isNotNull();

        // First verification -> succeeds
        VerifyEmailRequest verifyRequest = new VerifyEmailRequest(testGmail, capturedOtp);
        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(verifyRequest)))
                .andExpect(status().isCreated());

        // Reusing same OTP -> rejected
        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(verifyRequest)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error", containsString("already verified")));
    }

    @Test
    @DisplayName("8. OTP resend rate-limit cooldown is enforced")
    void testOtpResendCooldownIsEnforced() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(testName, testGmail, testPassword);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk());

        // Attempting resend immediately -> should be rejected with 429 Too Many Requests
        ResendOtpRequest resendRequest = new ResendOtpRequest(testGmail);
        mockMvc.perform(post("/api/auth/resend-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(resendRequest)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error", containsString("Please wait")));
    }

    @Test
    @DisplayName("9. Unverified accounts cannot log in")
    void testUnverifiedAccountCannotLogin() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(testName, testGmail, testPassword);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk());

        // Attempt login before verifying OTP -> rejected with 403 Forbidden
        LoginRequest loginRequest = new LoginRequest(testGmail, testPassword);
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.unverified", is(true)))
                .andExpect(jsonPath("$.error", containsString("not been verified")));
    }

    @Test
    @DisplayName("10. Verified users can log in using the existing JWT flow")
    void testVerifiedUserCanLogin() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(testName, testGmail, testPassword);
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isOk());

        String capturedOtp = emailService.getLastSentOtpForTesting();
        VerifyEmailRequest verifyRequest = new VerifyEmailRequest(testGmail, capturedOtp);
        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(verifyRequest)))
                .andExpect(status().isCreated());

        // Now login -> succeeds with 200 OK
        LoginRequest loginRequest = new LoginRequest(testGmail, testPassword);
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token", notNullValue()))
                .andExpect(jsonPath("$.email", is(testGmail)))
                .andExpect(jsonPath("$.role", is("CUSTOMER")));
    }

    @Test
    @DisplayName("11. Registration fails with error when SMTP is unconfigured and never pretends success")
    void testRegistrationFailsWhenSmtpNotConfiguredAndNotInTestMode() throws Exception {
        String origUser = emailService.getMailUsername();
        String origPass = emailService.getMailPassword();
        try {
            emailService.setMailUsername(null);
            emailService.setMailPassword(null);
            emailService.setTestMode(false);

            RegisterRequest request = new RegisterRequest(testName, testGmail, testPassword);
            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(request)))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.error", containsString("Gmail SMTP sender credentials are not configured")));

            // Active user MUST NOT be created
            assertThat(userRepository.findByEmail(testGmail)).isEmpty();
        } finally {
            emailService.setMailUsername(origUser);
            emailService.setMailPassword(origPass);
            emailService.setTestMode(true);
        }
    }

    @Test
    @DisplayName("12. Syntactically valid Gmail addresses with pluses and dots are accepted")
    void testSyntacticallyValidGmailWithTagsAndDotsIsAccepted() throws Exception {
        String complexGmail = "test.user+tag_" + System.currentTimeMillis() + "@gmail.com";
        RegisterRequest request = new RegisterRequest(testName, complexGmail, testPassword);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.otpRequired", is(true)))
                .andExpect(jsonPath("$.email", is(complexGmail.toLowerCase())));

        assertThat(emailService.getSendCallCount()).isEqualTo(1);

        // Cleanup
        emailVerificationRepository.findTopByEmailOrderByCreatedAtDesc(complexGmail.toLowerCase())
                .ifPresent(emailVerificationRepository::delete);
    }
}
