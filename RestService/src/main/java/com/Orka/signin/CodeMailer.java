package com.Orka.signin;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class CodeMailer {
    private final JavaMailSender sender;
    private final String from;

    public CodeMailer(JavaMailSender sender, @Value("${orka.mail-from}") String from) {
        this.sender = sender;
        this.from = from;
    }

    public void send(String email, String code) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject(code + " is your Orka code");
        message.setText("""
                Your code to sign in to Orka is

                    %s

                It works once, for the next 10 minutes. If you did not ask for it, ignore this email:
                nobody can sign in without the code.
                """.formatted(code));
        try {
            sender.send(message);
        } catch (MailException e) {
            log.error("Could not send a sign-in code", e);
            throw new SignInException(HttpStatus.BAD_GATEWAY, "The email could not be sent. Try again in a moment.");
        }
    }
}
