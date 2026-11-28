package com.elitecart.backend.service;

public interface TransactionalEmailSender {
    void send(String from, String to, String subject, String html);
}
