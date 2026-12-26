package tw.nekomimi.nekogram.nexus.social;

/**
 * Pause between attempts that doubles after every failure, so an unreachable or overloaded
 * server is not asked again on every redraw.
 */
final class NexusSocialBackoff {

    private final long baseMs;
    private final long maxMs;
    private int failures;
    private long nextAttemptAt;

    NexusSocialBackoff(long baseMs, long maxMs) {
        this.baseMs = baseMs;
        this.maxMs = maxMs;
    }

    synchronized boolean canTry(long nowMs) {
        return failures == 0 || nowMs >= nextAttemptAt;
    }

    synchronized void onSuccess() {
        failures = 0;
        nextAttemptAt = 0L;
    }

    /**
     * @param retryAfterMs pause requested by the server, or 0
     * @return how long to wait before the next attempt
     */
    synchronized long onFailure(long nowMs, long retryAfterMs) {
        long delay = Math.min(maxMs, baseMs << Math.min(failures, 20));
        delay = Math.max(delay, retryAfterMs);
        failures++;
        nextAttemptAt = nowMs + delay;
        return delay;
    }
}
