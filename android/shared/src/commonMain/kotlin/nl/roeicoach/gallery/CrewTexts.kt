package nl.roeicoach.gallery

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import nl.roeicoach.analysis.CrewReference
import nl.roeicoach.analysis.SegMetric
import nl.roeicoach.core.OarSide
import nl.roeicoach.core.SegmentName
import nl.roeicoach.core.CrewSessionKind
import nl.roeicoach.core.CrewSessionSummary
import nl.roeicoach.core.CrewVerdict
import nl.roeicoach.core.crewStable
import kotlin.math.abs
import kotlin.math.roundToInt

/** Teksten en kleuren van de ploeganalyse (fase 5a), op één plek zodat scherm en PDF dezelfde woorden gebruiken. */
object CrewTexts {
    /** Vaste kleur per plaats (slag eerst). */
    val SEAT_COLORS = listOf(Color(0xFFE8590C), Color(0xFF1C7ED6), Color(0xFF2F9E44), Color(0xFF9C36B5), Color(0xFFD6336C), Color(0xFF0CA678), Color(0xFFF59F00), Color(0xFF495057))
    fun color(k: Int) = SEAT_COLORS[k % SEAT_COLORS.size]
    fun argb(k: Int) = color(k).toArgb()

    /** Kleur bij uitlichten (5c): zonder uitlichting de plaatskleur; met uitlichting alleen de uitgelichte plaats in kleur, de andere grijs (en gedimd). */
    val DIM_GRAY = Color(0xFF8E96A0).copy(alpha = 0.55f)
    fun seatColor(k: Int, highlight: Int?): Color = if (highlight == null || highlight == k) color(k) else DIM_GRAY
    /** Lijndikte-factor bij uitlichten: uitgelicht 2,6x, de rest 0,7x, zonder uitlichting 1x. */
    fun seatWidth(k: Int, highlight: Int?): Float = if (highlight == null) 1f else if (highlight == k) 2.6f else 0.7f
    fun argbHl(k: Int, highlight: Int?): Int = if (highlight == null || highlight == k) argb(k) else 0xFF9AA1AB.toInt()

    const val LABEL = "lichaam/handvat-timing (geen bladmeting)"

    /**
     * Plaatsnummer zoals de coach telt (alleen weergave): de boeg is 1 en de slag is n (8+: slag 8; 4-: slag 4; 2x: slag 2), bij skullen en boordroeien. De index `k` (0 = slag, daarna
     * richting de boeg) blijft intern ongewijzigd, ook in Room en de golden.
     */
    fun seatNo(k: Int, n: Int) = n - k
    fun title(k: Int, n: Int) = when { k == 0 -> "${seatNo(k, n)} (slag)"; k == n - 1 -> "${seatNo(k, n)} (boeg)"; else -> "${seatNo(k, n)}" }
    fun short(k: Int, n: Int) = if (k == 0) "${seatNo(k, n)} slag" else if (k == n - 1) "${seatNo(k, n)} boeg" else "${seatNo(k, n)}"
    fun title(crew: nl.roeicoach.analysis.CrewResult, k: Int) = title(k, crew.seats.size)
    fun short(crew: nl.roeicoach.analysis.CrewResult, k: Int) = short(k, crew.seats.size)

    // ---- groepen per kant van de riem (6.1)
    /** Het ene label voor alles wat vanaf de van de camera afgekeerde kant niet te zien is (segmenten, O-diagram, web, handvat- en armgetallen, plaatsing/uitdraai). */
    const val NOT_ASSESSABLE = "niet te beoordelen vanaf deze kant"
    /** Aan de afgekeerde kant is ook "binnen de meetmarge" minder zeker: er zijn maar twee van de drie signalen. */
    const val FAR_LESS_SURE = "(minder zeker: alleen heup en romp)"
    const val FAR_ONLY_BODY = "alleen heup en romp"
    const val NO_COMPARISON = "geen vergelijking: enige roeier aan deze kant"
    const val MEDIAN_UNAVAILABLE = "Ploeggemiddelde pas vanaf 3 roeiers aan deze kant."
    /** Kop van een groep: "Bakboord: slag = plaats 8". `refSeat` = index van de referentieplaats van de groep. */
    fun groupTitle(g: nl.roeicoach.analysis.CrewGroupResult, crew: nl.roeicoach.analysis.CrewResult) = oarLabel(g.oar).replaceFirstChar { it.uppercase() } + ": slag = plaats " + seatNo(g.refSeat, crew.seats.size)
    const val GROUP_NOTE = "Boordroeien: de gelijkheid van de timing wordt alleen binnen een groep bepaald (roeiers met de riem aan dezelfde kant), t.o.v. de achterste plaats van die groep. Er is geen vergelijking tussen de groepen."
    const val FAR_NOTE = "Riem aan de van de camera afgekeerde kant: de zichtbare arm reikt over het lichaam naar het handvat, dus de pols en alles op basis van de arm (handvat, armen, segmenten, O-diagram, web, plaatsing en uitdraai) zijn niet te beoordelen vanaf deze kant. De timing gebruikt alleen heup en romp en een uitspraak is hoogstens \"mogelijk\"."

    private fun side(ms: Double, n: String) = if (ms > 0) "$n ms na de slag" else "$n ms voor de slag"
    private fun late(ms: Double) = if (ms > 0) "achter" else "voor"

    /** Eén regel per gebeurtenis (catch/finish) voor één plaats, bijv. "catch gemiddeld 20 ms na de slag — binnen de meetmarge". */
    fun eventLine(name: String, s: CrewSessionSummary?, far: Boolean = false): String {
        if (s == null || s.kind == CrewSessionKind.None || s.medianMs == null) return "$name: te weinig betrouwbare halen voor een uitspraak"
        val ms = s.medianMs!!
        val n = abs(ms).roundToInt().toString()
        return when (s.kind) {
            CrewSessionKind.Within -> "$name gemiddeld ${side(ms, n)} — binnen de meetmarge" + (if (far) " $FAR_LESS_SURE" else "")
            CrewSessionKind.Possible -> "$name: mogelijk ca. $n ms ${late(ms)} (nog niet zeker)"
            // een stellige mediaan bij een timing die per haal wisselt (spreiding boven de grens) is het oordeel "onzeker": dan ook in de tekst niet stellig (J03 na het herstel, 5c)
            CrewSessionKind.Statement -> if (crewStable(s.sdMs, name == "catch") == false) "$name: mogelijk ca. $n ms ${late(ms)} (de timing wisselt per haal: nog niet zeker)" else "zit gemiddeld ca. $n ms ${late(ms)} ($name)"
            CrewSessionKind.None -> ""
        }
    }

    fun verdictLine(v: CrewVerdict, far: Boolean = false) = when (v) {
        CrewVerdict.Uncertain -> "onzeker: te weinig betrouwbare halen of de timing wisselt te sterk"
        CrewVerdict.Within -> "binnen de meetmarge" + (if (far) " $FAR_LESS_SURE" else "")
        CrewVerdict.Possible -> "mogelijk een verschil (nog niet zeker)"
        CrewVerdict.Statement -> "duidelijk verschil in timing"
    }

    fun verdictColor(v: CrewVerdict) = when (v) {
        CrewVerdict.Uncertain -> Color(0xFF9AA1AB); CrewVerdict.Within -> nl.roeicoach.ui.theme.Semantic.OkText; CrewVerdict.Possible -> nl.roeicoach.ui.theme.Semantic.Caution; CrewVerdict.Statement -> nl.roeicoach.ui.theme.Semantic.Warn
    }

    /**
     * Consistentie, precies volgens de regel: catch stabiel bij sd <= 40 ms, finish bij sd <= 50 ms. Beide spreidingen worden getoond; "stabiel" alleen als beide aan hun grens voldoen.
     */
    fun consistencyLine(c: CrewSessionSummary?, f: CrewSessionSummary?): String {
        val sdC = c?.sdMs
        val sdF = f?.sdMs
        if (sdC == null || sdF == null) return "Consistentie: te weinig halen"
        val okC = crewStable(sdC, true) == true
        val okF = crewStable(sdF, false) == true
        val txt = "catch ${sdC.roundToInt()} ms (grens 40), finish ${sdF.roundToInt()} ms (grens 50)"
        return if (okC && okF) "Timing per haal stabiel: spreiding $txt" else "Timing per haal wisselt sterk: spreiding $txt"
    }

    fun coverageLine(label: String, fraction: Double) = "$label: ${(fraction * 100).roundToInt()}% van de video gevolgd"
    fun coverageShort(fraction: Double) = "Gevolgd: ${(fraction * 100).roundToInt()}% van de video"

    /** Plaatsings- en uitdraaitijd van een plaats naast die van de slag, alleen informatief (handvat, geen blad; geen uitspraak). */
    fun handleTimingLine(pl: Double?, ex: Double?, slagPl: Double?, slagEx: Double?): String? {
        if (pl == null && ex == null) return null
        fun f(v: Double?) = if (v == null) "—" else "${v.roundToInt()}"
        return "Handvat-timing (informatief): plaatsing ≈${f(pl)} ms (slag ≈${f(slagPl)}), uitdraai ${f(ex)} ms (slag ${f(slagEx)})"
    }

    const val OUTLIER = "slag wijkt af van de rest"
    /** Het ploeggemiddelde is de mediaan van alle plaatsen per haal (robuust tegen één uitschieter). */
    const val OUTLIER_MEDIAN = "slag wijkt af van de rest (t.o.v. het ploeggemiddelde)"

    fun refLabel(r: CrewReference) = when (r) { CrewReference.Stroke -> "slag"; CrewReference.Crew -> "ploeggemiddelde" }
    /** `groupRefNo` (boordroeien, 6.1): het plaatsnummer van de referentieplaats van de groep; dan geldt de referentie alleen binnen de groep. */
    fun refExplain(r: CrewReference, groupRefNo: Int? = null) = when {
        groupRefNo != null && r == CrewReference.Stroke -> "Referentie: de slag van deze groep (plaats $groupRefNo, de achterste plaats met de riem aan deze kant): offset van elke plaats van de groep t.o.v. die plaats."
        groupRefNo != null -> "Referentie: het ploeggemiddelde van deze groep = de mediaan van alle plaatsen van de groep per haal (plaats $groupRefNo telt mee). Een plaats die ernaast ligt, wijkt af van de rest van de groep."
        r == CrewReference.Stroke -> "Referentie: de slag (offset van elke plaats t.o.v. de slag)."
        else -> "Referentie: het ploeggemiddelde = de mediaan van alle plaatsen per haal (de slag telt mee). Een plaats of de slag die ernaast ligt, wijkt af van de rest."
    }

    // ---- lichaam-timing per segment (5c)
    const val SEGMENT_LABEL = "lichaam-timing (geen bladmeting)"
    const val SEGMENT_TITLE = "Lichaam-timing per segment t.o.v. de slag (ms)"
    const val SEGMENT_HINT = "Per haal en plaats: start en piek van benen, rug en armen, later (+) of eerder (-) dan bij de slag. Per haal nooit stellig; de tabel is de mediaan over de betrouwbare halen met de marges: binnen 60 ms = binnen de meetmarge, daarboven \"mogelijk\". Benen = heup t.o.v. de eigen bootreferentie van de plaats."
    fun segName(s: SegmentName) = when (s) { SegmentName.Legs -> "Benen"; SegmentName.Trunk -> "Rug"; SegmentName.Arms -> "Armen" }
    fun metricLabel(m: SegMetric) = when (m) { SegMetric.DriveOnset -> "start drive"; SegMetric.DrivePeak -> "piek drive"; SegMetric.RecoveryOnset -> "start recover"; SegMetric.RecoveryPeak -> "piek recover" }

    /**
     * Cel in de segmenttabel: de mediaan in ms met het teken (+ = later dan de slag). Binnen de meetmarge: de waarde; "mogelijk": met een vraagteken; te weinig halen: een streepje.
     * `approx` = een arm-gebaseerd getal van een plaats met een mogelijk vertekende arm (boordroeien): "≈".
     */
    fun segCell(s: CrewSessionSummary?, approx: Boolean): String {
        if (s == null || s.kind == CrewSessionKind.None || s.medianMs == null) return "—"
        val v = s.medianMs!!.roundToInt()
        val t = (if (v > 0) "+$v" else "$v") + (if (s.kind == CrewSessionKind.Possible) "?" else "")
        return if (approx) "≈$t" else t
    }
    fun segCellColor(s: CrewSessionSummary?) = when (s?.kind) {
        CrewSessionKind.Within -> nl.roeicoach.ui.theme.Semantic.OkText; CrewSessionKind.Possible, CrewSessionKind.Statement -> nl.roeicoach.ui.theme.Semantic.Caution; else -> Color(0xFF9AA1AB)
    }
    const val SEGMENT_LEGEND = "Groen = binnen de meetmarge (< 60 ms), oranje met ? = mogelijk (nog niet zeker), — = te weinig betrouwbare halen (minder dan 5). Stippen per haal: grijs = binnen 50 ms, gekleurd = mogelijk."

    // ---- boordroeien (5c)
    fun oarLabel(o: OarSide) = when (o) { OarSide.Port -> "bakboord"; OarSide.Starboard -> "stuurboord"; OarSide.None -> "skullen" }
    const val SWEEP_HINT = "Boordroeien: kies per plaats de kant van de riem (standaard afwisselend, de slag op bakboord). Tik op een plaats om de kant te wisselen."
    const val ARMS_BIAS_NOTE = "Riem aan de van de camera afgekeerde kant: " + NOT_ASSESSABLE + " (alleen heup en romp)."
    const val SWEEP_APPENDIX =
        "Boordroeien: de roeiers worden in twee groepen verdeeld naar de kant van de riem (bakboord en stuurboord, dus bij de standaardverdeling de even en de oneven plaatsen). " +
            "De gelijkheid van de timing (catch, finish en consistentie) wordt alleen binnen een groep bepaald, t.o.v. de achterste plaats van die groep (voor de ene groep de slag, voor de andere de plaats ervoor); " +
            "er is geen vergelijking tussen de groepen. Het ploeggemiddelde (mediaan) bestaat alleen vanaf drie roeiers in een groep; een groep van één roeier heeft geen vergelijking. " +
            "De camera ziet één kant van de boot (altijd de bakboordzijde als de spiegel rechts in beeld staat, anders stuurboord, afgeleid uit de richting van de voeten van de slag). Bij een roeier met de riem aan de kant die van de camera af kijkt " +
            "reikt de zichtbare arm over het lichaam naar het handvat; de pols (en alles wat op de arm gebaseerd is) kan daardoor een eigen fase hebben die niet de timing van de roeier is. " +
            "Voor die groep gebruikt de timing alleen heup en romp, is een uitspraak hoogstens \"mogelijk\" (met minder signalen is de onzekerheid groter en de controle met het keerpunt gebruikt dan alleen de heup), " +
            "en staat er voor segmenten, O-diagram, web, handvat- en armgetallen en plaatsings- en uitdraaitijd \"niet te beoordelen vanaf deze kant\". Dit is een hypothese uit de geometrie: " +
            "er is geen opname met bekende bladtiming van een boordboot om het te valideren."


    /** Tekst voor de bijlage (gewone taal): waarom een vast verschil onder ca. 0,1 s geen uitspraak krijgt. */
    const val APPENDIX_WHY =
        "De app ziet het lichaam en de handen, niet de bladen. Een vast verschil kleiner dan ca. 0,1 seconde kan evengoed een verschil zijn in hoe iemand het blad laat vallen " +
            "of ophaalt als een verschil in timing, en met alleen video van opzij is dat niet uit elkaar te halen. Op de testopname (twee roeiers) week de timing van het lichaam " +
            "ca. 55 ms af van wat de coach aan de bladen zag, en het teken kon zelfs omslaan. Daarom geldt: per haal nooit een stellige uitspraak (hooguit \"mogelijk\"); " +
            "voor de hele sessie pas een stellige uitspraak vanaf 100 ms, bij minstens 5 betrouwbare halen, een interval dat 0 uitsluit en een controle op een tweede manier (keerpunten) " +
            "die dezelfde kant op wijst. Onder 60 ms staat er \"binnen de meetmarge\". Dit is één opname; de grenzen zijn voorlopig."
    const val APPENDIX_METHOD =
        "Methode: de halen worden één keer op de slagroeier bepaald. Per haal wordt het verloop van heup, handvat en romp van elke andere roeier met dat van de slag vergeleken " +
            "(kruiscorrelatie in een venster van 0,8 s rond het keerpunt, met een parabool door de top voor een nauwkeurigheid onder één beeld). Beide roeiers staan in dezelfde beelden, " +
            "dus de vertraging van de haaldetectie (ca. 0,3 s) valt in het verschil weg. Alle plaatsen delen één bootreferentie (het romp-volgen van de slag): de boot is stijf en die " +
            "referentie is een verplaatsing, geen positie, dus een eigen voetpunt per plaats voegt niets toe. Een haal waarin een plaats minder dan 90% van de beelden is gevolgd " +
            "krijgt voor die plaats geen uitspraak; is de slag zelf onzeker, dan geldt dat voor alle plaatsen."
}
