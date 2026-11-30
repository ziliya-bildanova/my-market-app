package ru.yandex.practicum.mymarket.item.controller;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import ru.yandex.practicum.mymarket.item.exception.ItemImportException;
import ru.yandex.practicum.mymarket.item.service.ItemImportService;

@Controller
public class ItemImportController {
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    private final ItemImportService imports;
    public ItemImportController(ItemImportService imports) { this.imports = imports; }

    @GetMapping("/items/import")
    public String page(@RequestParam(required = false) Integer imported, Model model) {
        if (imported != null && imported >= 0) model.addAttribute("imported", imported);
        return "items-import";
    }

    @PostMapping("/items/import")
    public Mono<String> upload(@RequestPart("file") FilePart file, Model model) {
        // Проверка каждого буфера работает и при отсутствии Content-Length; после ошибки подписка отменяется.
        return Mono.defer(() -> {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            return file.content().doOnDiscard(org.springframework.core.io.buffer.DataBuffer.class, DataBufferUtils::release)
                    .concatMap(buffer -> {
                        try {
                            if (buffer.readableByteCount() > MAX_BYTES - output.size())
                                return Mono.<Integer>error(new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                                        "Файл превышает 5 МБ"));
                            byte[] chunk = new byte[buffer.readableByteCount()];
                            buffer.read(chunk);
                            output.writeBytes(chunk);
                            return Mono.just(output.size());
                        } finally { DataBufferUtils.release(buffer); }
                    }).then(Mono.defer(() -> imports.importItems(new ByteArrayInputStream(output.toByteArray()))));
        }).map(count -> "redirect:/items/import?imported=" + count)
          .onErrorResume(ItemImportException.class, ex -> {
              model.addAttribute("error", ex.getMessage()); return Mono.just("items-import");
          });
    }
}
