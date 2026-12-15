package ru.yandex.practicum.mymarket.cart.service;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Захватывает одну строку корзины на время реактивной транзакции. */
@Component
public class CartLock {
    private final DatabaseClient database;

    public CartLock(DatabaseClient database) {
        this.database = database;
    }

    public Mono<Long> revision() {
        return database.sql("SELECT revision FROM cart_guard WHERE id = 1")
                .map((row, metadata) -> row.get("revision", Long.class)).one();
    }

    public Mono<Void> acquire() {
        return database.sql("UPDATE cart_guard SET revision = revision + 1 WHERE id = 1")
                .fetch().rowsUpdated().flatMap(updated -> updated == 1
                        ? Mono.<Void>empty() : Mono.error(new IllegalStateException("Не найдена строка блокировки корзины")));
    }
}
