package ru.yandex.practicum.mymarket.cart.web;

import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ResponseStatusException;
import ru.yandex.practicum.mymarket.cart.dto.CartAction;

/** Единые правила проверки HTML-форм корзины. */
public record CartCommand(long id, CartAction action) {
    public static CartCommand from(MultiValueMap<String, String> form) {
        return new CartCommand(id(form.getFirst("id")), action(form));
    }

    public static long id(String value) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) return id;
        } catch (NumberFormatException ignored) { }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Идентификатор товара должен быть положительным числом");
    }

    public static CartAction action(MultiValueMap<String, String> form) {
        try {
            return CartAction.valueOf(form.getFirst("action"));
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неизвестное действие с корзиной", ex);
        }
    }
}
