package nl.roeicoach.core

/**
 * Romp-volgen op een deel van de beelden (live: elk 2e beeld als het bootpunt betrouwbaar is, zie `analysis/HullStep.kt`): het overgeslagen
 * beeld krijgt de lineaire interpolatie van de twee omliggende metingen. Het telt als gemeten (`ok`) als beide buren gemeten zijn: het is een
 * bewuste keuze om dit beeld niet te meten, geen uitval van de volger, en de haalbeoordeling (`strokeQuality`) eist een gemeten
 * aandeel van minstens 80%.
 */
fun fillSkippedBoat(prev: BoatSample, cur: BoatSample): BoatSample =
    BoatSample((prev.tx + cur.tx) / 2, (prev.ty + cur.ty) / 2, prev.ok && cur.ok, minOf(prev.inliers, cur.inliers))
