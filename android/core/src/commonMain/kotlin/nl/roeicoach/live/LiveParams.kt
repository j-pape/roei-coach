package nl.roeicoach.live

/**
 * Parameters van de live-stand (fase 3). Alles wat een drempel of tijdconstante is staat hier, met de reden erbij.
 */
object LiveParams {
    /**
     * Toon de verhouding haal : recover in Live op het water: alleen met inpik/uitpik op het blad (instelling "Experimenteel", [nl.roeicoach.core.EventDefinition.BLADE]); met de
     * handextrema wijkt de verhouding op sommige opnames te veel af van de coach (zie docs/analyse-algoritmes.md). De berekening loopt altijd mee. De Ergometer-stand toont zijn
     * eigen verhouding (PM5) los hiervan.
     */
    fun showRatio(def: nl.roeicoach.core.EventDefinition): Boolean = def == nl.roeicoach.core.EventDefinition.BLADE

    // ---- roeiergrootte (romplengte schouder-heup in pixels van het analysebeeld, dus 1080p-bronpixels) ----
    /** Zachte waarschuwing: de roeier is klein; de analyse werkt nog maar wordt minder nauwkeurig. De coach-clip werkte goed met romp 66-75 px. */
    const val SIZE_SOFT_PX = 60.0
    /** Harde waarschuwing: te klein voor een betrouwbare analyse (45 px = ~4% van 1080p). */
    const val SIZE_HARD_PX = 45.0
    /** Terug naar "goed" pas bij drempel x deze factor (hysterese, zodat de melding niet knippert). */
    const val SIZE_RECOVER_FACTOR = 1.1
    /** Aantal beelden waarover de romplengte wordt gemedianeerd (1 s bij 30 fps). */
    const val SIZE_MEDIAN_FRAMES = 30

    // ---- automatisch zoomen (standaard uit) ----
    /** Doel: romp tussen deze waarden (px); binnen het gebied gebeurt er niets (dode zone = hysterese). */
    const val ZOOM_TARGET_MIN_PX = 90.0
    const val ZOOM_TARGET_MAX_PX = 120.0
    /** Minimale tijd tussen twee zoomstappen en de tijd die de meting na een stap nodig heeft om te stabiliseren (geen pompen). */
    const val ZOOM_MIN_INTERVAL_MS = 4000L
    /** Maximale stap per commando (factor), zodat de roeier niet uit het volgkader schuift. */
    const val ZOOM_MAX_STEP = 1.2
    /** Meetvenster na een zoomstap voordat de volgende mag (de eerste ~1 s na een stap is de analyse herstart). */
    const val ZOOM_SETTLE_MS = 2500L

    // ---- analyse-snelheid ----
    /** Streef-fps van de analyse (de opname zelf blijft 30 fps): 15 fps is voor SPM en verhouding even goed als 30 (meting 0.8.0, zie docs/analyse-algoritmes.md). */
    const val FPS_FULL = 15.0
    /** Terugval als het toestel de 15 fps niet haalt. */
    const val FPS_FALLBACK = 10.0
    /** Gemiddelde verwerkingstijd per beeld waarboven de analyse naar de terugval gaat (budget 66 ms bij 15 fps, met marge voor camera en opname). */
    const val SLOW_MS = 55.0
    /** Pas onder deze waarde (gemiddeld over [RECOVER_HOLD_SEC]) terug naar de streef-fps. */
    const val FAST_MS = 40.0
    const val GOVERNOR_WINDOW_FRAMES = 60
    const val RECOVER_HOLD_SEC = 10.0

    // ---- haaldetectie ----
    /** Tijdvenster dat de rekenkern ziet (s): ruim 3 halen bij 20 slagen/min. */
    const val WINDOW_SEC = 12.0
    /** Haaldetectie en tempo (goedkoop, ~5 ms): zo vaak. */
    const val FAST_INTERVAL_MS = 300L

    // ---- romp-volgen adaptief (alleen de galerij-analyse, zie HullStep) ----
    /** Is het bootpunt betrouwbaar (aandeel ok over de laatste N metingen), dan elk 2e beeld romp-volgen. */
    const val HULL_SKIP_TAP_OK_FRACTION = 0.9
    const val HULL_SKIP_TAP_WINDOW = 30

    // ---- GPS ----
    const val GPS_WINDOW_SEC = 5.0
    /** Horizontale nauwkeurigheid (m) waarboven "GPS zwak" volgt, en de maximale ouderen van de laatste fix (s). */
    const val GPS_POOR_ACCURACY_M = 20.0
    const val GPS_STALE_SEC = 4.0
    const val GPS_INTERVAL_MS = 1000L
    /** Onder deze snelheid (m/s) geen split (stilstaan: 500 m / 0 = oneindig). */
    const val GPS_MIN_SPEED = 0.5
}
