package nl.roeicoach.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.roeicoach.core.EventDefinition
import nl.roeicoach.core.TrailMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The shared AppSettings on SharedPreferences "settings" with the same keys as before phase 9b-2: existing user settings are preserved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppSettingsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private fun prefs() = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    @Test fun defaults() {
        prefs().edit().clear().commit()
        val s = AppSettings(SharedPreferencesStore(prefs()))
        assertFalse(s.useGpu); assertEquals(0, s.heightCm); assertEquals(TrailMode.Normal, s.trail)
        assertTrue(s.ergSounds); assertFalse(s.bladeEvents)
        assertEquals(EventDefinition.HAND_EXTREMA, s.eventDefinition); assertNull(s.defaultHeightOrNull())
    }

    @Test fun readsValuesWrittenByTheOldAppSettings() {
        // this is how the old AppSettings in :app wrote (keys and types)
        prefs().edit().clear().putBoolean("gpu", true).putInt("height", 183).putString("trail", "Back").putBoolean("ergSounds", false).putBoolean("bladeEvents", true).commit()
        val s = AppSettings(SharedPreferencesStore(prefs()))
        assertTrue(s.useGpu); assertEquals(183, s.heightCm); assertEquals(TrailMode.Back, s.trail)
        assertFalse(s.ergSounds); assertTrue(s.bladeEvents)
        assertEquals(EventDefinition.BLADE, s.eventDefinition); assertEquals(183, s.defaultHeightOrNull())
    }

    @Test fun unknownTrailFallsBackToNormal() {
        prefs().edit().clear().putString("trail", "onzin").commit()
        assertEquals(TrailMode.Normal, AppSettings(SharedPreferencesStore(prefs())).trail)
    }

    @Test fun updatesAreWrittenUnderTheSameKeys() {
        prefs().edit().clear().commit()
        val s = AppSettings(SharedPreferencesStore(prefs()))
        s.updateGpu(true); s.updateHeight(175); s.updateTrail(TrailMode.Hand); s.updateErgSounds(false); s.updateBladeEvents(true)
        val p = prefs()
        assertTrue(p.getBoolean("gpu", false)); assertEquals(175, p.getInt("height", 0)); assertEquals("Hand", p.getString("trail", null))
        assertFalse(p.getBoolean("ergSounds", true)); assertTrue(p.getBoolean("bladeEvents", false))
    }

    @Test fun getReturnsOneInstance() {
        assertTrue(AppSettings.get(ctx) === AppSettings.get(ctx))
    }
}
