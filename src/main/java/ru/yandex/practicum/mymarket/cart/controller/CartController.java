package ru.yandex.practicum.mymarket.cart.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.cart.web.CartCommand;
import ru.yandex.practicum.mymarket.cart.service.CartService;

@Controller
@RequestMapping("/cart/items")
public class CartController {
    private final CartService cart;
    public CartController(CartService cart) { this.cart = cart; }
    @GetMapping
    public Mono<String> getCart(Model model) {
        return cart.getCart().map(value -> {
            model.addAttribute("items", value.items()); model.addAttribute("total", value.total()); return "cart";
        });
    }
    @PostMapping
    public Mono<String> change(ServerWebExchange exchange) {
        return exchange.getFormData().flatMap(form -> {
            CartCommand command = CartCommand.from(form);
            return cart.changeItemCount(command.id(), command.action());
        }).thenReturn("redirect:/cart/items");
    }
}
