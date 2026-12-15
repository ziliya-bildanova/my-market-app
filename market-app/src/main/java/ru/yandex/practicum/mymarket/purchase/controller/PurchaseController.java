package ru.yandex.practicum.mymarket.purchase.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.purchase.service.PurchaseService;
import ru.yandex.practicum.mymarket.payment.PaymentFailure;
import org.springframework.ui.Model;

@Controller
public class PurchaseController {
    private final PurchaseService purchases;
    public PurchaseController(PurchaseService purchases) { this.purchases = purchases; }
    @PostMapping("/buy")
    public Mono<String> buy(Model model) {
        return purchases.purchase().map(id -> "redirect:/orders/" + id + "?newOrder=true")
                .defaultIfEmpty("redirect:/cart/items")
                .onErrorResume(PaymentFailure.class, ex -> {
                    model.addAttribute("error", ex.getMessage());
                    return Mono.just("purchase-error");
                });
    }
}
