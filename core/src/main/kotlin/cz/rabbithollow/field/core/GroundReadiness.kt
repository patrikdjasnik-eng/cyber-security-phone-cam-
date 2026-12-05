package cz.rabbithollow.field.core

enum class GroundPhase(val caption: String) {
    PAUSED("Analýza pozastavena"),
    AUTO_SEARCH("Automaticky hledám měřenou zem"),
    MANUAL_REQUIRED("Chybí kalibrace plochy"),
    ALIGNING("Čekám na zarovnání obrazu"),
    OUT_OF_FRAME("Měřená plocha je mimo záběr"),
    READY("Plocha připravena"),
    OUTSIDE("Objekty mimo měřenou plochu"),
    AMBIGUOUS("Objekty se překrývají"),
    UNSTABLE("Nestabilní stopa"),
    COLLECTING("Sbírám platné polohy"),
    MEASURED("Měřím orientační km/h");

    val canProject get() = this == READY

    companion object {
        fun camera(paused: Boolean, automatic: Boolean, hasScale: Boolean, aligned: Boolean, areaVisible: Boolean): GroundPhase = when {
            paused -> PAUSED
            !hasScale -> if (automatic) AUTO_SEARCH else MANUAL_REQUIRED
            !aligned -> ALIGNING
            !areaVisible -> OUT_OF_FRAME
            else -> READY
        }

        fun tracks(states: List<SpeedState>): GroundPhase = when {
            states.isEmpty() -> READY
            SpeedState.MEASURED in states -> MEASURED
            states.all { it == SpeedState.OUTSIDE_AREA } -> OUTSIDE
            SpeedState.AMBIGUOUS in states -> AMBIGUOUS
            SpeedState.UNSTABLE in states -> UNSTABLE
            else -> COLLECTING
        }
    }
}
