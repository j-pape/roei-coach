package nl.roeicoach.video

/**
 * Decides whether the app may choose the rower itself or the coach has to tap. The app does not guess: only with exactly one person who is large
 * enough is the choice fixed; with several people (crew, other boats, spectators), a small person or nothing we ask for a tap.
 */
object AutoPick {
    /** A found person: centre of the trunk (normalised) and trunk length (shoulder-hip) as a fraction of the image height. */
    class Candidate(val x: Double, val y: Double, val torsoFracOfHeight: Double)

    enum class NeedsTapReason { NoPerson, Multiple, Small }

    sealed interface Decision {
        class Confident(val x: Double, val y: Double) : Decision
        class NeedsTap(val reason: NeedsTapReason) : Decision
    }

    /** Minimum trunk length (fraction of the image height) at which detection on the full image is reliable enough (rower far away = small). */
    const val MIN_TORSO_FRACTION = 0.05

    fun decide(candidates: List<Candidate>): Decision = when {
        candidates.isEmpty() -> Decision.NeedsTap(NeedsTapReason.NoPerson)
        candidates.size > 1 -> Decision.NeedsTap(NeedsTapReason.Multiple)
        candidates[0].torsoFracOfHeight < MIN_TORSO_FRACTION -> Decision.NeedsTap(NeedsTapReason.Small)
        else -> Decision.Confident(candidates[0].x, candidates[0].y)
    }
}
