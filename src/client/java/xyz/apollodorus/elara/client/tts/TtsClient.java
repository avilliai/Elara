package xyz.apollodorus.elara.client.tts;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.apollodorus.elara.config.ConfigManager;
import xyz.apollodorus.elara.config.ElaraConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Breeze TTS Client with Bounded Auto-Cancelling Queue &amp; Priority Voice Gating:
 * <ul>
 *   <li><b>Valid-Endpoint Guard</b>: silently skips all work unless a valid {@code http(s)://host...} TTS URL is configured and enabled.</li>
 *   <li><b>Important vs. Casual Priority</b>:
 *     <ul>
 *       <li>{@code important = true} (direct player chat replies, 2077 intimate/interactive scenes, rescues, milestones):
 *           ALWAYS synthesizes (100%) and immediately preempts any slow in-flight casual synthesis/playback!</li>
 *       <li>{@code important = false} (routine daily work/idle/ambient remarks): randomly triggered at
 *           {@code tts.casualVoiceChance} (default 30%, configurable 0%..100%) with spacing so she never feels noisy!</li>
 *     </ul>
 *   </li>
 *   <li><b>Bounded Queue Auto-Cancel ({@code tts.maxQueueSize}, 1..6, default 2)</b>:
 *     <ul>
 *       <li>When synthesis lags behind speech and the queue fills, stale/oldest entries are automatically cancelled.</li>
 *       <li>At {@code maxQueueSize == 1}, any slow in-flight synthesis is immediately cancelled as soon as a newer line arrives!</li>
 *       <li>Stale queued entries that exceed wait age (10s casual / 20s important) are automatically dropped before HTTP or playback!</li>
 *     </ul>
 *   </li>
 * </ul>
 */
public final class TtsClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("elara/tts");
    private static final Gson GSON = new Gson();
    private static final long MIN_CASUAL_VOICE_GAP_MS = 6_000L;
    private static final long STALE_CASUAL_MS = 10_000L;
    private static final long STALE_IMPORTANT_MS = 20_000L;

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    private static final class VoiceJob {
        final String text;
        final boolean formTwo;
        final boolean important;
        final long enqueuedAtMs;
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        volatile boolean playing = false;
        volatile CompletableFuture<HttpResponse<byte[]>> httpFuture = null;

        VoiceJob(String text, boolean formTwo, boolean important, long enqueuedAtMs) {
            this.text = text;
            this.formTwo = formTwo;
            this.important = important;
            this.enqueuedAtMs = enqueuedAtMs;
        }

        void cancelNow() {
            if (cancelled.compareAndSet(false, true)) {
                CompletableFuture<HttpResponse<byte[]>> f = httpFuture;
                if (f != null && !f.isDone()) {
                    f.cancel(true);
                }
                if (playing) {
                    AudioPlayback.stopActive();
                }
            }
        }
    }

    private static final Object LOCK = new Object();
    private static final Deque<VoiceJob> PENDING = new ArrayDeque<>();
    private static volatile VoiceJob currentJob = null;
    private static volatile long lastCasualAcceptedMs = 0L;
    private static volatile boolean workerStarted = false;

    private TtsClient() {}

    /** Strictly checks whether a valid HTTP(S) Breeze TTS endpoint is configured and audible. */
    public static boolean isVoiceConfigured(ElaraConfig.Tts cfg) {
        if (cfg == null || !cfg.enabled || cfg.volume <= 0.001) return false;
        if (cfg.url == null || cfg.url.isBlank()) return false;
        String u = cfg.url.trim();
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false;
        try {
            URI uri = URI.create(resolveEndpoint(u));
            return uri.getHost() != null && !uri.getHost().isBlank();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void speak(String text, boolean formTwo) {
        speak(text, formTwo, false);
    }

    public static void speak(String text, boolean formTwo, boolean important) {
        ElaraConfig.Tts cfg = ConfigManager.get().tts;
        // No valid TTS endpoint configured -> quietly do nothing!
        if (!isVoiceConfigured(cfg) || text == null || text.isBlank()) return;

        String cleaned = cleanForSpeech(text);
        if (cleaned.isBlank()) return;

        long now = System.currentTimeMillis();

        // Daily/ambient voice random gating (important events ALWAYS bypass this and trigger 100%!)
        if (!important) {
            double chance = Math.max(0.0, Math.min(1.0, cfg.casualVoiceChance));
            if (chance <= 0.001) return;
            if (chance < 0.999) {
                if (now - lastCasualAcceptedMs < MIN_CASUAL_VOICE_GAP_MS) return;
                if (ThreadLocalRandom.current().nextDouble() > chance) return;
            }
        }

        int maxQ = Math.max(1, Math.min(6, cfg.maxQueueSize));
        VoiceJob incoming = new VoiceJob(cleaned, formTwo, important, now);

        synchronized (LOCK) {
            ensureWorkerStartedLocked();

            // Never let a casual ambient line interrupt or queue behind an active/pending important speech!
            if (!important && hasImportantActivityLocked()) {
                return;
            }

            // Important event immediately cancels any slow in-flight casual synthesis/playback!
            if (important && currentJob != null && !currentJob.important) {
                currentJob.cancelNow();
            }

            // If user set queue size = 1 (latest-only mode), cancel slow in-flight synthesis that hasn't played yet!
            if (maxQ == 1 && currentJob != null && !currentJob.playing) {
                if (important || !currentJob.important) {
                    currentJob.cancelNow();
                }
            }

            // Drop any stale waiting entries first
            pruneStaleLocked(now);

            // Auto-cancel excess waiting entries when queue is full!
            while (PENDING.size() >= maxQ) {
                if (!evictOneLocked(important)) {
                    // Queue is full of higher-priority important lines and incoming is casual -> drop incoming cleanly
                    return;
                }
            }

            if (!important) {
                lastCasualAcceptedMs = now;
            }
            PENDING.addLast(incoming);
            LOCK.notifyAll();
        }
    }

    /** Immediately clears all queued TTS items and cancels any active synthesis/playback (e.g. when disabling TTS). */
    public static void cancelAll() {
        synchronized (LOCK) {
            for (VoiceJob j : PENDING) j.cancelNow();
            PENDING.clear();
            if (currentJob != null) currentJob.cancelNow();
            LOCK.notifyAll();
        }
    }

    private static boolean hasImportantActivityLocked() {
        if (currentJob != null && currentJob.important && !currentJob.cancelled.get()) return true;
        for (VoiceJob j : PENDING) {
            if (j.important && !j.cancelled.get()) return true;
        }
        return false;
    }

    private static void pruneStaleLocked(long now) {
        Iterator<VoiceJob> it = PENDING.iterator();
        while (it.hasNext()) {
            VoiceJob j = it.next();
            long limit = j.important ? STALE_IMPORTANT_MS : STALE_CASUAL_MS;
            if (j.cancelled.get() || (now - j.enqueuedAtMs) > limit) {
                j.cancelNow();
                it.remove();
            }
        }
    }

    /** Evicts one pending item (preferring oldest casual first); returns false if nothing can be evicted for {@code incomingImportant}. */
    private static boolean evictOneLocked(boolean incomingImportant) {
        Iterator<VoiceJob> it = PENDING.iterator();
        while (it.hasNext()) {
            VoiceJob j = it.next();
            if (!j.important) {
                j.cancelNow();
                it.remove();
                return true;
            }
        }
        if (incomingImportant && !PENDING.isEmpty()) {
            VoiceJob oldest = PENDING.pollFirst();
            if (oldest != null) oldest.cancelNow();
            return true;
        }
        return false;
    }

    private static void ensureWorkerStartedLocked() {
        if (workerStarted) return;
        workerStarted = true;
        Thread worker = new Thread(TtsClient::workerLoop, "elara-tts-queue");
        worker.setDaemon(true);
        worker.start();
    }

    private static void workerLoop() {
        while (true) {
            VoiceJob job;
            synchronized (LOCK) {
                while (PENDING.isEmpty()) {
                    currentJob = null;
                    try {
                        LOCK.wait();
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                pruneStaleLocked(System.currentTimeMillis());
                job = PENDING.pollFirst();
                currentJob = job;
            }
            if (job == null || job.cancelled.get()) continue;
            try {
                processJob(job);
            } finally {
                synchronized (LOCK) {
                    if (currentJob == job) currentJob = null;
                }
            }
        }
    }

    private static void processJob(VoiceJob job) {
        ElaraConfig.Tts live = ConfigManager.get().tts;
        if (!isVoiceConfigured(live) || job.cancelled.get()) return;

        long now = System.currentTimeMillis();
        long maxWait = job.important ? STALE_IMPORTANT_MS : STALE_CASUAL_MS;
        if ((now - job.enqueuedAtMs) > maxWait) return;

        try {
            String endpoint = resolveEndpoint(live.url);
            String activeSpeaker = resolveSpeaker(live, job.formTwo);
            JsonObject payload = buildPayload(live, job.text, job.formTwo, activeSpeaker);
            int timeoutSec = Math.max(5, Math.min(45, live.requestTimeoutSeconds));
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(timeoutSec))
                .header("Content-Type", "application/json; charset=utf-8");
            if (live.apiKey != null && !live.apiKey.isBlank()) {
                String k = live.apiKey.trim();
                rb.header("Authorization", "Bearer " + k);
                rb.header("X-API-Key", k);
            }
            HttpRequest req = rb.POST(HttpRequest.BodyPublishers.ofString(GSON.toJson(payload), StandardCharsets.UTF_8)).build();
            CompletableFuture<HttpResponse<byte[]>> fut = HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofByteArray());
            job.httpFuture = fut;
            if (job.cancelled.get()) {
                fut.cancel(true);
                return;
            }

            HttpResponse<byte[]> resp = fut.get(timeoutSec + 2L, TimeUnit.SECONDS);
            if (job.cancelled.get()) return;

            // Re-check staleness & preemption AFTER slow HTTP synthesis completes!
            ElaraConfig.Tts afterCfg = ConfigManager.get().tts;
            if (!isVoiceConfigured(afterCfg)) return;
            synchronized (LOCK) {
                int maxQ = Math.max(1, Math.min(6, afterCfg.maxQueueSize));
                if (maxQ == 1 && !PENDING.isEmpty()) {
                    // Newer line arrived while this slow synthesis ran -> skip stale audio!
                    return;
                }
                if (!job.important) {
                    for (VoiceJob p : PENDING) {
                        if (p.important && !p.cancelled.get()) return;
                    }
                }
            }

            if (resp.statusCode() / 100 == 2 && resp.body() != null && resp.body().length > 44) {
                job.playing = true;
                AudioPlayback.playInterruptible(resp.body(), (float) afterCfg.volume, 0.0f, job.cancelled);
            } else {
                LOGGER.warn("[elara] Breeze TTS HTTP {} (endpoint={}, speaker={})",
                    resp.statusCode(), endpoint, activeSpeaker.isBlank() ? "<default>" : activeSpeaker);
            }
        } catch (CancellationException ignored) {
            // Cleanly auto-cancelled by newer/higher-priority voice line!
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            if (!job.cancelled.get()) {
                LOGGER.warn("[elara] Breeze TTS failed: {}", e.toString());
            }
        }
    }

    private static String resolveSpeaker(ElaraConfig.Tts cfg, boolean formTwo) {
        if (formTwo && cfg.speakerForm2 != null && !cfg.speakerForm2.isBlank()) {
            return cfg.speakerForm2.trim();
        }
        return cfg.speaker == null ? "" : cfg.speaker.trim();
    }

    private static String resolveEndpoint(String rawUrl) {
        String u = rawUrl.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (u.endsWith("/tts") || u.endsWith("/speech")) return u;
        return u + "/tts";
    }

    private static JsonObject buildPayload(ElaraConfig.Tts cfg, String text, boolean formTwo, String activeSpeaker) {
        JsonObject body = new JsonObject();
        body.addProperty("text", text);
        if (activeSpeaker != null && !activeSpeaker.isBlank()) {
            body.addProperty("speaker", activeSpeaker);
        }
        String fmt = (cfg.outputFormat != null && !cfg.outputFormat.isBlank()) ? cfg.outputFormat.trim() : "wav";
        body.addProperty("output_format", fmt);
        body.addProperty("speed", cfg.speed > 0.0 ? cfg.speed : 1.0);
        body.addProperty("volume", 1.0);
        String instruction = (cfg.instruction != null && !cfg.instruction.isBlank())
            ? cfg.instruction.trim()
            : (formTwo ? "语速稍快、认真清亮" : "甜俏轻快、自然灵动少女感");
        if (!instruction.isBlank()) body.addProperty("instruction", instruction);
        if (cfg.extraParams != null) {
            for (Map.Entry<String, String> e : cfg.extraParams.entrySet()) {
                if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null) {
                    body.addProperty(e.getKey().trim(), e.getValue());
                }
            }
        }
        return body;
    }

    private static String cleanForSpeech(String text) {
        String s = text
            .replaceAll("（[^）]{1,30}）", " ")
            .replaceAll("\\([^\\)]{1,30}\\)", " ")
            .replaceAll("[♪♡★☆✧✦~～]+", " ")
            .replaceAll("\\s+", " ")
            .trim();
        return s.isBlank() ? text.trim() : s;
    }
}
