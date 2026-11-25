package edu.masters.ee;

import edu.masters.domain.*;

import jakarta.ejb.Stateless;
import jakarta.inject.Inject;
import jakarta.json.*;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.List;

// - Изменение сущности и отправка JMS-события выполняются в одной транзакции EJB.
@Stateless
public class LibraryService {
    @PersistenceContext(unitName = "library")
    private EntityManager entityManager;

    @Inject private ChangePublisher publisher;

    public List<Author> authors() {
        return entityManager
                .createQuery("select a from Author a order by a.id", Author.class)
                .getResultList();
    }

    public List<Book> books() {
        return entityManager
                .createQuery("select b from Book b join fetch b.author order by b.id", Book.class)
                .getResultList();
    }

    public Author author(long id) {
        Author author = entityManager.find(Author.class, id);
        if (author == null) throw new LibraryException(404, "Автор не найден");
        return author;
    }

    public Book book(long id) {
        Book book = entityManager.find(Book.class, id);
        if (book == null) throw new LibraryException(404, "Книга не найдена");
        return book;
    }

    public Author saveAuthor(Long id, String name, String country, int birthYear) {
        try {
            name = Rules.text(name, 120, "Имя");
            country = Rules.text(country, 80, "Страна");
            Rules.year(birthYear);
        } catch (IllegalArgumentException e) {
            throw new LibraryException(400, e.getMessage());
        }
        Author author = id == null ? new Author() : author(id);
        JsonObject before = id == null ? null : snapshot(author);
        author.setName(name);
        author.setCountry(country);
        author.setBirthYear(birthYear);
        if (id == null) entityManager.persist(author);
        entityManager.flush();
        publisher.publish(
                id == null ? "INSERT" : "UPDATE",
                "Author",
                author.getId(),
                before,
                snapshot(author));
        return author;
    }

    public Book saveBook(
            Long id, String title, int year, BigDecimal price, int stock, long authorId) {
        try {
            title = Rules.text(title, 160, "Название");
            Rules.year(year);
            Rules.price(price);
            Rules.stock(stock);
        } catch (IllegalArgumentException e) {
            throw new LibraryException(400, e.getMessage());
        }
        Author author = author(authorId);
        Book book = id == null ? new Book() : book(id);
        JsonObject before = id == null ? null : snapshot(book);
        book.setTitle(title);
        book.setPublishedYear(year);
        book.setPrice(price);
        book.setStock(stock);
        book.setAuthor(author);
        if (id == null) entityManager.persist(book);
        entityManager.flush();
        publisher.publish(
                id == null ? "INSERT" : "UPDATE", "Book", book.getId(), before, snapshot(book));
        return book;
    }

    public void deleteAuthor(long id) {
        Author author = author(id);
        if (entityManager
                        .createQuery(
                                "select count(b) from Book b where b.author.id=:id", Long.class)
                        .setParameter("id", id)
                        .getSingleResult()
                > 0) throw new LibraryException(409, "Сначала удалите или перенесите книги автора");
        JsonObject before = snapshot(author);
        entityManager.remove(author);
        entityManager.flush();
        publisher.publish("DELETE", "Author", id, before, null);
    }

    public void deleteBook(long id) {
        Book book = book(id);
        JsonObject before = snapshot(book);
        entityManager.remove(book);
        entityManager.flush();
        publisher.publish("DELETE", "Book", id, before, null);
    }

    private JsonObject snapshot(Author author) {
        return Json.createObjectBuilder()
                .add("name", author.getName())
                .add("country", author.getCountry())
                .add("birthYear", author.getBirthYear())
                .build();
    }

    private JsonObject snapshot(Book book) {
        return Json.createObjectBuilder()
                .add("title", book.getTitle())
                .add("publishedYear", book.getPublishedYear())
                .add("price", book.getPrice())
                .add("stock", book.getStock())
                .add("authorId", book.getAuthor().getId())
                .build();
    }

    @SuppressWarnings("unchecked")
    public List<Object[]> audit() {
        return entityManager
                .createNativeQuery(
                        "select event_id, occurred_at, change_type, entity_type, entity_id, cast(details as varchar) from audit_log order by id desc")
                .setMaxResults(100)
                .getResultList();
    }
}
