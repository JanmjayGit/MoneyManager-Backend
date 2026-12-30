package com.janmjay.expansetracker.service;

import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;


@Slf4j
@Service
public class EmailService {

    private final JavaMailSender mailSender;
    private final String fromEmail;

    public EmailService(JavaMailSender mailSender,
                        @Value("${spring.mail.properties.mail.smtp.from}") String fromEmail) {
        this.mailSender = mailSender;
        this.fromEmail = fromEmail;
    }

    public void sendEmail(String to, String subject, String body) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromEmail);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(body);
        try {
            mailSender.send(message);
        } catch (MailAuthenticationException ex) {
            if (String.valueOf(ex.getMostSpecificCause().getMessage()).contains("525")) {
                log.error("SMTP access rejected (525). Check Brevo authorized IPs for this backend.");
            } else log.error("SMTP login rejected. Check BREVO_USERNAME (SMTP login) and BREVO_PASSWORD (active SMTP key).");
            throw ex;
        } catch (MailException ex) {
            log.error("Mail delivery failed ({}). Check SMTP connectivity and BREVO_EMAIL sender verification.",
                    ex.getClass().getSimpleName());
            throw ex;
        }
    }

    public void sendExcelAttachment(String to, String subject, String body, byte[] excelBytes, String filename) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true);
            helper.setFrom(fromEmail);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body);
            helper.addAttachment(filename, new ByteArrayResource(excelBytes));
            mailSender.send(message);
        } catch (Exception e) {
            throw new RuntimeException("Failed to send email with attachment: " + e.getMessage(), e);
        }
    }
}
