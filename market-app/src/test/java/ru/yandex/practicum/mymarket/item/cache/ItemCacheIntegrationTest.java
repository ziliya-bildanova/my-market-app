package ru.yandex.practicum.mymarket.item.cache;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.item.model.Item;

@SpringBootTest(properties = "payments.base-url=http://localhost:1")
@EnabledIf("dockerAvailable")
class ItemCacheIntegrationTest {
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static boolean dockerAvailable() {
        try { return DockerClientFactory.instance().isDockerAvailable(); }
        catch (Exception ex) { return false; }
    }

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        REDIS.start();
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }
    @Autowired ItemCache cache;
    @Autowired ReactiveStringRedisTemplate redis;

    @BeforeEach
    void clear() { redis.getConnectionFactory().getReactiveConnection().serverCommands().flushDb().block(); }

    @Test
    void cachesItemAndEmptyAndNonemptyPages() {
        AtomicInteger reads = new AtomicInteger();
        Item item = new Item(123L, "Мяч", "Описание", "images/ball.svg", 100);
        for (int i = 0; i < 2; i++) {
            assertThat(cache.item(123, () -> { reads.incrementAndGet(); return Mono.just(item); }).block().getTitle()).isEqualTo("Мяч");
        }
        assertThat(reads).hasValue(1);
        AtomicInteger pages = new AtomicInteger();
        for (int i = 0; i < 2; i++) {
            assertThat(cache.page("%", "PRICE", 0, 3, () -> {
                pages.incrementAndGet(); return Flux.just(item);
            }).collectList().block()).hasSize(1);
            assertThat(cache.page("none", "PRICE", 0, 3, () -> {
                pages.incrementAndGet(); return Flux.empty();
            }).collectList().block()).isEmpty();
        }
        assertThat(pages).hasValue(2);
        cache.invalidateCatalog().block();
        cache.page("%", "PRICE", 0, 3, () -> { pages.incrementAndGet(); return Flux.just(item); }).collectList().block();
        assertThat(pages).hasValue(3);
    }

    @Test
    void anotherMarketProcessCannotSeeItemsOrPagesFromPreviousH2Database() {
        Item oldItem = new Item(99L, "Старый", "Удалён при рестарте", "images/ball.svg", 10);
        cache.item(99, () -> Mono.just(oldItem)).block();
        cache.page("%", "NO", 0, 6, () -> Flux.just(oldItem)).collectList().block();

        ItemCache restarted = new ItemCache(redis, java.time.Duration.ofMinutes(2));
        AtomicInteger reads = new AtomicInteger();
        assertThat(restarted.item(99, () -> { reads.incrementAndGet(); return Mono.empty(); }).block()).isNull();
        assertThat(restarted.page("%", "NO", 0, 6, () -> {
            reads.incrementAndGet(); return Flux.empty();
        }).collectList().block()).isEmpty();
        assertThat(reads).hasValue(2);
    }
}
