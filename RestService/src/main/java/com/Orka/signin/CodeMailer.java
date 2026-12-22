package com.Orka.signin;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import com.Orka.util.MailPage;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.javamail.MimeMessageHelper;
import java.util.List;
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
        String hint = "It works once, for the next 10 minutes. If you did not ask for it, ignore this email: nobody can sign in without the code.";
        MimeMessage message = sender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(email);
            helper.setSubject(code + " is your Orka code");
            helper.setText("Your code to sign in to Orka is\n\n    " + code + "\n\n" + hint + "\n",
                    MailPage.html("Your code to sign in", List.of(), code, null, null, hint));
        } catch (MessagingException e) {
            throw new IllegalStateException("The email could not be written", e);
        }
        try {
            sender.send(message);
        } catch (MailException e) {
            log.error("Could not send a sign-in code", e);
            throw new SignInException(HttpStatus.BAD_GATEWAY, "The email could not be sent. Try again in a moment.");
        }
    }
}
