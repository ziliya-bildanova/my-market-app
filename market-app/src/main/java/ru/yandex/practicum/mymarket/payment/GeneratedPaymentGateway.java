package ru.yandex.practicum.mymarket.payment;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.payment.generated.api.DefaultApi;
import ru.yandex.practicum.mymarket.payment.generated.invoker.ApiClient;
import ru.yandex.practicum.mymarket.payment.generated.model.PaymentRequest;

@Component
public class GeneratedPaymentGateway implements PaymentGateway {
    private final DefaultApi api;
    public GeneratedPaymentGateway(DefaultApi api) { this.api = api; }

    @Override
    public Mono<Long> balance() {
        return api.getBalance().map(response -> response.getBalance()).timeout(Duration.ofSeconds(3));
    }

    @Override
    public Mono<Void> pay(String key, long amount) {
        return api.createPayment(new PaymentRequest().key(key).amount(amount)).timeout(Duration.ofSeconds(5))
                .onErrorMap(error -> error instanceof WebClientResponseException response
                                && response.getStatusCode().value() == 402,
                        error -> new PaymentDeclined("Недостаточно средств для оплаты", error))
                .onErrorMap(WebClientResponseException.Conflict.class,
                        error -> new PaymentFailure("Конфликт ключа платежа: требуется проверка оплаты", error))
                .onErrorMap(error -> !(error instanceof PaymentFailure),
                        error -> new PaymentFailure("Сервис платежей недоступен. Попробуйте позже", error)).then();
    }

    @Override
    public Mono<Boolean> paid(String key, long amount) {
        return api.getPayment(key).timeout(Duration.ofSeconds(3)).map(response -> {
            if (!key.equals(response.getKey()) || response.getAmount() == null || response.getAmount() != amount) {
                throw new PaymentFailure("Результат платежа не совпадает с исходной суммой");
            }
            return true;
        }).onErrorReturn(WebClientResponseException.NotFound.class, false)
                .onErrorMap(error -> !(error instanceof PaymentFailure),
                        error -> new PaymentFailure("Не удалось уточнить результат платежа", error));
    }

    @Configuration
    static class ClientConfiguration {
        @Bean
        DefaultApi paymentApi(@Value("${payments.base-url:http://localhost:8081}") String url) {
            return new DefaultApi(new ApiClient().setBasePath(url));
        }
    }
}
