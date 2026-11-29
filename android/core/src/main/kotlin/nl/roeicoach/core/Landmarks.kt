// Correspondeert met lab/src/analysis/landmarks.ts
package nl.roeicoach.core

/** Indices van MediaPipe Pose (33 punten). */
object LM {
    const val nose = 0
    const val leftShoulder = 11
    const val rightShoulder = 12
    const val leftElbow = 13
    const val rightElbow = 14
    const val leftWrist = 15
    const val rightWrist = 16
    const val leftHip = 23
    const val rightHip = 24
    const val leftKnee = 25
    const val rightKnee = 26
    const val leftAnkle = 27
    const val rightAnkle = 28
    const val leftHeel = 29
    const val rightHeel = 30
    const val leftFootIndex = 31
    const val rightFootIndex = 32
}

const val LANDMARK_COUNT = 33

data class SideIndices(
    val shoulder: Int,
    val elbow: Int,
    val wrist: Int,
    val hip: Int,
    val knee: Int,
    val ankle: Int,
    val heel: Int,
    val footIndex: Int,
)

val LEFT_INDICES = SideIndices(LM.leftShoulder, LM.leftElbow, LM.leftWrist, LM.leftHip, LM.leftKnee, LM.leftAnkle, LM.leftHeel, LM.leftFootIndex)
val RIGHT_INDICES = SideIndices(LM.rightShoulder, LM.rightElbow, LM.rightWrist, LM.rightHip, LM.rightKnee, LM.rightAnkle, LM.rightHeel, LM.rightFootIndex)

fun sideIndices(side: Side): SideIndices = if (side == Side.Left) LEFT_INDICES else RIGHT_INDICES
