package nl.roeicoach.sessions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.roeicoach.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Teksten met een procentteken worden zonder formaatargumenten opgehaald: er mag nooit "%%" op het scherm of in de PDF staan, en een tekst met argumenten moet netjes formatteren. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StringsPercentTest {
    @Test fun percentRendersOnce() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (id in listOf(R.string.kpi_legsExtPct, R.string.kpi_restShare, R.string.rp_key_legsext_unit, R.string.kpi_peakPos, R.string.rp_b_legs, R.string.ov_web_hint, R.string.crew_web_hint)) {
            val t = ctx.getString(id)
            assertTrue(t, t.contains("%"))
            assertFalse(t, t.contains("%%"))
        }
        // elke tekst met "%%" moet ook een genummerd formaatargument hebben (anders wordt hij zonder opmaak opgehaald en staat er "%%" op het scherm)
        val bad = R.string::class.java.fields.map { it.name to ctx.getString(it.getInt(null)) }
            .filter { (_, v) -> v.contains("%%") && !Regex("%\\d+\\$[sdf]").containsMatchIn(v.replace("%%", "")) }
        assertTrue("teksten met %% zonder argument: $bad", bad.isEmpty())
        // met argumenten: de teksten zonder % blijven formatteerbaar
        assertTrue(ctx.getString(R.string.crew_title, "x").contains("x"))
    }
}
