package com.commercecore.backend.service;

import com.commercecore.backend.entity.User;

public interface EmailService {
    void sendVerificationEmail(User user, String verificationLink);
    void sendForgotPasswordEmail(User user, String resetLink);
    void sendOrderConfirmationEmail(User user, String orderNumber, String orderSummaryHtml);
    void sendOrderShippedEmail(String recipient, String orderNumber);
    void sendOrderDeliveredEmail(String recipient, String orderNumber);
}
