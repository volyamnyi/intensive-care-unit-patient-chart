package com.superhumans.equipment;

import com.superhumans.exception.BadRequestException;
import jakarta.mail.Message;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeUtility;
import java.io.UnsupportedEncodingException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * One confirmed manual test letter. The sender component is optional: missing
 * SPRING_MAIL_USERNAME or a JavaMailSender bean yields 503 without affecting
 * the preview. Exactly one TO, no CC/BCC; the subject gets the "[Тест] "
 * prefix and the display name is encoded UTF-8.
 */
@Service
public class EquipmentNotificationMailService {

    private static final String DISPLAY_NAME = "Superhumans · Обладнання";

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final String from;

    public EquipmentNotificationMailService(ObjectProvider<JavaMailSender> mailSenderProvider,
                                            @Value("${spring.mail.username:}") String from) {
        this.mailSenderProvider = mailSenderProvider;
        this.from = from;
    }

    /** Validates exactly one bare mailbox for the manual test recipient. */
    public static String recipient(String input) {
        if (input == null) {
            throw new BadRequestException("Потрібна одна електронна адреса");
        }
        String email = input.strip();
        if (email.isEmpty() || email.chars().anyMatch(Character::isWhitespace)
                || email.contains(",")) {
            throw new BadRequestException("Потрібна одна електронна адреса");
        }
        try {
            InternetAddress address = new InternetAddress(email, true);
            address.validate();
            if (address.isGroup() || !email.equals(address.getAddress())) {
                throw new BadRequestException("Потрібна одна електронна адреса");
            }
        } catch (AddressException failure) {
            throw new BadRequestException("Потрібна одна електронна адреса");
        }
        return email;
    }

    public void send(EquipmentNotificationService.Letter letter, String recipient) {
        String email = recipient(recipient);
        String senderAddress = from == null ? "" : from.strip();
        if (senderAddress.isEmpty()) {
            throw new MailNotConfiguredException();
        }
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender == null) {
            throw new MailNotConfiguredException();
        }
        try {
            InternetAddress fromAddress = new InternetAddress(senderAddress, true);
            fromAddress.validate();
            InternetAddress to = new InternetAddress(email, true);
            String encodedName;
            try {
                encodedName = MimeUtility.encodeWord(DISPLAY_NAME, "UTF-8", "B");
            } catch (UnsupportedEncodingException failure) {
                throw new MailNotConfiguredException();
            }
            sender.send(message -> {
                message.setHeader("From", encodedName + " <" + fromAddress.getAddress() + ">");
                message.setRecipient(Message.RecipientType.TO, to);
                message.setSubject("[Тест] " + letter.subject(), "UTF-8");
                message.setText(letter.body(), "UTF-8");
            });
        } catch (AddressException failure) {
            throw new MailNotConfiguredException();
        } catch (MailException failure) {
            throw new MailDeliveryException(failure);
        }
    }
}