package nl.roeicoach.export

/** Settings of the MP4 export. Default 720p: enough for WhatsApp without heavy recompression. */
class ExportOptions(
    val width: Int = 1280,
    val height: Int = 720,
    val bitrate: Int = 5_000_000,
    val legsModel: nl.roeicoach.gallery.LegMode = nl.roeicoach.gallery.LegMode.Hybrid,
    val bothSides: Boolean = false,
    /** Trail mode (Normal / Hand / Back), the same draw code as the player. */
    val trail: nl.roeicoach.core.TrailMode = nl.roeicoach.core.TrailMode.Normal,
)
