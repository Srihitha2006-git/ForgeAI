package com.forgeai.backend.service;

import com.forgeai.backend.entity.EmailVerification;
import com.forgeai.backend.entity.Role;
import com.forgeai.backend.entity.User;
import com.forgeai.backend.repository.EmailVerificationRepository;
import com.forgeai.backend.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class EmailVerificationService {

    private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);

    private static final Pattern BASIC_EMAIL_PATTERN = Pattern.compile("^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$");
    private static final Pattern GMAIL_EMAIL_PATTERN = Pattern.compile("^[a-zA-Z0-9._%+-]+@gmail\\.com$");

    private final EmailVerificationRepository emailVerificationRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${auth.email-verification.enabled:true}")
    private boolean emailVerificationEnabled;

    @Value("${auth.registration.gmail-only:true}")
    private boolean gmailOnly;

    @Value("${auth.otp.expiration-minutes:5}")
    private int expirationMinutes;

    @Value("${auth.otp.resend-cooldown-seconds:60}")
    private int resendCooldownSeconds;

    @Value("${auth.otp.max-attempts:5}")
    private int maxAttempts;

    @Value("${auth.otp.max-resends:5}")
    private int maxResends;

    @Autowired
    public EmailVerificationService(EmailVerificationRepository emailVerificationRepository,
                                    UserRepository userRepository,
                                    PasswordEncoder passwordEncoder,
                                    EmailService emailService) {
        this.emailVerificationRepository = emailVerificationRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
    }

    public boolean isEmailVerificationEnabled() {
        return emailVerificationEnabled;
    }

    public void setEmailVerificationEnabled(boolean emailVerificationEnabled) {
        this.emailVerificationEnabled = emailVerificationEnabled;
    }

    public boolean isGmailOnly() {
        return gmailOnly;
    }

    public void setGmailOnly(boolean gmailOnly) {
        this.gmailOnly = gmailOnly;
    }

    /**
     * Normalizes an email address by trimming whitespace and converting to lowercase.
     */
    public String normalizeEmail(String email) {
        if (email == null) return "";
        return email.trim().toLowerCase();
    }

    /**
     * Validates the email address according to standard format and Gmail-only policy.
     */
    public void validateEmail(String email) {
        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("Email is required.");
        }

        String normalized = normalizeEmail(email);

        if (!BASIC_EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Invalid email format.");
        }

        if (gmailOnly && !normalized.endsWith("@gmail.com")) {
            throw new IllegalArgumentException("Registration is restricted to @gmail.com email addresses.");
        }
    }

    /**
     * Initiates registration by generating an OTP, saving pending verification, and dispatching the email.
     */
    @Transactional
    public void initiateRegistration(String name, String email, String password) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Name is required.");
        }
        if (password == null || password.trim().isEmpty()) {
            throw new IllegalArgumentException("Password is required.");
        }
        if (password.trim().length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters long.");
        }

        validateEmail(email);
        String normalizedEmail = normalizeEmail(email);

        // Check if an active account already exists with this email
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new IllegalArgumentException("Email is already in use.");
        }

        // Generate 6-digit secure OTP
        String otp = generateOtp();
        String hashedOtp = passwordEncoder.encode(otp);
        String hashedPassword = passwordEncoder.encode(password.trim());
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(expirationMinutes);

        // Check if a pending verification already exists for this email
        Optional<EmailVerification> existingOpt = emailVerificationRepository.findTopByEmailAndVerifiedFalseOrderByCreatedAtDesc(normalizedEmail);
        EmailVerification verification;
        if (existingOpt.isPresent()) {
            verification = existingOpt.get();
            // Check cooldown if existing record was sent recently
            long secondsSinceLastSent = Duration.between(verification.getLastSentAt(), LocalDateTime.now()).getSeconds();
            if (secondsSinceLastSent < resendCooldownSeconds) {
                long remaining = resendCooldownSeconds - secondsSinceLastSent;
                throw new IllegalStateException("Please wait " + remaining + " seconds before requesting a new verification code.");
            }
            verification.setName(name.trim());
            verification.setPasswordHash(hashedPassword);
            verification.setOtpHash(hashedOtp);
            verification.setExpiresAt(expiresAt);
            verification.setAttemptCount(0);
            verification.setLastSentAt(LocalDateTime.now());
            verification.setResendCount(verification.getResendCount() + 1);
        } else {
            verification = new EmailVerification(normalizedEmail, name.trim(), hashedPassword, hashedOtp, expiresAt);
        }

        emailVerificationRepository.save(verification);

        // Send OTP email via SMTP
        emailService.sendOtpEmail(normalizedEmail, otp, expirationMinutes);
    }

    /**
     * Verifies the submitted OTP, creates the active User account, and returns the newly registered User.
     */
    @Transactional
    public User verifyOtpAndRegister(String email, String otp) {
        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("Email is required.");
        }
        if (otp == null || otp.trim().isEmpty()) {
            throw new IllegalArgumentException("OTP code is required.");
        }

        String normalizedEmail = normalizeEmail(email);
        String cleanOtp = otp.trim();

        // Check if email is already registered in users table
        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new IllegalArgumentException("Email is already verified and registered.");
        }

        Optional<EmailVerification> verificationOpt = emailVerificationRepository.findTopByEmailAndVerifiedFalseOrderByCreatedAtDesc(normalizedEmail);
        if (verificationOpt.isEmpty()) {
            throw new IllegalArgumentException("No pending verification found for this email. Please submit the registration form first.");
        }

        EmailVerification verification = verificationOpt.get();

        // 1. Check expiration
        if (LocalDateTime.now().isAfter(verification.getExpiresAt())) {
            throw new IllegalArgumentException("Verification code has expired. Please request a new OTP.");
        }

        // 2. Check maximum attempts
        if (verification.getAttemptCount() >= maxAttempts) {
            throw new IllegalArgumentException("Maximum verification attempts exceeded. Please request a new OTP.");
        }

        // 3. Verify OTP
        boolean matches = passwordEncoder.matches(cleanOtp, verification.getOtpHash());
        if (!matches) {
            int newAttempts = verification.getAttemptCount() + 1;
            verification.setAttemptCount(newAttempts);
            emailVerificationRepository.save(verification);
            int remaining = Math.max(0, maxAttempts - newAttempts);
            if (remaining > 0) {
                throw new IllegalArgumentException("Invalid OTP code. " + remaining + " attempts remaining.");
            } else {
                throw new IllegalArgumentException("Maximum verification attempts exceeded. Please request a new OTP.");
            }
        }

        // 4. Mark verified and create active User
        verification.setVerified(true);
        emailVerificationRepository.save(verification);

        User newUser = new User(
                verification.getName(),
                verification.getEmail(),
                verification.getPasswordHash(),
                Role.CUSTOMER
        );
        User savedUser = userRepository.save(newUser);
        log.info("Successfully verified email and registered active user id={} email={}", savedUser.getId(), savedUser.getEmail());

        return savedUser;
    }

    /**
     * Resends a fresh OTP to the pending email subject to cooldown and max resend limits.
     */
    @Transactional
    public void resendOtp(String email) {
        if (email == null || email.trim().isEmpty()) {
            throw new IllegalArgumentException("Email is required.");
        }

        String normalizedEmail = normalizeEmail(email);

        if (userRepository.findByEmail(normalizedEmail).isPresent()) {
            throw new IllegalArgumentException("Email is already registered. Please sign in.");
        }

        Optional<EmailVerification> verificationOpt = emailVerificationRepository.findTopByEmailAndVerifiedFalseOrderByCreatedAtDesc(normalizedEmail);
        if (verificationOpt.isEmpty()) {
            throw new IllegalArgumentException("No pending registration found for this email. Please register first.");
        }

        EmailVerification verification = verificationOpt.get();

        // Check cooldown
        long secondsSinceLast = Duration.between(verification.getLastSentAt(), LocalDateTime.now()).getSeconds();
        if (secondsSinceLast < resendCooldownSeconds) {
            long remaining = resendCooldownSeconds - secondsSinceLast;
            throw new IllegalStateException("Please wait " + remaining + " seconds before requesting a new verification code.");
        }

        // Check resend limits
        if (verification.getResendCount() >= maxResends) {
            throw new IllegalStateException("Maximum OTP resend limit reached. Please restart registration.");
        }

        String otp = generateOtp();
        verification.setOtpHash(passwordEncoder.encode(otp));
        verification.setExpiresAt(LocalDateTime.now().plusMinutes(expirationMinutes));
        verification.setAttemptCount(0);
        verification.setLastSentAt(LocalDateTime.now());
        verification.setResendCount(verification.getResendCount() + 1);

        emailVerificationRepository.save(verification);
        emailService.sendOtpEmail(normalizedEmail, otp, expirationMinutes);
        log.info("Resent OTP verification email to {}", normalizedEmail);
    }

    /**
     * Checks if there is a pending unverified registration for the given email.
     */
    public boolean hasPendingVerification(String email) {
        if (email == null) return false;
        String normalizedEmail = normalizeEmail(email);
        return emailVerificationRepository.existsByEmailAndVerifiedFalse(normalizedEmail);
    }

    private String generateOtp() {
        int code = 100000 + secureRandom.nextInt(900000);
        return String.valueOf(code);
    }
}
