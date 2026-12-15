package ru.yandex.practicum.payment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.test.StepVerifier;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import ru.yandex.practicum.payment.generated.model.PaymentRequest;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "payments.initial-balance=100")
@AutoConfigureWebTestClient
class PaymentServiceTest {
    @Autowired WebTestClient web;

    @Test
    void balanceAndIdempotentPayment() {
        web.get().uri("/api/payments/balance").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.balance").isEqualTo(100);
        for (int i = 0; i < 2; i++) {
            web.post().uri("/api/payments").contentType(MediaType.APPLICATION_JSON)
                    .bodyValue("{\"key\":\"order-1\",\"amount\":70}").exchange().expectStatus().isOk()
                    .expectBody().jsonPath("$.balance").isEqualTo(30);
        }
        web.get().uri("/api/payments/order-1").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.amount").isEqualTo(70);
        web.get().uri("/api/payments/missing").exchange().expectStatus().isNotFound();
        web.post().uri("/api/payments").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"key\":\"order-2\",\"amount\":31}").exchange().expectStatus().isEqualTo(409);
        web.post().uri("/api/payments").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"key\":\"order-1\",\"amount\":1}").exchange().expectStatus().isEqualTo(409);
        web.post().uri("/api/payments").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"key\":\"bad\",\"amount\":-1}").exchange().expectStatus().isBadRequest();
        web.get().uri("/api/payments/balance").exchange().expectBody().jsonPath("$.balance").isEqualTo(30);
    }

    @Test
    void ledgerRejectsInvalidAmount() {
        PaymentLedger ledger = new PaymentLedger(10);
        StepVerifier.create(ledger.pay(new PaymentRequest("one", 11L)))
                .expectErrorMatches(error -> error instanceof org.springframework.web.server.ResponseStatusException).verify();
        StepVerifier.create(ledger.balance()).assertNext(value -> assertThat(value.getBalance()).isEqualTo(10L)).verifyComplete();
    }

    @Test
    void concurrentDebitsCannotOverdrawAccount() {
        PaymentLedger ledger = new PaymentLedger(100);
        var results = Flux.range(0, 8).flatMap(i -> ledger.pay(new PaymentRequest("concurrent-" + i, 30L))
                .subscribeOn(Schedulers.parallel()).map(result -> true).onErrorReturn(false)).collectList().block();
        assertThat(results.stream().filter(Boolean::booleanValue)).hasSize(3);
        StepVerifier.create(ledger.balance()).assertNext(value -> assertThat(value.getBalance()).isEqualTo(10L))
                .verifyComplete();
    }
}
