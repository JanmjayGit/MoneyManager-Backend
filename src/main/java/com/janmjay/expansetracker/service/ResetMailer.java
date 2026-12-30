package com.janmjay.expansetracker.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
public class ResetMailer {
    record Request(String email, String token) {
        @Override public String toString() { return "Password reset request"; }
    }

    private final EmailService mail;
    private final TaskExecutor executor;
    private final String frontend;

    public ResetMailer(EmailService mail, @Qualifier("applicationTaskExecutor") TaskExecutor executor,
                       @Value("${money.manager.frontend.url}") String frontend) {
        this.mail = mail;
        this.executor = executor;
        this.frontend = frontend.replaceFirst("/+$", "");
    }

    @TransactionalEventListener
    public void send(Request request) {
        executor.execute(() -> {
            String link = frontend + "/reset-password#token=" + request.token();
            try {
                mail.sendEmail(request.email(), "Reset your MoneyManager password",
                        "Choose a new password using this single-use link within 15 minutes:\n" +
                        link + "\n\nIf you didn’t request this, ignore this email.");
            } catch (RuntimeException ex) {
                log.warn("Password reset email delivery failed ({})", ex.getClass().getSimpleName());
            }
        });
    }
}
