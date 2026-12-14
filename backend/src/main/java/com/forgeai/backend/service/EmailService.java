package com.forgeai.backend.service;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${spring.mail.password:}")
    private String mailPassword;

    @Value("${auth.email.test-mode:false}")
    private boolean testMode;

    @Autowired
    public EmailService(@Autowired(required = false) JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    /**
     * Checks if Gmail SMTP credentials are configured.
     */
    public boolean isConfigured() {
        return mailSender != null && StringUtils.hasText(mailUsername) && StringUtils.hasText(mailPassword);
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
     * Sends the 6-digit OTP verification email using Gmail SMTP.
     * Enforces real delivery; never pretends delivery succeeded if unconfigured or failed.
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
            log.error("Email verification failed: Gmail SMTP credentials are not configured on the backend (spring.mail.username or spring.mail.password is missing). Cannot send to {}", recipientEmail);
            throw new IllegalStateException("Gmail SMTP sender credentials are not configured on the backend. Please configure MAIL_USERNAME and MAIL_PASSWORD in backend/.env to send verification emails.");
        }

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(mailUsername, "ForgeAI Security");
            helper.setTo(recipientEmail);
            helper.setSubject("ForgeAI — Your Verification Code");

            String htmlBody = buildOtpEmailHtml(otp, expirationMinutes);
            helper.setText(htmlBody, true);

            mailSender.send(message);
            log.info("Successfully sent OTP verification email via Gmail SMTP to {}", recipientEmail);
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
                + "      &copy; 2026 ForgeAI Marketplace. All rights reserved."
                + "    </div>"
                + "  </div>"
                + "</body>"
                + "</html>";
    }
}
