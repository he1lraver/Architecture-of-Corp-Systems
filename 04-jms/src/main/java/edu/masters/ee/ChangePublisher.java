package edu.masters.ee;

import jakarta.annotation.Resource;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.jms.*;
import jakarta.json.*;

@ApplicationScoped
public class ChangePublisher {
    @Inject
    @JMSConnectionFactory("java:jboss/DefaultJMSConnectionFactory")
    private JMSContext context;

    @Resource(lookup = "java:/jms/topic/LibraryChanges")
    private Topic changes;

    public void publish(String op, String type, long id, JsonObject before, JsonObject after) {
        JsonObject data =
                Json.createObjectBuilder()
                        .add("before", before == null ? JsonValue.NULL : before)
                        .add("after", after == null ? JsonValue.NULL : after)
                        .build();
        ChangeEvent event = ChangeEvent.create(op, type, id, data);
        // - Управляемая connection factory включает отправку в JTA-транзакцию EJB.
        context.createProducer()
                .setDeliveryMode(DeliveryMode.PERSISTENT)
                .send(changes, event.encode());
    }
}
