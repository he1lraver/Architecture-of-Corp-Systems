package edu.masters.ee;

import jakarta.annotation.Resource;
import jakarta.ejb.*;
import jakarta.jms.*;
import jakarta.mail.*;
import jakarta.mail.Session;
import jakarta.mail.internet.*;

import java.sql.*;
import java.sql.Connection;
import java.time.Instant;
import java.util.Properties;

import javax.sql.DataSource;

@MessageDriven(
        activationConfig = {
            @ActivationConfigProperty(
                    propertyName = "destinationLookup",
                    propertyValue = "java:/jms/topic/LibraryChanges"),
            @ActivationConfigProperty(
                    propertyName = "destinationType",
                    propertyValue = "jakarta.jms.Topic"),
            @ActivationConfigProperty(
                    propertyName = "subscriptionDurability",
                    propertyValue = "Durable"),
            @ActivationConfigProperty(
                    propertyName = "subscriptionName",
                    propertyValue = "library-notifications"),
            @ActivationConfigProperty(
                    propertyName = "clientID",
                    propertyValue = "library-notifications-client")
        })
public class NotificationListener implements MessageListener {
    @Resource(lookup = "java:/jdbc/LibraryDS")
    private DataSource dataSource;

    @Override
    public void onMessage(jakarta.jms.Message message) {
        try {
            ChangeEvent event = AuditListener.event(message);
            if (event == null || !event.needsNotification()) return;
            try (Connection connection = dataSource.getConnection();
                    PreparedStatement check =
                            connection.prepareStatement(
                                    "select count(*) from notification_log where event_id=?")) {
                check.setString(1, event.eventId());
                try (ResultSet rows = check.executeQuery()) {
                    rows.next();
                    if (rows.getInt(1) > 0) return;
                }
                Properties properties = new Properties();
                properties.setProperty(
                        "mail.smtp.host", System.getProperty("library.mail.host", "127.0.0.1"));
                properties.setProperty(
                        "mail.smtp.port", System.getProperty("library.mail.port", "11425"));
                properties.setProperty("mail.smtp.connectiontimeout", "5000");
                properties.setProperty("mail.smtp.timeout", "5000");
                properties.setProperty("mail.smtp.writetimeout", "5000");
                String recipient =
                        System.getProperty("library.mail.recipient", "librarian@library.test");
                if (recipient.isBlank() || recipient.length() > 160)
                    throw new IllegalArgumentException("Invalid recipient configuration");
                String subject = "Low book stock #" + event.entityId();
                MimeMessage mail = new MimeMessage(Session.getInstance(properties));
                mail.setFrom(
                        new InternetAddress(
                                System.getProperty(
                                        "library.mail.from", "notifications@library.test"),
                                true));
                mail.setRecipients(
                        jakarta.mail.Message.RecipientType.TO,
                        InternetAddress.parse(recipient, true));
                mail.setSubject(subject, "UTF-8");
                mail.setText(
                        "Осталось менее трёх экземпляров.\nСобытие: "
                                + event.eventId()
                                + "\n"
                                + event.data().getJsonObject("after"),
                        "UTF-8");
                Transport.send(mail);
                // - SMTP не участвует в JTA: после сбоя между send и commit повтор письма возможен.
                try (PreparedStatement insert =
                        connection.prepareStatement(
                                "insert into notification_log values(?,?,?,?)")) {
                    insert.setString(1, event.eventId());
                    insert.setString(2, recipient);
                    insert.setString(3, subject);
                    insert.setString(4, Instant.now().toString());
                    insert.executeUpdate();
                }
            }
        } catch (Exception e) {
            throw new EJBException(e);
        }
    }
}
