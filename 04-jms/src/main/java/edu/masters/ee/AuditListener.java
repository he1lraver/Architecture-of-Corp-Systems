package edu.masters.ee;

import jakarta.annotation.Resource;
import jakarta.ejb.*;
import jakarta.jms.*;

import java.sql.*;
import java.sql.Connection;
import java.util.logging.Logger;

import javax.sql.DataSource;

// - Отдельная durable-подписка получает каждое изменение независимо от почтового слушателя.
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
                    propertyValue = "library-audit"),
            @ActivationConfigProperty(
                    propertyName = "clientID",
                    propertyValue = "library-audit-client")
        })
public class AuditListener implements MessageListener {
    @Resource(lookup = "java:/jdbc/LibraryDS")
    private DataSource dataSource;

    static final Logger LOG = Logger.getLogger("library.events");

    static ChangeEvent event(Message message) throws JMSException {
        if (!(message instanceof TextMessage text)) {
            LOG.warning("Rejected non-text event");
            return null;
        }
        try {
            return ChangeEvent.decode(text.getText());
        } catch (IllegalArgumentException e) {
            LOG.warning(e.getMessage());
            return null;
        }
    }

    @Override
    public void onMessage(Message message) {
        try {
            ChangeEvent e = event(message);
            if (e == null) return;
            try (Connection connection = dataSource.getConnection();
                    PreparedStatement statement =
                            connection.prepareStatement(
                                    "insert into audit_log(event_id,occurred_at,change_type,entity_type,entity_id,details) select ?,?,?,?,?,? where not exists(select 1 from audit_log where event_id=?)")) {
                statement.setString(1, e.eventId());
                statement.setString(2, e.occurredAt());
                statement.setString(3, e.operation());
                statement.setString(4, e.entityType());
                statement.setLong(5, e.entityId());
                statement.setString(6, e.data().toString());
                statement.setString(7, e.eventId());
                statement.executeUpdate();
            }
        } catch (JMSException | SQLException e) {
            throw new EJBException(e);
        }
    }
}
