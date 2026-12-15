package ru.yandex.practicum.mymarket;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.test.StepVerifier;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import ru.yandex.practicum.mymarket.cart.dto.CartAction;
import ru.yandex.practicum.mymarket.cart.model.CartItem;
import ru.yandex.practicum.mymarket.cart.repository.CartItemRepository;
import ru.yandex.practicum.mymarket.cart.service.CartService;
import ru.yandex.practicum.mymarket.item.model.Item;
import ru.yandex.practicum.mymarket.item.cache.ItemCache;
import ru.yandex.practicum.mymarket.payment.PaymentGateway;
import ru.yandex.practicum.mymarket.item.service.ItemImportService;
import ru.yandex.practicum.mymarket.item.repository.ItemRepository;
import ru.yandex.practicum.mymarket.order.repository.OrderItemRepository;
import ru.yandex.practicum.mymarket.order.repository.OrderRepository;
import ru.yandex.practicum.mymarket.order.service.OrderService;
import ru.yandex.practicum.mymarket.purchase.service.PurchaseService;
import ru.yandex.practicum.mymarket.purchase.repository.CheckoutAttemptRepository;
import ru.yandex.practicum.mymarket.purchase.repository.CheckoutAttemptItemRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class MarketReactiveTest {
    @Autowired WebTestClient web;
    @Autowired ItemRepository items;
    @Autowired CartItemRepository cartItems;
    @Autowired OrderRepository orders;
    @Autowired OrderItemRepository lines;
    @Autowired CartService cart;
    @Autowired PurchaseService purchases;
    @Autowired OrderService orderService;
    @Autowired ItemImportService imports;
    @Autowired CheckoutAttemptRepository attempts;
    @Autowired CheckoutAttemptItemRepository attemptLines;
    @MockitoBean PaymentGateway payments;
    @MockitoBean ItemCache cache;

    @BeforeEach
    void clean() {
        when(payments.balance()).thenReturn(Mono.just(Long.MAX_VALUE));
        when(payments.pay(anyString(), anyLong())).thenReturn(Mono.empty());
        when(payments.paid(anyString(), anyLong())).thenReturn(Mono.just(false));
        when(cache.item(anyLong(), org.mockito.ArgumentMatchers.<java.util.function.Supplier<Mono<Item>>>any()))
                .thenAnswer(invocation -> ((java.util.function.Supplier<Mono<Item>>) invocation.getArgument(1)).get());
        when(cache.page(anyString(), anyString(), anyLong(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.<java.util.function.Supplier<Flux<Item>>>any()))
                .thenAnswer(invocation -> ((java.util.function.Supplier<Flux<Item>>) invocation.getArgument(4)).get());
        when(cache.invalidateCatalog()).thenReturn(Mono.empty());
        attemptLines.deleteAll().then(attempts.deleteAll()).then(lines.deleteAll()).then(orders.deleteAll())
                .then(cartItems.deleteAll()).then(items.deleteAll()).block();
    }

    @Test
    void catalogSearchSortingAndPagination() {
        items.save(new Item("Яблоко", "Фрукт", "images/ball.svg", 30)).block();
        items.save(new Item("Арбуз", "Ягода", "images/ball.svg", 20)).block();
        items.save(new Item("Банан", "Фрукт", "images/ball.svg", 10)).block();
        web.get().uri("/items?search=Фрукт&sort=PRICE&pageSize=2").exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> {
                    assertThat(body).contains("Банан", "Яблоко").doesNotContain("Арбуз");
                    assertThat(body.indexOf("Банан")).isLessThan(body.indexOf("Яблоко"));
                });
        web.get().uri("/items?sort=ALPHA&pageSize=2").exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> assertThat(body).contains("Арбуз", "Банан").doesNotContain("Яблоко"));
    }

    @Test
    void cartPurchaseAndOrderSnapshot() {
        Item ball = items.save(new Item("Мяч", "Футбольный", "images/ball.svg", 100)).block();
        Item tent = items.save(new Item("Палатка", "Походная", "images/tent.svg", 1000)).block();
        web.post().uri("/items").body(org.springframework.web.reactive.function.BodyInserters
                .fromFormData("id", ball.getId().toString()).with("action", "PLUS"))
                .exchange().expectStatus().is3xxRedirection();
        StepVerifier.create(cart.changeItemCount(ball.getId(), CartAction.PLUS)).verifyComplete();
        StepVerifier.create(cart.changeItemCount(tent.getId(), CartAction.PLUS)).verifyComplete();
        StepVerifier.create(cart.getCart()).assertNext(value -> assertThat(value.total()).isEqualTo(1200)).verifyComplete();
        web.get().uri("/cart/items").exchange().expectStatus().isOk().expectBody(String.class)
                .value(body -> assertThat(body).contains("Итого: 1200 руб."));
        Long id = purchases.purchase().block();
        assertThat(id).isNotNull();
        StepVerifier.create(cartItems.count()).expectNext(0L).verifyComplete();
        StepVerifier.create(orderService.getOrder(id)).assertNext(value -> {
            assertThat(value.totalSum()).isEqualTo(1200);
            assertThat(value.items()).hasSize(2);
            assertThat(value.items().getFirst().imgPath()).isEqualTo("images/ball.svg");
            assertThat(value.items().getFirst().cost()).isEqualTo(200);
        }).verifyComplete();
        web.get().uri("/orders/" + id).exchange().expectStatus().isOk().expectBody(String.class)
                .value(body -> assertThat(body).contains("Мяч", "Палатка", "Сумма: 1200 руб.", "/images/ball.svg"));
        web.get().uri("/orders").exchange().expectStatus().isOk().expectBody(String.class)
                .value(body -> assertThat(body).contains("Мяч (2 шт.) 200 руб."));
        StepVerifier.create(purchases.purchase()).verifyComplete();
    }

    @Test
    void importAndImagesAndMissingResources() {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", "title;description;imgPath;price\nГантели;Набор;;4900\n".getBytes(StandardCharsets.UTF_8))
                .filename("items.csv").contentType(org.springframework.http.MediaType.TEXT_PLAIN);
        web.post().uri("/items/import").bodyValue(builder.build()).exchange().expectStatus().is3xxRedirection()
                .expectHeader().valueEquals("Location", "/items/import?imported=1");
        web.get().uri("/items/import?imported=1").exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> assertThat(body).contains("Загружено товаров: 1"));
        web.get().uri("/items").exchange().expectStatus().isOk().expectBody(String.class)
                .value(body -> assertThat(body).contains("Гантели", "/images/no-image.svg"));
        web.get().uri("/images/ball.svg").exchange().expectStatus().isOk().expectHeader().contentType("image/svg+xml");
        web.get().uri("/items/999999").exchange().expectStatus().isNotFound();
        web.get().uri("/orders/999999").exchange().expectStatus().isNotFound();
    }

    @Test
    void quantitiesAndPurchaseViaWeb() {
        Item item = items.save(new Item("Тестовый товар", "Описание", "images/ball.svg", 75)).block();
        web.post().uri("/items/" + item.getId()).body(org.springframework.web.reactive.function.BodyInserters
                .fromFormData("action", "PLUS")).exchange().expectStatus().is3xxRedirection()
                .expectHeader().valueEquals("Location", "/items/" + item.getId());
        web.post().uri("/cart/items").body(org.springframework.web.reactive.function.BodyInserters
                .fromFormData("id", item.getId().toString()).with("action", "PLUS"))
                .exchange().expectStatus().is3xxRedirection().expectHeader().valueEquals("Location", "/cart/items");
        web.get().uri("/cart/items").exchange().expectStatus().isOk().expectBody(String.class)
                .value(body -> assertThat(body).contains("Итого: 150 руб."));
        web.post().uri("/buy").exchange().expectStatus().is3xxRedirection()
                .expectHeader().valueMatches("Location", "/orders/\\d+\\?newOrder=true");
        StepVerifier.create(cartItems.count()).expectNext(0L).verifyComplete();
        web.post().uri("/buy").exchange().expectStatus().is3xxRedirection()
                .expectHeader().valueEquals("Location", "/cart/items");
        StepVerifier.create(orders.count()).expectNext(1L).verifyComplete();
        verify(payments).pay(anyString(), org.mockito.ArgumentMatchers.eq(150L));
    }

    @Test
    void unavailableOrInsufficientBalanceDisablesCheckoutAndFailedPaymentKeepsCart() {
        Item item = items.save(new Item("Мяч", "Описание", "images/ball.svg", 100)).block();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        when(payments.balance()).thenReturn(Mono.just(10L));
        web.get().uri("/cart/items").exchange().expectStatus().isOk().expectBody(String.class)
                .value(html -> assertThat(html).contains("Недостаточно средств", "disabled"));
        when(payments.balance()).thenReturn(Mono.error(new IllegalStateException("offline")));
        web.get().uri("/cart/items").exchange().expectStatus().isOk().expectBody(String.class)
                .value(html -> assertThat(html).contains("Сервис платежей недоступен", "disabled"));
        when(payments.pay(anyString(), anyLong())).thenReturn(Mono.error(
                new ru.yandex.practicum.mymarket.payment.PaymentFailure("Недостаточно средств")));
        web.post().uri("/buy").exchange().expectStatus().isOk().expectBody(String.class)
                .value(html -> assertThat(html).contains("Недостаточно средств"));
        StepVerifier.create(orders.count()).expectNext(0L).verifyComplete();
        StepVerifier.create(cart.getItemCount(item.getId())).expectNext(1).verifyComplete();
    }

    @Test
    void lostPaymentResponseIsReconciledBeforeAnyNewCharge() {
        Item item = items.save(new Item("Мяч", "Описание", "images/ball.svg", 30)).block();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        java.util.concurrent.atomic.AtomicLong balance = new java.util.concurrent.atomic.AtomicLong(100);
        when(payments.pay(anyString(), anyLong())).thenAnswer(invocation -> Mono.defer(() -> {
            balance.addAndGet(-30);
            return Mono.error(new ru.yandex.practicum.mymarket.payment.PaymentFailure("Ответ потерян"));
        }));
        StepVerifier.create(purchases.purchase()).expectError(ru.yandex.practicum.mymarket.payment.PaymentFailure.class)
                .verify();
        assertThat(balance.get()).isEqualTo(70);
        StepVerifier.create(attempts.count()).expectNext(1L).verifyComplete();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        web.get().uri("/cart/items").exchange().expectStatus().isOk().expectBody(String.class)
                .value(html -> assertThat(html).contains("Результат предыдущей оплаты неизвестен", "Уточнить оплату"));
        when(payments.paid(anyString(), anyLong())).thenReturn(Mono.just(true));
        Long orderId = purchases.purchase().block();
        assertThat(orderId).isNotNull();
        StepVerifier.create(orderService.getOrder(orderId)).assertNext(order -> {
            assertThat(order.totalSum()).isEqualTo(30);
            assertThat(order.items().getFirst().count()).isEqualTo(1);
        }).verifyComplete();
        StepVerifier.create(cart.getItemCount(item.getId())).expectNext(1).verifyComplete();
        StepVerifier.create(attempts.count()).expectNext(0L).verifyComplete();
        assertThat(balance.get()).isEqualTo(70);
        verify(payments, times(1)).pay(anyString(), org.mockito.ArgumentMatchers.eq(30L));
    }

    @Test
    void unknownPaymentStatusDoesNotAllowAnotherDebit() {
        Item item = items.save(new Item("Мяч", "Описание", "images/ball.svg", 30)).block();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        when(payments.pay(anyString(), anyLong())).thenReturn(Mono.error(new ru.yandex.practicum.mymarket.payment.PaymentFailure("timeout")));
        StepVerifier.create(purchases.purchase()).expectError(ru.yandex.practicum.mymarket.payment.PaymentFailure.class).verify();
        when(payments.paid(anyString(), anyLong())).thenReturn(Mono.error(new ru.yandex.practicum.mymarket.payment.PaymentFailure("status unavailable")));
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        StepVerifier.create(purchases.purchase()).expectError(ru.yandex.practicum.mymarket.payment.PaymentFailure.class).verify();
        StepVerifier.create(orders.count()).expectNext(0L).verifyComplete();
        StepVerifier.create(attempts.count()).expectNext(1L).verifyComplete();
        verify(payments, times(1)).pay(anyString(), anyLong());
    }

    @Test
    void missingPaymentIsRetriedWithOriginalKeyAndAmount() {
        Item item = items.save(new Item("Мяч", "Описание", "images/ball.svg", 30)).block();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        when(payments.pay(anyString(), anyLong()))
                .thenReturn(Mono.error(new ru.yandex.practicum.mymarket.payment.PaymentFailure("lost response")))
                .thenReturn(Mono.empty());
        StepVerifier.create(purchases.purchase()).expectError(ru.yandex.practicum.mymarket.payment.PaymentFailure.class).verify();
        String originalKey = attempts.findFirstByOrderByIdAsc().block().getPaymentKey();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        when(payments.paid(anyString(), anyLong())).thenReturn(Mono.just(false));
        Long orderId = purchases.purchase().block();
        assertThat(orderId).isNotNull();
        verify(payments, times(2)).pay(org.mockito.ArgumentMatchers.eq(originalKey), org.mockito.ArgumentMatchers.eq(30L));
        StepVerifier.create(cart.getItemCount(item.getId())).expectNext(1).verifyComplete();
    }

    @Test
    void definitiveDeclineReleasesAttemptAndPreservesCart() {
        Item item = items.save(new Item("Мяч", "Описание", "images/ball.svg", 30)).block();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        when(payments.pay(anyString(), anyLong())).thenReturn(Mono.error(
                new ru.yandex.practicum.mymarket.payment.PaymentDeclined("Недостаточно средств", null)));
        StepVerifier.create(purchases.purchase())
                .expectError(ru.yandex.practicum.mymarket.payment.PaymentDeclined.class).verify();
        StepVerifier.create(attempts.count()).expectNext(0L).verifyComplete();
        StepVerifier.create(attemptLines.count()).expectNext(0L).verifyComplete();
        StepVerifier.create(cart.getItemCount(item.getId())).expectNext(1).verifyComplete();
        StepVerifier.create(orders.count()).expectNext(0L).verifyComplete();
    }

    @Test
    void deleteAndInvalidImport() {
        Item item = items.save(new Item("Зонт", "Новый", "images/umbrella.svg", 250)).block();
        StepVerifier.create(cart.changeItemCount(item.getId(), CartAction.PLUS)).verifyComplete();
        StepVerifier.create(cart.changeItemCount(item.getId(), CartAction.MINUS)).verifyComplete();
        StepVerifier.create(cartItems.count()).expectNext(0L).verifyComplete();
        StepVerifier.create(cart.changeItemCount(item.getId(), CartAction.PLUS)).verifyComplete();
        StepVerifier.create(cart.changeItemCount(item.getId(), CartAction.DELETE)).verifyComplete();
        StepVerifier.create(cartItems.count()).expectNext(0L).verifyComplete();
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", "title;description;imgPath;price\nНовый;Описание;;99\nПлохой;Товар;;-1\n"
                .getBytes(StandardCharsets.UTF_8)).filename("invalid.csv");
        web.post().uri("/items/import").bodyValue(builder.build()).exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> assertThat(body).contains("цена не может быть отрицательной"));
        StepVerifier.create(items.count()).expectNext(1L).verifyComplete();
    }

    @Test
    void invalidFormsAreBadRequestsButMissingProductsAreNotFound() {
        Item item = items.save(new Item("Мяч", "Спорт", "images/ball.svg", 30)).block();
        for (String invalidId : new String[] {"", "abc", "0", "-3"}) {
            web.post().uri("/items").body(BodyInserters.fromFormData("id", invalidId).with("action", "PLUS"))
                    .exchange().expectStatus().isBadRequest();
            web.post().uri("/cart/items").body(BodyInserters.fromFormData("id", invalidId).with("action", "PLUS"))
                    .exchange().expectStatus().isBadRequest();
        }
        web.post().uri("/items").body(BodyInserters.fromFormData("action", "PLUS"))
                .exchange().expectStatus().isBadRequest();
        web.post().uri("/cart/items").body(BodyInserters.fromFormData("id", item.getId().toString()))
                .exchange().expectStatus().isBadRequest();
        web.post().uri("/items/" + item.getId()).body(BodyInserters.fromFormData("action", "OTHER"))
                .exchange().expectStatus().isBadRequest();
        web.post().uri("/items/-1").body(BodyInserters.fromFormData("action", "PLUS"))
                .exchange().expectStatus().isBadRequest();
        web.post().uri("/items/999999").body(BodyInserters.fromFormData("action", "PLUS"))
                .exchange().expectStatus().isNotFound();
        web.post().uri("/cart/items").body(BodyInserters.fromFormData("id", "999999").with("action", "PLUS"))
                .exchange().expectStatus().isNotFound();
        StepVerifier.create(cartItems.count()).expectNext(0L).verifyComplete();
    }

    @Test
    void catalogReturnsOnlyPageAndEscapesLikeWildcards() {
        for (int i = 0; i < 12; i++) items.save(new Item("Товар " + i, "Описание", "images/ball.svg", i)).block();
        items.save(new Item("Товар %", "Особенный", "images/ball.svg", 100)).block();
        web.get().uri("/items?sort=PRICE&pageSize=10").exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> assertThat(body).contains("Товар 9").doesNotContain("Товар 10", "Товар 11"));
        web.get().uri("/items?sort=PRICE&pageSize=10&pageNumber=2").exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> assertThat(body).contains("Товар 10", "Товар 11", "Товар %").doesNotContain("Товар 0"));
        web.get().uri(uri -> uri.path("/items").queryParam("search", "%").build()).exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> assertThat(body).contains("Товар %").doesNotContain("Товар 0"));
    }

    @Test
    void oversizedUploadIsRejectedWithoutSaving() {
        byte[] bytes = new byte[5 * 1024 * 1024 + 1];
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", bytes).filename("large.csv");
        web.post().uri("/items/import").bodyValue(builder.build()).exchange().expectStatus().isEqualTo(413);
        StepVerifier.create(items.count()).expectNext(0L).verifyComplete();
    }

    @Test
    void importRejectsMoreThanOneThousandRows() {
        StringBuilder csv = new StringBuilder("title;description;imgPath;price\n");
        for (int i = 0; i < 1_001; i++) csv.append("Товар;Описание;;10\n");
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", csv.toString().getBytes(StandardCharsets.UTF_8)).filename("many.csv");
        web.post().uri("/items/import").bodyValue(builder.build()).exchange().expectStatus().isOk()
                .expectBody(String.class).value(body -> assertThat(body).contains("не больше 1000 товаров"));
        StepVerifier.create(items.count()).expectNext(0L).verifyComplete();
    }

    @Test
    void ordersAreGroupedWithTheirOwnItems() {
        Item first = items.save(new Item("Первый", "Описание", "images/ball.svg", 50)).block();
        Item second = items.save(new Item("Второй", "Описание", "images/tent.svg", 80)).block();
        cart.changeItemCount(first.getId(), CartAction.PLUS).block();
        Long firstOrder = purchases.purchase().block();
        cart.changeItemCount(second.getId(), CartAction.PLUS).block();
        Long secondOrder = purchases.purchase().block();
        assertThat(firstOrder).isNotEqualTo(secondOrder);
        StepVerifier.create(orderService.getOrders())
                .assertNext(order -> {
                    assertThat(order.id()).isEqualTo(secondOrder);
                    assertThat(order.items()).singleElement().satisfies(line -> assertThat(line.imgPath()).isEqualTo("images/tent.svg"));
                })
                .assertNext(order -> {
                    assertThat(order.id()).isEqualTo(firstOrder);
                    assertThat(order.items()).singleElement().satisfies(line -> assertThat(line.title()).isEqualTo("Первый"));
                }).verifyComplete();
    }

    @Test
    void rejectsOverflowBeforeChangingCartAndBeforeCreatingOrder() {
        Item item = items.save(new Item("Дорогой", "Описание", "images/ball.svg", Long.MAX_VALUE)).block();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        web.post().uri("/items/" + item.getId()).body(BodyInserters.fromFormData("action", "PLUS"))
                .exchange().expectStatus().isEqualTo(409);
        StepVerifier.create(cart.getItemCount(item.getId())).expectNext(1).verifyComplete();
        CartItem corrupted = cartItems.findByItemId(item.getId()).block();
        corrupted.setQuantity(2);
        cartItems.save(corrupted).block();
        StepVerifier.create(purchases.purchase()).expectErrorMatches(error ->
                error instanceof ru.yandex.practicum.mymarket.common.AmountLimitException).verify();
        StepVerifier.create(orders.count()).expectNext(0L).verifyComplete();
        StepVerifier.create(cart.getItemCount(item.getId())).expectNext(2).verifyComplete();
    }

    @Test
    void rejectsOverflowOfCartTotalAcrossDifferentItems() {
        Item expensive = items.save(new Item("Дорогой", "Описание", "images/ball.svg", Long.MAX_VALUE)).block();
        Item cheap = items.save(new Item("Дешёвый", "Описание", "images/ball.svg", 1)).block();
        cart.changeItemCount(expensive.getId(), CartAction.PLUS).block();
        StepVerifier.create(cart.changeItemCount(cheap.getId(), CartAction.PLUS))
                .expectError(ru.yandex.practicum.mymarket.common.AmountLimitException.class).verify();
        StepVerifier.create(cartItems.count()).expectNext(1L).verifyComplete();
        StepVerifier.create(cart.getCart()).assertNext(value -> assertThat(value.total()).isEqualTo(Long.MAX_VALUE))
                .verifyComplete();
    }

    @Test
    void importsQuotedSemicolonsAndRejectsOversizedFields() {
        MultipartBodyBuilder valid = new MultipartBodyBuilder();
        valid.part("file", "title;description;imgPath;price\nРакетка;\"Описание; продолжение\";;42\n"
                .getBytes(StandardCharsets.UTF_8)).filename("quoted.csv");
        web.post().uri("/items/import").bodyValue(valid.build()).exchange().expectStatus().is3xxRedirection();
        StepVerifier.create(items.findAll()).assertNext(item -> assertThat(item.getDescription())
                .isEqualTo("Описание; продолжение")).verifyComplete();

        for (String row : new String[] {
                "Я".repeat(256) + ";Описание;;42",
                "Товар;" + "Д".repeat(2001) + ";;42",
                "Товар;Описание;" + "i".repeat(256) + ";42",
                "Товар;Описание;;9223372036854775808"}) {
            MultipartBodyBuilder invalid = new MultipartBodyBuilder();
            invalid.part("file", ("title;description;imgPath;price\n" + row + "\n")
                    .getBytes(StandardCharsets.UTF_8)).filename("invalid.csv");
            web.post().uri("/items/import").bodyValue(invalid.build()).exchange().expectStatus().isOk()
                    .expectBody(String.class).value(body -> assertThat(body).contains("Строка 2:"));
        }
        StepVerifier.create(items.count()).expectNext(1L).verifyComplete();
    }

    @Test
    void concurrentAddsDoNotLoseUpdates() {
        Item item = items.save(new Item("Мяч", "Описание", "images/ball.svg", 10)).block();
        CountDownLatch start = new CountDownLatch(1);
        Mono.when(IntStream.range(0, 8).mapToObj(i -> Mono.defer(() -> {
            await(start);
            return cart.changeItemCount(item.getId(), CartAction.PLUS);
        }).subscribeOn(Schedulers.boundedElastic())).toList())
                .doOnSubscribe(subscription -> start.countDown()).block(java.time.Duration.ofSeconds(30));
        StepVerifier.create(cart.getCart()).assertNext(value -> {
            assertThat(value.items()).singleElement().satisfies(line -> assertThat(line.count()).isEqualTo(8));
            assertThat(value.total()).isEqualTo(80);
        }).verifyComplete();
    }

    @Test
    void simultaneousPurchasesCreateOnlyOneOrder() {
        Item item = items.save(new Item("Мяч", "Описание", "images/ball.svg", 10)).block();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        CountDownLatch start = new CountDownLatch(1);
        var purchased = Flux.merge(IntStream.range(0, 2).mapToObj(i -> Mono.defer(() -> {
            await(start);
            return purchases.purchase();
        }).subscribeOn(Schedulers.boundedElastic())
                .onErrorResume(ru.yandex.practicum.mymarket.payment.PaymentFailure.class, ex -> Mono.empty())).toList())
                .doOnSubscribe(subscription -> start.countDown()).collectList().block(java.time.Duration.ofSeconds(30));
        assertThat(purchased).hasSize(1);
        StepVerifier.create(orders.count()).expectNext(1L).verifyComplete();
        StepVerifier.create(cartItems.count()).expectNext(0L).verifyComplete();
    }

    @Test
    void cartUpdateRacingPurchaseRetainsEveryUnit() {
        Item item = items.save(new Item("Мяч", "Описание", "images/ball.svg", 10)).block();
        cart.changeItemCount(item.getId(), CartAction.PLUS).block();
        CountDownLatch start = new CountDownLatch(1);
        Mono.when(Mono.defer(() -> { await(start); return purchases.purchase(); }).subscribeOn(Schedulers.boundedElastic()),
                Mono.defer(() -> { await(start); return cart.changeItemCount(item.getId(), CartAction.PLUS); })
                        .subscribeOn(Schedulers.boundedElastic()))
                .doOnSubscribe(subscription -> start.countDown()).block(java.time.Duration.ofSeconds(30));
        int ordered = orderService.getOrders().flatMapIterable(order -> order.items()).map(line -> line.count())
                .reduce(0, Integer::sum).block();
        int remaining = cart.getItemCount(item.getId()).block();
        assertThat(ordered + remaining).isEqualTo(2);
        StepVerifier.create(orders.count()).expectNext(1L).verifyComplete();
    }

    @Test
    void parallelImportLimitRejectsThirdRequest() throws Exception {
        CountDownLatch entered = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        byte[] content = "title;description;imgPath;price\nМяч;Описание;;10\n".getBytes(StandardCharsets.UTF_8);
        class DelayedInput extends ByteArrayInputStream {
            private boolean waiting = true;
            DelayedInput() { super(content); }
            @Override public synchronized int read(byte[] bytes, int offset, int length) {
                if (waiting) {
                    waiting = false;
                    entered.countDown();
                    await(release);
                }
                return super.read(bytes, offset, length);
            }
        }
        var first = imports.importItems(new DelayedInput()).subscribeOn(Schedulers.boundedElastic()).toFuture();
        var second = imports.importItems(new DelayedInput()).subscribeOn(Schedulers.boundedElastic()).toFuture();
        try {
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            StepVerifier.create(imports.importItems(new ByteArrayInputStream(content)))
                    .expectErrorMatches(error -> error instanceof org.springframework.web.server.ResponseStatusException
                            && ((org.springframework.web.server.ResponseStatusException) error).getStatusCode().value() == 429)
                    .verify();
        } finally {
            release.countDown();
        }
        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        StepVerifier.create(items.count()).expectNext(2L).verifyComplete();
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("Операция не стартовала вовремя");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }
}
