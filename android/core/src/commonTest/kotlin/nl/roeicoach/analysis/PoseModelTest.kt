package nl.roeicoach.analysis

import kotlin.test.Test
import kotlin.test.assertEquals

class PoseModelTest {
    @Test
    fun heavyForRecordedAnalysisAndFullForLiveAndFindingPersons() {
        assertEquals(PoseModel.HEAVY, PoseModel.forUse(PoseUse.RecordedAnalysis))
        assertEquals(PoseModel.FULL, PoseModel.forUse(PoseUse.Live))
        assertEquals(PoseModel.FULL, PoseModel.forUse(PoseUse.FindPersons))
    }

    @Test
    fun fileNamesMatchTheBundledModels() {
        assertEquals("pose_landmarker_full.task", PoseModel.FULL.fileName)
        assertEquals("pose_landmarker_heavy.task", PoseModel.HEAVY.fileName)
        assertEquals("models/pose_landmarker_heavy.task", PoseModel.HEAVY.asset)
    }
}
