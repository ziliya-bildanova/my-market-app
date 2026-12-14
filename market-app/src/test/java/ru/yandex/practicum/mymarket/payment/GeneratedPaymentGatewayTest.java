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
                                response.status(409);
                                return response.sendString(reactor.core.publisher.Mono.just("insufficient balance")).then();
                            }
                            return response.header("Content-Type", "application/json")
                                    .sendString(reactor.core.publisher.Mono.just("{\"key\":\"cart-1\",\"amount\":30,\"balance\":90}"))
                                    .then();
                        }))).bindNow();
        try {
            var api = new DefaultApi(new ApiClient().setBasePath("http://127.0.0.1:" + server.port()));
            PaymentGateway gateway = new GeneratedPaymentGateway(api);
            StepVerifier.create(gateway.balance()).expectNext(120L).verifyComplete();
            StepVerifier.create(gateway.pay("cart-1", 30)).verifyComplete();
            assertThat(paymentBody.get()).contains("cart-1", "30");
            StepVerifier.create(gateway.pay("cart-2", 130)).expectError(PaymentFailure.class).verify();
        } finally {
            server.disposeNow(Duration.ofSeconds(5));
        }
    }
}
