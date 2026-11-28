package com.commercecore.backend.service.impl;

import com.commercecore.backend.service.TransactionalEmailSender;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.email", name = "provider", havingValue = "smtp", matchIfMissing = true)
public class SmtpTransactionalEmailSender implements TransactionalEmailSender {

    private final JavaMailSender mailSender;

    @Value("${app.email.from:${spring.mail.username}}")
    private String fromAddress;

    @Override
    public void send(String from, String to, String subject, String html) {
        MimeMessage message = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from != null && !from.isBlank() ? from : fromAddress);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);
            mailSender.send(message);
        } catch (MessagingException e) {
            throw new IllegalStateException("Could not compose transactional email", e);
        }
    }
}
