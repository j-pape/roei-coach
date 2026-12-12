package nl.roeicoach.erg

import nl.roeicoach.core.erg.Ftms
import nl.roeicoach.core.erg.Pm5
import nl.roeicoach.shared.resources.Res
import nl.roeicoach.shared.resources.erg_err_no_rower_data
import nl.roeicoach.shared.resources.erg_err_not_pm5
import org.jetbrains.compose.resources.StringResource

enum class LinkSetupError(val res: StringResource) { NOT_PM5(Res.string.erg_err_not_pm5), NO_ROWER_DATA(Res.string.erg_err_no_rower_data) }

class LinkSetupPlan(val ops: List<LinkOp>, val forceCurve: Boolean = false, val error: LinkSetupError? = null, val noCurve: Boolean = false)

/**
 * What happens after discovering the services, as a list of operations (pure, testable): the same plan as the Android `ErgSetup`; `LinkSetupTest` compares the two.
 * PM5: read firmware, write read-out rate 250 ms (0x0034 = 2) and read it back, notifications on 0x0080 and on the force curve (0x003D and/or 0x0043) where present.
 * FTMS: notifications on Rower Data only; never a write.
 */
object LinkSetup {
    private val rateChar = LinkUuids.pm5(Pm5.SAMPLE_RATE)
    private val fwChar = LinkUuids.pm5(Pm5.FIRMWARE_REVISION)
    val mux = LinkUuids.pm5(Pm5.MULTIPLEXED)
    private val rower = LinkUuids.short(Ftms.ROWER_DATA)
    val firmware get() = fwChar
    val sampleRate get() = rateChar

    fun pm5(has: (String) -> Boolean): LinkSetupPlan {
        val c3d = has(LinkUuids.pm5(Pm5.FORCE_CURVE))
        val c43 = has(LinkUuids.pm5(Pm5.FORCE_CURVE_NEW))
        if (!has(mux)) return LinkSetupPlan(emptyList(), c3d || c43, error = LinkSetupError.NOT_PM5)
        val ops = ArrayList<LinkOp>()
        if (has(fwChar)) ops += LinkOp.Read(fwChar)
        if (has(rateChar)) { ops += LinkOp.Write(rateChar, byteArrayOf(2)); ops += LinkOp.Read(rateChar) }
        ops += LinkOp.Notify(mux)
        if (c3d) ops += LinkOp.Notify(LinkUuids.pm5(Pm5.FORCE_CURVE))
        if (c43) ops += LinkOp.Notify(LinkUuids.pm5(Pm5.FORCE_CURVE_NEW))
        return LinkSetupPlan(ops, c3d || c43, noCurve = !c3d && !c43)
    }

    fun ftms(has: (String) -> Boolean): LinkSetupPlan =
        if (!has(rower)) LinkSetupPlan(emptyList(), error = LinkSetupError.NO_ROWER_DATA) else LinkSetupPlan(listOf(LinkOp.Notify(rower)))
}
