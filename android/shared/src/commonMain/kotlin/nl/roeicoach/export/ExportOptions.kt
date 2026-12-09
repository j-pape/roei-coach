package nl.roeicoach.export

/** Instellingen van de MP4-export. Standaard 720p: genoeg voor WhatsApp zonder zware hercompressie. */
class ExportOptions(
    val width: Int = 1280,
    val height: Int = 720,
    val bitrate: Int = 5_000_000,
    val legsModel: nl.roeicoach.gallery.LegMode = nl.roeicoach.gallery.LegMode.Hybrid,
    val bothSides: Boolean = false,
    /** Spoor-modus (Normaal / Hand / Rug), dezelfde tekencode als de speler. */
    val trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal,
)
