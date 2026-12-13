package nl.roeicoach.live

import kotlin.test.Test
import kotlin.test.assertEquals

class LiveRotationTest {
    @Test
    fun theSensorIsLandscapeRightSoThatSideNeedsNoRotation() {
        assertEquals(0, cameraRotationFor(InterfaceOrientation.LandscapeRight))
        assertEquals(180, cameraRotationFor(InterfaceOrientation.LandscapeLeft))
    }

    @Test
    fun portraitNeedsAQuarterTurnEitherWay() {
        assertEquals(90, cameraRotationFor(InterfaceOrientation.Portrait))
        assertEquals(270, cameraRotationFor(InterfaceOrientation.PortraitUpsideDown))
    }

    @Test
    fun everyOrientationGivesADistinctMultipleOfNinety() {
        val all = InterfaceOrientation.entries.map { cameraRotationFor(it) }
        assertEquals(4, all.toSet().size)
        assertEquals(true, all.all { it % 90 == 0 && it in 0..270 })
    }
}
