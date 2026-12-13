package com.superhumans.equipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.superhumans.exception.BadRequestException;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessagePreparator;

/**
 * #537: the one manual test letter. Exercises the real MimeMessage preparation
 * so recipient, copies, encoded display name, test prefix and exact UTF-8 body
 * are verified without a network transport.
 */
class EquipmentNotificationMailServiceTest {

    private static final String FROM = "equipment@example.org";
    private static final EquipmentNotificationService.Letter LETTER =
            new EquipmentNotificationService.Letter(
                    "Несправність обладнання — Апарат",
                    "Тестова кімната 961 · Апарат\nПеревірку проведено 06.12.2026 09:00 (Київ)");

    private JavaMailSender sender;
    private ObjectProvider<JavaMailSender> provider;
    private AtomicReference<MimeMessage> captured;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        sender = mock(JavaMailSender.class);
        provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        captured = new AtomicReference<>();
        doAnswer(invocation -> {
            MimeMessagePreparator preparator = invocation.getArgument(0);
            MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
            preparator.prepare(message);
            captured.set(message);
            return null;
        }).when(sender).send(any(MimeMessagePreparator.class));
    }

    @Test
    void sendsExactlyOneUtf8LetterWithTheEncodedDisplayName() throws Exception {
        EquipmentNotificationMailService service =
                new EquipmentNotificationMailService(provider, FROM);

        service.send(LETTER, "recipient@example.org");

        MimeMessage message = captured.get();
        assertThat(message).isNotNull();
        assertThat(message.getAllRecipients()).hasSize(1);
        assertThat(message.getAllRecipients()[0]).isInstanceOf(InternetAddress.class);
        InternetAddress to = (InternetAddress) message.getAllRecipients()[0];
        assertThat(to.getAddress()).isEqualTo("recipient@example.org");
        assertThat(message.getRecipients(Message.RecipientType.CC)).isNull();
        assertThat(message.getRecipients(Message.RecipientType.BCC)).isNull();
        assertThat(message.getSubject()).isEqualTo("[Тест] " + LETTER.subject());
        assertThat(message.getFrom()).hasSize(1);
        InternetAddress from = (InternetAddress) message.getFrom()[0];
        assertThat(from.getAddress()).isEqualTo(FROM);
        assertThat(from.getPersonal()).isEqualTo("Superhumans · Обладнання");
        assertThat(message.getContent()).isEqualTo(LETTER.body());
    }

    @Test
    void rejectsAnyShapeThatIsNotExactlyOneBareMailbox() {
        assertThatThrownBy(() -> EquipmentNotificationMailService.recipient(null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> EquipmentNotificationMailService.recipient(" "))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> EquipmentNotificationMailService
                .recipient("one@example.org, two@example.org"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> EquipmentNotificationMailService
                .recipient("Name <one@example.org>"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> EquipmentNotificationMailService
                .recipient("group:one@example.org, two@example.org;"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> EquipmentNotificationMailService
                .recipient("one@example.org two@example.org"))
                .isInstanceOf(BadRequestException.class);
        verify(sender, never()).send(any(MimeMessagePreparator.class));
    }

    @Test
    void reportsMissingConfigurationBeforeResolvingTheTransport() {
        EquipmentNotificationMailService service =
                new EquipmentNotificationMailService(provider, " ");

        assertThatThrownBy(() -> service.send(LETTER, "recipient@example.org"))
                .isInstanceOf(MailNotConfiguredException.class);
        verify(provider, never()).getIfAvailable();
        verify(sender, never()).send(any(MimeMessagePreparator.class));
    }

    @Test
    void reportsAMissingTransportBeanAsNotConfigured() {
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> empty = mock(ObjectProvider.class);
        when(empty.getIfAvailable()).thenReturn(null);
        EquipmentNotificationMailService service =
                new EquipmentNotificationMailService(empty, FROM);

        assertThatThrownBy(() -> service.send(LETTER, "recipient@example.org"))
                .isInstanceOf(MailNotConfiguredException.class);
    }

    @Test
    void reportsANullSenderAsNotConfigured() {
        EquipmentNotificationMailService service =
                new EquipmentNotificationMailService(provider, null);

        assertThatThrownBy(() -> service.send(LETTER, "recipient@example.org"))
                .isInstanceOf(MailNotConfiguredException.class);
        verify(sender, never()).send(any(MimeMessagePreparator.class));
    }

    @Test
    void reportsAMalformedSenderAddressAsNotConfigured() {
        EquipmentNotificationMailService service =
                new EquipmentNotificationMailService(provider, "not-an-address");

        assertThatThrownBy(() -> service.send(LETTER, "recipient@example.org"))
                .isInstanceOf(MailNotConfiguredException.class);
        verify(sender, never()).send(any(MimeMessagePreparator.class));
    }

    @Test
    void reportsATransportFailureWithoutRetrying() {
        doThrow(new MailSendException("smtp down"))
                .when(sender).send(any(MimeMessagePreparator.class));
        EquipmentNotificationMailService service =
                new EquipmentNotificationMailService(provider, FROM);

        assertThatThrownBy(() -> service.send(LETTER, "recipient@example.org"))
                .isInstanceOf(MailDeliveryException.class);
        verify(sender).send(any(MimeMessagePreparator.class));
    }
}