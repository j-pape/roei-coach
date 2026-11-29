package nl.roeicoach.video

/**
 * Beslist of de app de roeier zelf mag kiezen of de coach moet tikken. De app gokt niet: alleen bij precies één persoon die groot
 * genoeg is staat de keuze vast; bij meerdere personen (ploeg, andere boten, toeschouwers), een kleine persoon of niets vragen we een tik.
 */
object AutoPick {
    /** Een gevonden persoon: midden van de romp (genormaliseerd) en romplengte (schouder-heup) als fractie van de beeldhoogte. */
    class Candidate(val x: Double, val y: Double, val torsoFracOfHeight: Double)

    enum class NeedsTapReason { NoPerson, Multiple, Small }

    sealed interface Decision {
        class Confident(val x: Double, val y: Double) : Decision
        class NeedsTap(val reason: NeedsTapReason) : Decision
    }

    /** Minimale romplengte (fractie van de beeldhoogte) waarbij detectie op het volledige beeld betrouwbaar genoeg is (roeier ver weg = klein). */
    const val MIN_TORSO_FRACTION = 0.05

    fun decide(candidates: List<Candidate>): Decision = when {
        candidates.isEmpty() -> Decision.NeedsTap(NeedsTapReason.NoPerson)
        candidates.size > 1 -> Decision.NeedsTap(NeedsTapReason.Multiple)
        candidates[0].torsoFracOfHeight < MIN_TORSO_FRACTION -> Decision.NeedsTap(NeedsTapReason.Small)
        else -> Decision.Confident(candidates[0].x, candidates[0].y)
    }
}
