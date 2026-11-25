package edu.masters.ee;

import edu.masters.domain.Rules;

import jakarta.json.*;

import java.io.StringReader;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

// - Проверяет версию события и снимки сущности из JMS TextMessage.
public record ChangeEvent(
        String eventId,
        String occurredAt,
        String operation,
        String entityType,
        long entityId,
        JsonObject data) {
    public static ChangeEvent create(String operation, String entity, long id, JsonObject data) {
        return new ChangeEvent(
                UUID.randomUUID().toString(),
                Instant.now().toString(),
                operation,
                entity,
                id,
                data);
    }

    public String encode() {
        return Json.createObjectBuilder()
                .add("version", 1)
                .add("eventId", eventId)
                .add("occurredAt", occurredAt)
                .add("operation", operation)
                .add("entityType", entityType)
                .add("entityId", entityId)
                .add("data", data)
                .build()
                .toString();
    }

    public static ChangeEvent decode(String text) {
        if (text == null || text.length() > 65536)
            throw new IllegalArgumentException("Invalid event length");
        try (JsonReader reader = Json.createReader(new StringReader(text))) {
            JsonObject o = reader.readObject();
            if (o.getJsonNumber("version").intValueExact() != 1)
                throw new IllegalArgumentException("Unknown event version");
            String id = o.getString("eventId"), date = o.getString("occurredAt");
            if (!UUID.fromString(id).toString().equals(id))
                throw new IllegalArgumentException("Non-canonical event id");
            Instant.parse(date);
            String op = o.getString("operation"), type = o.getString("entityType");
            long entityId = o.getJsonNumber("entityId").longValueExact();
            if (!Set.of("INSERT", "UPDATE", "DELETE").contains(op)
                    || !Set.of("Author", "Book").contains(type)
                    || entityId <= 0)
                throw new IllegalArgumentException("Invalid operation/entity");
            JsonObject data = o.getJsonObject("data");
            if (data == null || !data.containsKey("before") || !data.containsKey("after"))
                throw new IllegalArgumentException("Snapshots required");
            if (op.equals("INSERT")) {
                if (!data.isNull("before"))
                    throw new IllegalArgumentException("INSERT before must be null");
                validateSnapshot(type, data.getJsonObject("after"));
            } else if (op.equals("DELETE")) {
                if (!data.isNull("after"))
                    throw new IllegalArgumentException("DELETE after must be null");
                validateSnapshot(type, data.getJsonObject("before"));
            } else {
                validateSnapshot(type, data.getJsonObject("before"));
                validateSnapshot(type, data.getJsonObject("after"));
            }
            return new ChangeEvent(id, date, op, type, entityId, data);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Invalid change event: " + ex.getMessage(), ex);
        }
    }

    private static void validateSnapshot(String type, JsonObject snapshot) {
        if (snapshot == null) throw new IllegalArgumentException("Snapshot required");
        if (type.equals("Book")) {
            Rules.text(snapshot.getString("title"), 160, "title");
            Rules.year(snapshot.getJsonNumber("publishedYear").intValueExact());
            Rules.price(snapshot.getJsonNumber("price").bigDecimalValue());
            Rules.stock(snapshot.getJsonNumber("stock").intValueExact());
            if (snapshot.getJsonNumber("authorId").longValueExact() <= 0)
                throw new IllegalArgumentException("Invalid authorId");
        } else {
            Rules.text(snapshot.getString("name"), 120, "name");
            Rules.text(snapshot.getString("country"), 80, "country");
            Rules.year(snapshot.getJsonNumber("birthYear").intValueExact());
        }
    }

    public boolean needsNotification() {
        return entityType.equals("Book")
                && !operation.equals("DELETE")
                && data.getJsonObject("after").getInt("stock") < 3;
    }
}
