package ru.yandex.practicum.mymarket.item.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.item.model.Item;

/** Cache-aside for immutable catalog snapshots and product details. DB remains the source of truth. */
@Component
public class ItemCache {
    private final ReactiveStringRedisTemplate redis;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Duration ttl;
    // The H2 catalog is recreated on every market startup; never reuse an older process's keys.
    private final String namespace = "market:" + java.util.UUID.randomUUID() + ":";

    public ItemCache(ReactiveStringRedisTemplate redis, @Value("${market.cache.ttl:PT2M}") Duration ttl) {
        this.redis = redis;
        this.ttl = ttl;
    }

    public Mono<Item> item(long id, Supplier<Mono<Item>> loader) {
        String key = namespace + "item:" + id;
        return redis.opsForValue().get(key).onErrorResume(ex -> Mono.empty())
                .flatMap(value -> decode(value, Item.class))
                .switchIfEmpty(Mono.defer(loader).flatMap(item -> redis.opsForValue().set(key, encode(item), ttl)
                        .onErrorReturn(false).thenReturn(item)));
    }

    public Flux<Item> page(String pattern, String sort, long offset, int limit, Supplier<Flux<Item>> loader) {
        String key = namespace + "catalog:" + sort + ":" + offset + ":" + limit + ":" +
                java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(pattern.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return redis.opsForValue().get(key).onErrorResume(ex -> Mono.empty())
                .flatMap(value -> decode(value, Item[].class).map(List::of))
                .switchIfEmpty(Mono.defer(() -> loader.get().collectList().flatMap(items -> redis.opsForValue()
                        .set(key, encode(items), ttl).onErrorReturn(false).thenReturn(items))))
                .flatMapMany(Flux::fromIterable);
    }

    public Mono<Void> invalidateCatalog() {
        return redis.scan(org.springframework.data.redis.core.ScanOptions.scanOptions().match(namespace + "catalog:*").build())
                .flatMap(redis::delete).then().onErrorResume(ex -> Mono.empty());
    }

    private String encode(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Ошибка сериализации кеша", ex); }
    }

    private <T> Mono<T> decode(String json, Class<T> type) {
        try { return Mono.just(mapper.readValue(json, type)); }
        catch (JsonProcessingException ex) { return Mono.empty(); }
    }
}
