package app.viewonce.wifi.session

const val MB: Long = 1024L * 1024L

enum class PresetKind { QUICK, DATA, MESSAGE, CUSTOM }

data class Preset(
    val id: String,
    val kind: PresetKind,
    val title: String,
    val subtitle: String,
    val minutes: Int,
    val mbPerGuest: Int,
)

object Presets {
    val QUICK = Preset("quick", PresetKind.QUICK, "Quick transfer", "Send money or a file", 2, 15)
    val DATA = Preset("data", PresetKind.DATA, "Buy data / airtime", "Top up their line", 5, 30)
    val MESSAGE = Preset("message", PresetKind.MESSAGE, "Send a message", "WhatsApp, SMS, email", 3, 10)
    val CUSTOM = Preset("custom", PresetKind.CUSTOM, "Custom", "You set the limits", 10, 50)

    val all = listOf(QUICK, DATA, MESSAGE, CUSTOM)
    fun byId(id: String?): Preset = all.firstOrNull { it.id == id } ?: DATA

    const val MIN_GUESTS = 1
    const val MAX_GUESTS = 8
    /** Stepped slider values: fine control for small amounts, big jumps for big downloads. */
    val MINUTE_STEPS = listOf(1, 2, 3, 5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 240)
    val MB_STEPS = listOf(
        5, 10, 15, 20, 30, 50, 75, 100, 150, 200, 300, 500, 750,
        1024, 1536, 2048, 3072, 5120, 10240, 15360, 20480, 30720, 51200,
    )
    val CUSTOM_MINUTES = MINUTE_STEPS.first()..MINUTE_STEPS.last()
    val CUSTOM_MB = MB_STEPS.first()..MB_STEPS.last()

    /** Index of the step closest to [value] (for slider positions). */
    fun nearestStep(steps: List<Int>, value: Int): Int = steps.indices.minBy { kotlin.math.abs(steps[it] - value) }
}

data class SessionPlan(
    val presetId: String,
    val minutesPerGuest: Int,
    val mbPerGuest: Int,
    val guestLimit: Int,
) {
    init {
        require(guestLimit in Presets.MIN_GUESTS..Presets.MAX_GUESTS) { "guestLimit out of range" }
        require(minutesPerGuest in Presets.CUSTOM_MINUTES) { "minutes out of range" }
        require(mbPerGuest in Presets.CUSTOM_MB) { "MB out of range" }
    }

    val poolBytes: Long get() = mbPerGuest.toLong() * MB * guestLimit
    val minutesMs: Long get() = minutesPerGuest * 60_000L

    companion object {
        fun of(preset: Preset, guests: Int, customMinutes: Int? = null, customMb: Int? = null) = SessionPlan(
            presetId = preset.id,
            minutesPerGuest = if (preset.kind == PresetKind.CUSTOM) customMinutes ?: preset.minutes else preset.minutes,
            mbPerGuest = if (preset.kind == PresetKind.CUSTOM) customMb ?: preset.mbPerGuest else preset.mbPerGuest,
            guestLimit = guests.coerceIn(Presets.MIN_GUESTS, Presets.MAX_GUESTS),
        )
    }
}
