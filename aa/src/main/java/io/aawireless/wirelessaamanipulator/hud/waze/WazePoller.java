package io.aawireless.wirelessaamanipulator.hud.waze;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Collections;
import java.util.List;

import io.aawireless.wirelessaamanipulator.hud.CarLocationStore;
import io.aawireless.wirelessaamanipulator.hud.Geo;

/**
 * Background loop that polls the Waze API around the car's current position and
 * publishes the latest POLICE alerts for the compass renderer to read.
 *
 * Position, heading and SPEED come from {@link CarLocationStore} (the AA location
 * stream), never from the phone's GPS.
 *
 * <h3>Speed-adaptive interval (quota saver)</h3>
 * The query box reaches {@code boxHalfM} ahead of the car, so a fixed poll interval
 * forces a bad trade-off: the forward buffer is outrun once you drive faster than
 * {@code boxReach / interval} (e.g. a 10 km box at 300 s covers 120 km/h, but at
 * 600 s only 60 km/h). Instead of polling at the fast rate everywhere, the interval
 * is derived from the car's current speed so the buffer is never outrun AND requests
 * aren't wasted when slow:
 * <pre>interval = clamp(boxReach * SAFETY / speed, minInterval, maxInterval)</pre>
 * On top of that, polling is <b>skipped entirely while the car is parked / stopped</b>
 * (speed below {@link #PARKED_SPEED_MPS}), which is where a fixed interval burns the
 * most quota for nothing. The user's configured interval is treated as the MINIMUM
 * (fastest) interval, so this change can only lower the request rate, never raise it.
 *
 * <h3>Quota safety</h3>
 * The next-allowed poll time is PERSISTED, so reconnects (each of which spawns a fresh
 * poller in a new process) can't each fire an immediate call - the interval is honoured
 * across restarts. Errors back off progressively (never faster than the min interval)
 * and a 429/403 backs off for an hour rather than hammering.
 */
public final class WazePoller {

    private static final String TAG = "WazePoller";
    private static final String PREFS = "AA_SETTINGS";
    private static final String KEY_NEXT_ALLOWED = "waze_next_allowed_millis";

    /** Default half-width of the query box around the car = a 10 km radius. */
    private static final double DEFAULT_BOX_HALF_M = 10_000.0;
    /** Default slowest interval (used when crawling); the user's setting is the fastest. */
    private static final long DEFAULT_MAX_INTERVAL_MS = 15L * 60 * 1000;
    /** Absolute floor on any interval, to protect the quota. */
    private static final long MIN_INTERVAL_FLOOR_MS = 15_000L;
    /** Fraction of the forward reach we aim to refresh within (leaves a margin before the edge). */
    private static final double COVERAGE_SAFETY = 0.85;
    /** At or below this ground speed the car counts as parked/stopped -> don't spend a request. */
    private static final double PARKED_SPEED_MPS = 1.0; // ~3.6 km/h
    /** How often to re-check for movement while parked (no API call). */
    private static final long PARKED_RECHECK_MS = 15_000L;
    /** Skip polling if the location fix is older than this (car stream went quiet). */
    private static final long STALE_FIX_MS = 30_000L;
    /** Back off this long after quota/rate-limit (429/403). */
    private static final long QUOTA_BACKOFF_MS = 60L * 60 * 1000;
    /** Cap for exponential error backoff. */
    private static final long MAX_ERROR_BACKOFF_MS = 30L * 60 * 1000;
    private static final int MAX_ALERTS = 50;

    private final Context ctx;
    private final SharedPreferences prefs;
    private final WazeClient client;
    /** Fastest poll interval (used at high speed); the user's configured value. */
    private final long minIntervalMs;
    /** Slowest poll interval (used when crawling). */
    private final long maxIntervalMs;
    /** Half-width of the query box in metres (forward reach of the box). */
    private final double boxHalfM;
    private long errorBackoffMs;
    /** True while the persisted gate was set by a SUCCESSFUL poll's speed-based interval (not by a
     *  quota/error back-off), so a later speed-up may pull the next poll earlier. In-memory only. */
    private boolean gateIsSpeedBased = false;

    private volatile Thread thread;
    private volatile boolean running;
    private volatile List<PoliceAlert> latest = Collections.emptyList();
    private volatile long lastSuccessMs = 0;
    private volatile boolean lastFailed = false;

    /** Epoch millis of the last successful fetch (0 = none yet). */
    public long getLastSuccessMs() { return lastSuccessMs; }
    /** True if the most recent poll attempt failed (network/quota). */
    public boolean isFailing() { return lastFailed; }

    /**
     * @param pollIntervalMs the user's configured interval; used as the MINIMUM (fastest)
     *                       interval for the speed-adaptive loop.
     */
    public WazePoller(Context ctx, String apiKey, long pollIntervalMs) {
        this(ctx, apiKey, pollIntervalMs, DEFAULT_MAX_INTERVAL_MS, DEFAULT_BOX_HALF_M);
    }

    /**
     * @param minIntervalMs fastest poll interval (at high speed); floored to protect the quota.
     * @param maxIntervalMs slowest poll interval (when crawling); never below minIntervalMs.
     * @param boxHalfM      half-width of the query box in metres (its forward reach).
     */
    public WazePoller(Context ctx, String apiKey, long minIntervalMs, long maxIntervalMs, double boxHalfM) {
        this.ctx = ctx.getApplicationContext();
        this.prefs = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.client = new WazeClient(ctx, apiKey);
        this.minIntervalMs = Math.max(MIN_INTERVAL_FLOOR_MS, minIntervalMs);
        this.maxIntervalMs = Math.max(this.minIntervalMs, maxIntervalMs);
        this.boxHalfM = boxHalfM > 0 ? boxHalfM : DEFAULT_BOX_HALF_M;
        this.errorBackoffMs = this.minIntervalMs;
    }

    /** Most recent successful fetch; never null. */
    public List<PoliceAlert> getLatestAlerts() {
        return latest;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        Thread t = new Thread(this::loop, "waze-poller");
        t.setDaemon(true);
        thread = t;
        t.start();
        Log.d(TAG, "WazePoller started (interval " + (minIntervalMs / 1000) + "-"
                + (maxIntervalMs / 1000) + "s, box " + Math.round(boxHalfM / 1000) + "km)");
    }

    public synchronized void stop() {
        running = false;
        Thread t = thread;
        thread = null;
        if (t != null) t.interrupt();
        latest = Collections.emptyList();
        Log.d(TAG, "WazePoller stopped");
    }

    private void loop() {
        while (running) {
            try {
                long now = System.currentTimeMillis();
                long nextAllowed = prefs.getLong(KEY_NEXT_ALLOWED, 0);

                // Clock moved backwards or absurd future value -> reset the gate.
                if (nextAllowed > now + QUOTA_BACKOFF_MS) nextAllowed = 0;

                if (now < nextAllowed && !speedUpMakesPollDue(now)) {
                    sleep(Math.min(nextAllowed - now, 20_000L));
                    continue;
                }
                if (!CarLocationStore.hasFix() || CarLocationStore.ageMillis() > STALE_FIX_MS) {
                    // Due, but no fresh location yet - wait for one WITHOUT consuming a call.
                    sleep(10_000L);
                    continue;
                }

                double speedMps = CarLocationStore.getSpeedMps();
                if (!Double.isNaN(speedMps) && speedMps <= PARKED_SPEED_MPS) {
                    // Parked / stopped - don't spend a request; just watch for movement.
                    sleep(PARKED_RECHECK_MS);
                    continue;
                }

                pollOnce();
                lastSuccessMs = System.currentTimeMillis();       // for the on-cluster status
                lastFailed = false;
                errorBackoffMs = minIntervalMs;                   // reset backoff on success
                setNextAllowed(System.currentTimeMillis() + nextIntervalMs(speedMps));
                gateIsSpeedBased = true;

            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            } catch (WazeClient.QuotaException q) {
                Log.w(TAG, "Quota/rate limit hit - backing off " + (QUOTA_BACKOFF_MS / 60000) + " min");
                lastFailed = true;
                gateIsSpeedBased = false;
                setNextAllowed(System.currentTimeMillis() + QUOTA_BACKOFF_MS);
            } catch (Exception e) {
                Log.w(TAG, "Poll failed: " + e.getMessage() + " - backoff " + (errorBackoffMs / 1000) + "s");
                lastFailed = true;
                gateIsSpeedBased = false;
                setNextAllowed(System.currentTimeMillis() + errorBackoffMs);
                errorBackoffMs = Math.min(errorBackoffMs * 2, MAX_ERROR_BACKOFF_MS);
            }
        }
    }

    /**
     * The next poll's interval was fixed from the speed at the LAST poll. If the car has sped up since
     * (e.g. polled at 20 km/h -> up to 15 min wait, now at 120 km/h the 10 km box is outrun in ~5 min),
     * the poll is due once the interval for the CURRENT speed has passed since the last success.
     * Never shortens a quota/error back-off, and never goes below the configured minimum interval.
     */
    private boolean speedUpMakesPollDue(long now) {
        if (!gateIsSpeedBased || lastSuccessMs <= 0) return false;
        double speedMps = CarLocationStore.getSpeedMps();
        if (Double.isNaN(speedMps) || speedMps <= PARKED_SPEED_MPS) return false;
        return now >= lastSuccessMs + nextIntervalMs(speedMps);
    }

    /**
     * Poll interval for the given ground speed: short enough that the forward box
     * ({@link #boxHalfM}) isn't outrun before the next refresh, but no shorter than
     * the configured minimum and no longer than the maximum. Unknown speed (NaN) or
     * non-positive speed falls back to the minimum (safe for coverage).
     */
    private long nextIntervalMs(double speedMps) {
        if (Double.isNaN(speedMps) || speedMps <= 0) return minIntervalMs;
        long needed = (long) (boxHalfM * COVERAGE_SAFETY / speedMps * 1000.0);
        if (needed < minIntervalMs) return minIntervalMs;
        if (needed > maxIntervalMs) return maxIntervalMs;
        return needed;
    }

    private void setNextAllowed(long whenMs) {
        prefs.edit().putLong(KEY_NEXT_ALLOWED, whenMs).apply();
    }

    private void sleep(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    private void pollOnce() throws Exception {
        double lat = CarLocationStore.getLatitude();
        double lng = CarLocationStore.getLongitude();

        // Box of +/- boxHalfM around the current location.
        double[] bl = Geo.offsetMeters(lat, lng, -boxHalfM, -boxHalfM);
        double[] tr = Geo.offsetMeters(lat, lng, boxHalfM, boxHalfM);

        List<PoliceAlert> alerts = client.fetchPolice(bl[0], bl[1], tr[0], tr[1], MAX_ALERTS);
        latest = Collections.unmodifiableList(alerts);
        Log.d(TAG, "Fetched " + alerts.size() + " police alerts around "
                + String.format(java.util.Locale.US, "%.5f,%.5f", lat, lng));
    }
}
