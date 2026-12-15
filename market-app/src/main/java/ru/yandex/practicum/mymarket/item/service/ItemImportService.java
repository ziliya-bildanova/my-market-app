package ru.yandex.practicum.mymarket.item.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import ru.yandex.practicum.mymarket.item.exception.ItemImportException;
import ru.yandex.practicum.mymarket.item.model.Item;
import ru.yandex.practicum.mymarket.item.cache.ItemCache;
import ru.yandex.practicum.mymarket.item.repository.ItemRepository;

@Service
public class ItemImportService {
    public static final int MAX_ROWS = 1_000;
    private final Semaphore imports = new Semaphore(2);
    private final ItemRepository items;
    private final TransactionalOperator transaction;
    private final ItemCache cache;

    public ItemImportService(ItemRepository items, TransactionalOperator transaction, ItemCache cache) {
        this.items = items; this.transaction = transaction; this.cache = cache;
    }

    public Mono<Integer> importItems(InputStream csv) {
        return Mono.defer(() -> {
            if (!imports.tryAcquire()) {
                return Mono.error(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Слишком много одновременных загрузок"));
            }
            return Mono.fromCallable(() -> parse(csv)).subscribeOn(Schedulers.boundedElastic())
                    .flatMap(parsed -> transaction.transactional(items.saveAll(parsed).count().map(Long::intValue)))
                    .flatMap(count -> cache.invalidateCatalog().thenReturn(count))
                    .doFinally(signal -> imports.release());
        });
    }

    private List<Item> parse(InputStream csv) {
        List<Item> parsed = new ArrayList<>();
        CSVFormat format = CSVFormat.DEFAULT.builder().setDelimiter(';').setIgnoreEmptyLines(true)
                .setMaxRows(MAX_ROWS + 2L).get();
        try (CSVParser parser = format.parse(new InputStreamReader(csv, StandardCharsets.UTF_8))) {
            boolean header = true;
            for (CSVRecord record : parser) {
                int number = Math.toIntExact(record.getRecordNumber());
                if (header) {
                    header = false;
                    if (record.size() == 0 || record.get(0).replace("\uFEFF", "").isBlank())
                        throw new ItemImportException("Файл пустой");
                    continue;
                }
                if (parsed.size() == MAX_ROWS) throw new ItemImportException("В файле должно быть не больше " + MAX_ROWS + " товаров");
                if (record.size() != 4) throw new ItemImportException("Строка " + number + ": ожидается 4 поля");
                String title = record.get(0).strip();
                String description = record.get(1).strip();
                String image = record.get(2).strip().replaceFirst("^/", "");
                if (image.isEmpty()) image = "images/no-image.svg";
                checkLength(number, "название", title, 255, true);
                checkLength(number, "описание", description, 2000, false);
                checkLength(number, "путь изображения", image, 255, false);
                long price;
                try { price = Long.parseLong(record.get(3).strip()); }
                catch (NumberFormatException ex) { throw new ItemImportException("Строка " + number + ": некорректная цена (от 0 до " + Long.MAX_VALUE + ")"); }
                if (price < 0) throw new ItemImportException("Строка " + number + ": цена не может быть отрицательной");
                parsed.add(new Item(title, description, image, price));
            }
            if (header) throw new ItemImportException("Файл пустой");
        } catch (IOException ex) { throw new ItemImportException("Не удалось прочитать файл", ex); }
        return parsed;
    }

    private void checkLength(int line, String field, String value, int maximum, boolean required) {
        if (required && value.isEmpty()) throw new ItemImportException("Строка " + line + ": поле «" + field + "» пустое");
        if (value.length() > maximum) throw new ItemImportException("Строка " + line + ": поле «" + field
                + "» длиннее " + maximum + " символов");
    }
}
