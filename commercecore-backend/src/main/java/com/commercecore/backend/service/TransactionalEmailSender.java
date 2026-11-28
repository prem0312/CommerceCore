package com.commercecore.backend.service;

public interface TransactionalEmailSender {
    void send(String from, String to, String subject, String html);
}
