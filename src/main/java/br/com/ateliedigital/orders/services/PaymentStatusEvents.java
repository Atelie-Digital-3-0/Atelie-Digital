package br.com.ateliedigital.orders.services;

import br.com.ateliedigital.orders.enums.PaymentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

public class PaymentStatusEvents {
    public static final String CHANNEL = "orders.payment.status";
    private static final Logger log = LoggerFactory.getLogger(PaymentStatusEvents.class);
    private final StringRedisTemplate redis;
    private final ConcurrentHashMap<UUID, CopyOnWriteArrayList<SseEmitter>> listeners = new ConcurrentHashMap<>();

    public PaymentStatusEvents(StringRedisTemplate redis) { this.redis = redis; }

    public SseEmitter subscribe(UUID checkoutId, Supplier<PaymentStatus> currentStatus) {
        var emitter = new SseEmitter(1_200_000L);
        listeners.computeIfAbsent(checkoutId, ignored -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable remove = () -> remove(checkoutId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        try {
            var status = currentStatus.get();
            send(emitter, status);
            if (status == PaymentStatus.PAID || status == PaymentStatus.EXPIRED ||
                    status == PaymentStatus.CANCELLED || status == PaymentStatus.FAILED) {
                remove.run();
                emitter.complete();
            }
        } catch (RuntimeException | IOException failure) {
            remove.run();
            emitter.completeWithError(failure);
        }
        return emitter;
    }

    public void publish(UUID checkoutId, PaymentStatus status) {
        deliver(checkoutId + "|" + status.name());
        try {
            redis.convertAndSend(CHANNEL, checkoutId + "|" + status.name());
        } catch (RuntimeException failure) {
            log.warn("Payment status notification failed for checkout {}", checkoutId, failure);
        }
    }

    public void deliver(String message) {
        int separator = message.indexOf('|');
        if (separator < 0) return;
        UUID checkoutId;
        PaymentStatus status;
        try {
            checkoutId = UUID.fromString(message.substring(0, separator));
            status = PaymentStatus.valueOf(message.substring(separator + 1));
        } catch (IllegalArgumentException invalid) { return; }
        for (var emitter : listeners.getOrDefault(checkoutId, new CopyOnWriteArrayList<>())) {
            try {
                send(emitter, status);
                if (status == PaymentStatus.PAID || status == PaymentStatus.EXPIRED ||
                        status == PaymentStatus.CANCELLED || status == PaymentStatus.FAILED) {
                    remove(checkoutId, emitter);
                    emitter.complete();
                }
            }
            catch (IOException | RuntimeException failure) { remove(checkoutId, emitter); }
        }
    }

    private void send(SseEmitter emitter, PaymentStatus status) throws IOException {
        emitter.send(SseEmitter.event().name("status").data(status.name()));
    }

    private void remove(UUID checkoutId, SseEmitter emitter) {
        var subscribers = listeners.get(checkoutId);
        if (subscribers == null) return;
        subscribers.remove(emitter);
        if (subscribers.isEmpty()) listeners.remove(checkoutId, subscribers);
    }
}
