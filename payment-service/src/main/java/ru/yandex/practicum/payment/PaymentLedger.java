package ru.yandex.practicum.payment;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import ru.yandex.practicum.payment.generated.model.BalanceResponse;
import ru.yandex.practicum.payment.generated.model.PaymentRequest;
import ru.yandex.practicum.payment.generated.model.PaymentResponse;

/** One account per service instance. A debit and its idempotency record are stored atomically. */
@Service
public class PaymentLedger {
    private long balance;
    private final Map<String, PaymentResponse> payments = new HashMap<>();
    private final Path file;

    public PaymentLedger(@Value("${payments.initial-balance:100000}") long initialBalance,
                         @Value("${payments.storage-file:./data/payments.bin}") String file) {
        if (initialBalance < 0) throw new IllegalArgumentException("Начальный баланс не может быть отрицательным");
        this.file = Path.of(file).toAbsolutePath();
        this.balance = initialBalance;
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        try (var input = new DataInputStream(Files.newInputStream(file))) {
            if (input.readInt() != 1) throw new IOException("Неподдерживаемая версия файла платежей");
            long storedBalance = input.readLong();
            int count = input.readInt();
            if (storedBalance < 0 || count < 0) throw new IOException("Повреждён файл платежей");
            for (int i = 0; i < count; i++) {
                String key = input.readUTF();
                long amount = input.readLong();
                long balanceAfter = input.readLong();
                if (payments.putIfAbsent(key, new PaymentResponse(key, amount, balanceAfter)) != null)
                    throw new IOException("Повторяющийся ключ в файле платежей");
            }
            if (input.read() != -1) throw new IOException("Лишние данные в файле платежей");
            balance = storedBalance;
        } catch (IOException ex) {
            throw new IllegalStateException("Не удалось восстановить платежи из " + file, ex);
        }
    }

    public Mono<BalanceResponse> balance() {
        return Mono.fromSupplier(() -> {
            synchronized (this) { return new BalanceResponse(balance); }
        });
    }

    public Mono<PaymentResponse> pay(PaymentRequest request) {
        return Mono.fromCallable(() -> debit(request)).subscribeOn(Schedulers.boundedElastic());
    }

    public Mono<PaymentResponse> payment(String key) {
        return Mono.fromSupplier(() -> {
            synchronized (this) {
                PaymentResponse result = payments.get(key);
                if (result == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Платёж не найден");
                return result;
            }
        });
    }

    private synchronized PaymentResponse debit(PaymentRequest request) throws IOException {
        if (request == null || request.getKey() == null || request.getKey().isBlank()
                || request.getKey().length() > 100 || request.getAmount() == null || request.getAmount() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неверные данные платежа");
        }
        PaymentResponse previous = payments.get(request.getKey());
        if (previous != null) {
            if (!previous.getAmount().equals(request.getAmount()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ключ платежа использован с другой суммой");
            return previous;
        }
        if (balance < request.getAmount())
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "Недостаточно средств");
        long nextBalance = balance - request.getAmount();
        PaymentResponse result = new PaymentResponse(request.getKey(), request.getAmount(), nextBalance);
        // Persist the new state BEFORE acknowledging the debit; a failed write leaves memory unchanged.
        persist(nextBalance, result);
        balance = nextBalance;
        payments.put(request.getKey(), result);
        return result;
    }

    private void persist(long nextBalance, PaymentResponse addition) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "payment-", ".tmp");
        try {
            try (var output = new DataOutputStream(Files.newOutputStream(temporary))) {
                output.writeInt(1);
                output.writeLong(nextBalance);
                output.writeInt(payments.size() + 1);
                for (PaymentResponse value : payments.values()) write(output, value);
                write(output, addition);
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void write(DataOutputStream output, PaymentResponse payment) throws IOException {
        output.writeUTF(payment.getKey());
        output.writeLong(payment.getAmount());
        output.writeLong(payment.getBalance());
    }
}
