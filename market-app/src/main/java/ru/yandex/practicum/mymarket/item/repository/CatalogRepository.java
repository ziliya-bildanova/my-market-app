package ru.yandex.practicum.mymarket.item.repository;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import ru.yandex.practicum.mymarket.item.dto.SortType;
import ru.yandex.practicum.mymarket.item.model.Item;

@Repository
public class CatalogRepository {
    private final DatabaseClient database;
    public CatalogRepository(DatabaseClient database) { this.database = database; }

    public Flux<Item> page(String pattern, SortType sort, long offset, int limit) {
        // ORDER BY собирается исключительно из фиксированного перечисления, пользовательский SQL сюда не попадает.
        String order = switch (sort) {
            case NO -> "id";
            case ALPHA -> "LOWER(title), id";
            case PRICE -> "price, id";
        };
        return database.sql("SELECT id, title, description, img_path, price FROM items "
                + "WHERE LOWER(title) LIKE :pattern ESCAPE '!' OR LOWER(description) LIKE :pattern ESCAPE '!' "
                + "ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .bind("pattern", pattern).bind("limit", limit).bind("offset", offset)
                .map((row, metadata) -> new Item(row.get("id", Long.class), row.get("title", String.class),
                        row.get("description", String.class), row.get("img_path", String.class),
                        row.get("price", Long.class))).all();
    }
}
