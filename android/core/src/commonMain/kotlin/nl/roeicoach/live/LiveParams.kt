package nl.roeicoach.live

/**
 * Parameters of the live mode (phase 3). Everything that is a threshold or time constant is here, with the reason.
 */
object LiveParams {
    /**
     * Show the stroke : recovery ratio in Live on the water: only with catch/release on the blade ("Experimental" setting, [nl.roeicoach.core.EventDefinition.BLADE]); with the
     * hand extrema the ratio deviates too much from the coach on some recordings (see docs/analyse-algoritmes.md). The calculation always runs along. The Ergometer mode shows its
     * own ratio (PM5), independent of this.
     */
    fun showRatio(def: nl.roeicoach.core.EventDefinition): Boolean = def == nl.roeicoach.core.EventDefinition.BLADE

    // ---- rower size (trunk length shoulder-hip in pixels of the analysis image, i.e. 1080p source pixels) ----
    /** Soft warning: the rower is small; the analysis still works but becomes less accurate. The coach clip worked well with trunk 66-75 px. */
    const val SIZE_SOFT_PX = 60.0
    /** Hard warning: too small for a reliable analysis (45 px = ~4% of 1080p). */
    const val SIZE_HARD_PX = 45.0
    /** Back to "good" only at threshold x this factor (hysteresis, so the message does not flicker). */
    const val SIZE_RECOVER_FACTOR = 1.1
    /** Number of frames over which the trunk length is median-filtered (1 s at 30 fps). */
    const val SIZE_MEDIAN_FRAMES = 30

    // ---- automatic zoom (off by default) ----
    /** Target: trunk between these values (px); within the range nothing happens (dead zone = hysteresis). */
    const val ZOOM_TARGET_MIN_PX = 90.0
    const val ZOOM_TARGET_MAX_PX = 120.0
    /** Minimum time between two zoom steps and the time the measurement needs after a step to stabilise (no pumping). */
    const val ZOOM_MIN_INTERVAL_MS = 4000L
    /** Maximum step per command (factor), so the rower does not slide out of the tracking frame. */
    const val ZOOM_MAX_STEP = 1.2
    /** Measurement window after a zoom step before the next is allowed (the first ~1 s after a step the analysis is restarted). */
    const val ZOOM_SETTLE_MS = 2500L

    // ---- analysis speed ----
    /** Target fps of the analysis (the recording itself stays 30 fps): 15 fps is as good as 30 for SPM and ratio (measurement 0.8.0, see docs/analyse-algoritmes.md). */
    const val FPS_FULL = 15.0
    /** Fallback if the device does not reach 15 fps. */
    const val FPS_FALLBACK = 10.0
    /** Average processing time per frame above which the analysis goes to the fallback (budget 66 ms at 15 fps, with margin for camera and recording). */
    const val SLOW_MS = 55.0
    /** Only below this value (averaged over [RECOVER_HOLD_SEC]) back to the target fps. */
    const val FAST_MS = 40.0
    const val GOVERNOR_WINDOW_FRAMES = 60
    const val RECOVER_HOLD_SEC = 10.0

    // ---- stroke detection ----
    /** Time window the calculation core sees (s): just over 3 strokes at 20 strokes/min. */
    const val WINDOW_SEC = 12.0
    /** Stroke detection and tempo (cheap, ~5 ms): this often. */
    const val FAST_INTERVAL_MS = 300L

    // ---- adaptive hull tracking (gallery analysis only, see HullStep) ----
    /** If the boat point is reliable (share ok over the last N measurements), then hull tracking on every 2nd frame. */
    const val HULL_SKIP_TAP_OK_FRACTION = 0.9
    const val HULL_SKIP_TAP_WINDOW = 30

    // ---- GPS ----
    const val GPS_WINDOW_SEC = 5.0
    /** Horizontal accuracy (m) above which "GPS weak" follows, and the maximum age of the last fix (s). */
    const val GPS_POOR_ACCURACY_M = 20.0
    const val GPS_STALE_SEC = 4.0
    const val GPS_INTERVAL_MS = 1000L
    /** Below this speed (m/s) no split (standing still: 500 m / 0 = infinity). */
    const val GPS_MIN_SPEED = 0.5
}
