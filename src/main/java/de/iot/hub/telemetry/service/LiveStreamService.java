package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.dto.LiveEvent;
import de.iot.hub.telemetry.exception.TooManyLiveViewersException;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Pushes committed readings to open browser pages over Server-Sent Events.
 * Every viewer has its own bounded queue and virtual thread, so a slow browser can delay neither
 * ingestion nor the other viewers. A viewer that falls too far behind is disconnected; browsers reconnect.
 */
@Service
public class LiveStreamService {
    static final int MAX_VIEWERS = 50;
    private static final int QUEUE_CAPACITY = 256;
    private static final int HEARTBEAT_SECONDS = 15;

    private final Set<Viewer> viewers = ConcurrentHashMap.newKeySet();

    @RequiredArgsConstructor
    private static final class Viewer {
        private final SseEmitter emitter;
        private final BlockingQueue<LiveEvent> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
        private volatile boolean open = true;
        private Thread thread;
    }

    public SseEmitter subscribe() {
        Viewer viewer = new Viewer(new SseEmitter(0L));
        viewer.thread = Thread.ofVirtual().name("live-viewer").unstarted(() -> deliver(viewer));
        synchronized (viewers) {
            if (viewers.size() >= MAX_VIEWERS) {
                throw new TooManyLiveViewersException(MAX_VIEWERS);
            }
            viewers.add(viewer);
        }
        viewer.emitter.onCompletion(() -> close(viewer));
        viewer.emitter.onError(error -> close(viewer));
        viewer.thread.start();
        return viewer.emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(LiveEvent event) {
        for (Viewer viewer : viewers) {
            if (!viewer.queue.offer(event)) {
                close(viewer);
            }
        }
    }

    /** Runs before the web server waits for open requests; otherwise every open page would delay the shutdown. */
    @EventListener(ContextClosedEvent.class)
    public void closeAll() {
        for (Viewer viewer : viewers) {
            close(viewer);
            viewer.thread.interrupt();
        }
    }

    private void close(Viewer viewer) {
        viewer.open = false;
        viewers.remove(viewer);
    }

    private void deliver(Viewer viewer) {
        try {
            viewer.emitter.send(SseEmitter.event().comment("connected"));
            while (viewer.open) {
                LiveEvent event = viewer.queue.poll(HEARTBEAT_SECONDS, TimeUnit.SECONDS);
                // The heartbeat also reveals connections that disappeared silently.
                viewer.emitter.send(event == null
                        ? SseEmitter.event().comment("heartbeat")
                        : SseEmitter.event().name("reading").data(event));
            }
            viewer.emitter.complete();
        } catch (IOException | IllegalStateException disconnected) {
            // The servlet container finishes a broken response itself.
            close(viewer);
        } catch (InterruptedException interrupted) {
            viewer.emitter.complete();
        }
    }
}
