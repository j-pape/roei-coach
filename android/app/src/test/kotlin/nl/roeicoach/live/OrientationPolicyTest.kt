package nl.roeicoach.live

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OrientationPolicyTest {
    private val log = ArrayList<OrientationRequest>()
    private val p = OrientationPolicy { log += it }

    @Test fun enterRecordStopLeaveEndsFree() {
        p.enter(); p.setRecording(false); p.setRecording(true); p.setRecording(false); p.leave()
        assertEquals(listOf(OrientationRequest.LANDSCAPE_SENSOR, OrientationRequest.LANDSCAPE_LOCKED, OrientationRequest.LANDSCAPE_SENSOR, OrientationRequest.FREE_PORTRAIT), log)
    }

    @Test fun aRecordingFlipAfterLeavingNeverPutsTheAppBackInLandscape() {
        p.enter(); p.setRecording(true)
        p.leave()
        p.setRecording(false); p.setRecording(true); p.setRecording(false) // late flips while the screen closes
        assertEquals(OrientationRequest.FREE_PORTRAIT, log.last())
        assertEquals(OrientationRequest.FREE_PORTRAIT, p.last)
    }

    @Test fun leavingWhileLockedUnlocks() {
        p.enter(); p.setRecording(true); p.leave()
        assertEquals(listOf(OrientationRequest.LANDSCAPE_SENSOR, OrientationRequest.LANDSCAPE_LOCKED, OrientationRequest.FREE_PORTRAIT), log)
    }

    @Test fun aSecondVisitStartsLandscapeAgainAndEndsFree() {
        p.enter(); p.leave(); p.enter(); p.setRecording(true); p.setRecording(false); p.leave()
        assertEquals(OrientationRequest.FREE_PORTRAIT, log.last())
        assertEquals(2, log.count { it == OrientationRequest.FREE_PORTRAIT })
    }

    @Test fun requestsAreOnlyPassedOnWhenTheyChange() {
        p.enter(); p.setRecording(false); p.setRecording(false)
        assertEquals(1, log.size)
    }
}
