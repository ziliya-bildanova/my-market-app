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
import ru.yandex.practicum.mymarket.payment.CheckoutService;

@Controller
@RequestMapping("/cart/items")
public class CartController {
    private final CartService cart;
    private final CheckoutService checkout;
    public CartController(CartService cart, CheckoutService checkout) { this.cart = cart; this.checkout = checkout; }
    @GetMapping
    public Mono<String> getCart(Model model) {
        return cart.getCart().flatMap(value -> checkout.availability(value.total()).map(status -> {
            model.addAttribute("items", value.items()); model.addAttribute("total", value.total());
            model.addAttribute("checkout", status); return "cart";
        }));
    }
    @PostMapping
    public Mono<String> change(ServerWebExchange exchange) {
        return exchange.getFormData().flatMap(form -> {
            CartCommand command = CartCommand.from(form);
            return cart.changeItemCount(command.id(), command.action());
        }).thenReturn("redirect:/cart/items");
    }
}
