package com.forgeai.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);
    private static final String BREVO_API_URL = "https://api.brevo.com/v3/smtp/email";

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${spring.mail.password:}")
    private String mailPassword;

    @Value("${BREVO_API_KEY:}")
    private String brevoApiKey;

    @Value("${auth.email.test-mode:false}")
    private boolean testMode;

    public EmailService() {
    }

    @Autowired
    public EmailService(@Autowired(required = false) JavaMailSender mailSender) {
        // Kept for compatibility with any existing constructor calls/tests
    }

    /**
     * Checks if Brevo API key and sender email are configured.
     */
    public boolean isConfigured() {
        return StringUtils.hasText(brevoApiKey) && StringUtils.hasText(mailUsername);
    }

    public boolean isTestMode() {
        return testMode;
    }

    public void setTestMode(boolean testMode) {
        this.testMode = testMode;
    }

    public String getMailUsername() {
        return mailUsername;
    }

    public void setMailUsername(String mailUsername) {
        this.mailUsername = mailUsername;
    }

    public String getMailPassword() {
        return mailPassword;
    }

    public void setMailPassword(String mailPassword) {
        this.mailPassword = mailPassword;
    }

    public String getBrevoApiKey() {
        return brevoApiKey;
    }

    public void setBrevoApiKey(String brevoApiKey) {
        this.brevoApiKey = brevoApiKey;
    }

    // In-memory test inspection hooks for automated test verification
    private volatile String lastSentOtpForTesting;
    private volatile String lastRecipientForTesting;
    private volatile int sendCallCount = 0;

    public String getLastSentOtpForTesting() {
        return lastSentOtpForTesting;
    }

    public String getLastRecipientForTesting() {
        return lastRecipientForTesting;
    }

    public int getSendCallCount() {
        return sendCallCount;
    }

    public void clearTestState() {
        this.lastSentOtpForTesting = null;
        this.lastRecipientForTesting = null;
        this.sendCallCount = 0;
    }

    /**
     * Sends the 6-digit OTP verification email using Brevo's HTTPS API.
     * Note: Never logs the actual OTP code to ensure security.
     */
    public void sendOtpEmail(String recipientEmail, String otp, int expirationMinutes) {
        this.lastSentOtpForTesting = otp;
        this.lastRecipientForTesting = recipientEmail;
        this.sendCallCount++;

        if (testMode) {
            log.info("Email verification (test mode active): Recorded OTP dispatch for test inspection to {}", recipientEmail);
            return;
        }

        if (!isConfigured()) {
            log.error("Email verification failed: BREVO_API_KEY or MAIL_USERNAME is missing on the backend. Cannot send to {}", recipientEmail);
            throw new IllegalStateException("Email service credentials are not configured on the backend. Please configure BREVO_API_KEY and MAIL_USERNAME to send verification emails.");
        }

        try {
            String htmlBody = buildOtpEmailHtml(otp, expirationMinutes);

            Map<String, Object> payload = Map.of(
                    "sender", Map.of("name", "ForgeAI Security", "email", mailUsername),
                    "to", List.of(Map.of("email", recipientEmail)),
                    "subject", "ForgeAI — Your Verification Code",
                    "htmlContent", htmlBody
            );

            String requestBody = objectMapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(BREVO_API_URL))
                    .timeout(Duration.ofSeconds(15))
                    .header("accept", "application/json")
                    .header("api-key", brevoApiKey)
                    .header("content-type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.error("Brevo API returned HTTP {} for {}: {}", response.statusCode(), recipientEmail, response.body());
                throw new RuntimeException("Brevo API error (HTTP " + response.statusCode() + "): " + response.body());
            }

            log.info("Successfully sent OTP verification email via Brevo API to {}", recipientEmail);
        } catch (Exception e) {
            log.error("Failed to send OTP email to {}: {}", recipientEmail, e.getMessage());
            throw new RuntimeException("Failed to send verification email: " + e.getMessage(), e);
        }
    }

    private String buildOtpEmailHtml(String otp, int expirationMinutes) {
        return "<!DOCTYPE html>"
                + "<html>"
                + "<head><meta charset='UTF-8'></head>"
                + "<body style='font-family:-apple-system,BlinkMacSystemFont,\"Segoe UI\",Roboto,sans-serif;background-color:#0b0e14;color:#f8fafc;padding:30px 15px;margin:0;'>"
                + "  <div style='max-width:520px;margin:0 auto;background:#111827;border:1px solid #1f2937;border-radius:16px;padding:32px;box-shadow:0 10px 30px rgba(0,0,0,0.5);'>"
                + "    <div style='text-align:center;margin-bottom:24px;'>"
                + "      <h1 style='color:#ffffff;font-size:24px;margin:0 0 6px 0;letter-spacing:-0.5px;'>Forge<span style='color:#6366f1;'>AI</span></h1>"
                + "      <p style='color:#94a3b8;font-size:14px;margin:0;'>Registration Email Verification</p>"
                + "    </div>"
                + "    <div style='background:#1e293b;border:1px solid #334155;border-radius:12px;padding:24px;text-align:center;margin-bottom:24px;'>"
                + "      <p style='color:#cbd5e1;font-size:14px;margin:0 0 12px 0;'>Your 6-digit verification code is:</p>"
                + "      <div style='font-size:36px;font-weight:800;letter-spacing:10px;color:#818cf8;font-family:monospace;margin:10px 0;'>" + otp + "</div>"
                + "      <p style='color:#94a3b8;font-size:13px;margin:12px 0 0 0;'>This code expires in <strong>" + expirationMinutes + " minutes</strong>.</p>"
                + "    </div>"
                + "    <p style='color:#94a3b8;font-size:13px;line-height:1.5;margin:0 0 16px 0;'>"
                + "      Enter this code in ForgeAI to verify your Gmail address and activate your account. If you did not initiate this request, you can safely ignore this email."
                + "    </p>"
                + "    <div style='border-top:1px solid #1f2937;padding-top:16px;text-align:center;font-size:12px;color:#64748b;'>"
                + "      © 2026 ForgeAI Marketplace. All rights reserved."
                + "    </div>"
                + "  </div>"
                + "</body>"
                + "</html>";
    }
}