package ru.yandex.practicum.mymarket.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.test.StepVerifier;
import ru.yandex.practicum.mymarket.payment.generated.api.DefaultApi;
import ru.yandex.practicum.mymarket.payment.generated.invoker.ApiClient;

class GeneratedPaymentGatewayTest {
    @Test
    void generatedClientExchangesJsonAndHandlesPaymentConflict() {
        AtomicReference<String> paymentBody = new AtomicReference<>();
        DisposableServer server = HttpServer.create().host("127.0.0.1").port(0).route(routes -> routes
                .get("/api/payments/balance", (request, response) -> response
                        .header("Content-Type", "application/json").sendString(reactor.core.publisher.Mono.just("{\"balance\":120}")))
                .post("/api/payments", (request, response) -> request.receive().aggregate().asString()
                        .flatMap(body -> {
                            paymentBody.set(body);
                            if (body.contains("\"amount\":130")) {
                                response.status(402);
                                return response.sendString(reactor.core.publisher.Mono.just("insufficient balance")).then();
                            }
                            if (body.contains("\"amount\":131")) {
                                response.status(409);
                                return response.sendString(reactor.core.publisher.Mono.just("key reused with another amount")).then();
                            }
                            return response.header("Content-Type", "application/json")
                                    .sendString(reactor.core.publisher.Mono.just("{\"key\":\"cart-1\",\"amount\":30,\"balance\":90}"))
                                    .then();
                        }))
                .get("/api/payments/{key}", (request, response) -> {
                    if (request.param("key").equals("missing")) {
                        response.status(404);
                        return response.send();
                    }
                    return response.header("Content-Type", "application/json")
                            .sendString(reactor.core.publisher.Mono.just("{\"key\":\"cart-1\",\"amount\":30,\"balance\":90}"));
                })).bindNow();
        try {
            var api = new DefaultApi(new ApiClient().setBasePath("http://127.0.0.1:" + server.port()));
            PaymentGateway gateway = new GeneratedPaymentGateway(api);
            StepVerifier.create(gateway.balance()).expectNext(120L).verifyComplete();
            StepVerifier.create(gateway.pay("cart-1", 30)).verifyComplete();
            assertThat(paymentBody.get()).contains("cart-1", "30");
            StepVerifier.create(gateway.pay("cart-2", 130)).expectError(PaymentDeclined.class).verify();
            StepVerifier.create(gateway.pay("cart-1", 131))
                    .expectErrorMatches(error -> error instanceof PaymentFailure
                            && !(error instanceof PaymentDeclined)
                            && error.getMessage().contains("Конфликт ключа"))
                    .verify();
            StepVerifier.create(gateway.paid("cart-1", 30)).expectNext(true).verifyComplete();
            StepVerifier.create(gateway.paid("missing", 30)).expectNext(false).verifyComplete();
        } finally {
            server.disposeNow(Duration.ofSeconds(5));
        }
    }
}
