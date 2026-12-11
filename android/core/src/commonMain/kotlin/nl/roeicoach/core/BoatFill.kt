package nl.roeicoach.core

/**
 * Hull tracking on a subset of the frames (live: every 2nd frame if the boat point is reliable, see `analysis/HullStep.kt`): the skipped
 * frame gets the linear interpolation of the two surrounding measurements. It counts as measured (`ok`) if both neighbours were measured: it is a
 * deliberate choice not to measure this frame, not a dropout of the tracker, and the stroke assessment (`strokeQuality`) requires a measured
 * share of at least 80%.
 */
fun fillSkippedBoat(prev: BoatSample, cur: BoatSample): BoatSample =
    BoatSample((prev.tx + cur.tx) / 2, (prev.ty + cur.ty) / 2, prev.ok && cur.ok, minOf(prev.inliers, cur.inliers))
