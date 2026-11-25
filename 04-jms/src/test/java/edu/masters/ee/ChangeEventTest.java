package edu.masters.ee;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.json.*;

import org.junit.jupiter.api.Test;

class ChangeEventTest {
    private JsonObject data(int stock) {
        return Json.createObjectBuilder().addNull("before").add("after", snapshot(stock)).build();
    }

    private JsonObject snapshot(int stock) {
        return Json.createObjectBuilder()
                .add("title", "Test")
                .add("stock", stock)
                .add("publishedYear", 2020)
                .add("price", new java.math.BigDecimal("19.50"))
                .add("authorId", 1)
                .build();
    }

    @Test
    void roundTrip() {
        ChangeEvent e = ChangeEvent.create("INSERT", "Book", 1, data(1));
        assertEquals(e, ChangeEvent.decode(e.encode()));
    }

    @Test
    void lowStockNotifies() {
        assertTrue(
                ChangeEvent.decode(
                                ChangeEvent.create(
                                                "UPDATE",
                                                "Book",
                                                1,
                                                Json.createObjectBuilder(data(2))
                                                        .add("before", snapshot(4))
                                                        .build())
                                        .encode())
                        .needsNotification());
    }

    @Test
    void normalStockDoesNotNotify() {
        assertFalse(
                ChangeEvent.decode(ChangeEvent.create("INSERT", "Book", 1, data(3)).encode())
                        .needsNotification());
    }

    @Test
    void invalidJsonRejected() {
        assertThrows(IllegalArgumentException.class, () -> ChangeEvent.decode("not json"));
    }

    @Test
    void incompleteSchemaRejected() {
        assertThrows(IllegalArgumentException.class, () -> ChangeEvent.decode("{}"));
    }

    @Test
    void invalidOperationRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> ChangeEvent.decode(ChangeEvent.create("READ", "Book", 1, data(2)).encode()));
    }

    @Test
    void negativeStockRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        ChangeEvent.decode(
                                ChangeEvent.create("INSERT", "Book", 1, data(-1)).encode()));
    }

    @Test
    void htmlEscaped() {
        assertEquals("&lt;script&gt;&quot;", edu.masters.view.Html.escape("<script>\""));
    }

    @Test
    void zeroStockNotifies() {
        assertTrue(
                ChangeEvent.decode(ChangeEvent.create("INSERT", "Book", 1, data(0)).encode())
                        .needsNotification());
    }

    @Test
    void deletionDoesNotNotify() {
        var d = Json.createObjectBuilder().add("before", snapshot(1)).addNull("after").build();
        assertFalse(
                ChangeEvent.decode(ChangeEvent.create("DELETE", "Book", 1, d).encode())
                        .needsNotification());
    }

    @Test
    void authorDoesNotNotify() {
        var a =
                Json.createObjectBuilder()
                        .add("name", "Test")
                        .add("country", "RU")
                        .add("birthYear", 1980)
                        .build();
        var d = Json.createObjectBuilder().addNull("before").add("after", a).build();
        assertFalse(
                ChangeEvent.decode(ChangeEvent.create("INSERT", "Author", 1, d).encode())
                        .needsNotification());
    }

    private void reject(String op, JsonObject d) {
        assertThrows(
                IllegalArgumentException.class,
                () -> ChangeEvent.decode(ChangeEvent.create(op, "Book", 1, d).encode()));
    }

    @Test
    void incompleteSnapshotRejected() {
        reject(
                "INSERT",
                Json.createObjectBuilder()
                        .addNull("before")
                        .add(
                                "after",
                                Json.createObjectBuilder().add("title", "Test").add("stock", 1))
                        .build());
    }

    @Test
    void updateNeedsBefore() {
        reject("UPDATE", data(2));
    }

    @Test
    void insertMustNotHaveBefore() {
        reject("INSERT", Json.createObjectBuilder(data(2)).add("before", snapshot(2)).build());
    }

    @Test
    void deleteMustNotHaveAfter() {
        reject("DELETE", Json.createObjectBuilder(data(2)).add("before", snapshot(2)).build());
    }

    @Test
    void fractionalStockRejected() {
        var s =
                Json.createObjectBuilder(snapshot(1))
                        .add("stock", new java.math.BigDecimal("1.5"))
                        .build();
        reject("INSERT", Json.createObjectBuilder().addNull("before").add("after", s).build());
    }

    @Test
    void fractionalVersionRejected() {
        var text =
                ChangeEvent.create("INSERT", "Book", 1, data(1))
                        .encode()
                        .replace("\"version\":1", "\"version\":1.5");
        assertThrows(IllegalArgumentException.class, () -> ChangeEvent.decode(text));
    }

    @Test
    void invalidPreviousSnapshotRejected() {
        reject("UPDATE", Json.createObjectBuilder(data(2)).add("before", snapshot(-1)).build());
    }

    @Test
    void nullAndOversizeRejected() {
        assertThrows(IllegalArgumentException.class, () -> ChangeEvent.decode(null));
        assertThrows(IllegalArgumentException.class, () -> ChangeEvent.decode("x".repeat(65537)));
    }

    @Test
    void wrongJmsTypeRejected() throws Exception {
        var m =
                (jakarta.jms.Message)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class[] {jakarta.jms.Message.class},
                                (p, method, a) -> null);
        assertNull(AuditListener.event(m));
    }

    @Test
    void invalidJmsBodyRejected() throws Exception {
        var m =
                (jakarta.jms.TextMessage)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class[] {jakarta.jms.TextMessage.class},
                                (p, method, a) -> "not json");
        assertNull(AuditListener.event(m));
    }
}
