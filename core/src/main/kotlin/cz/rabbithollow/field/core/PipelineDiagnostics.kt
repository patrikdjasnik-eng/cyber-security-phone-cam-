package cz.rabbithollow.field.core

/** Provozní počitadla bez obrázků, VIN, čárových kódů a přístupových údajů. */
class PipelineDiagnostics {
    private var captured=0L;private var delivered=0L;private var mapped=0L;private var analyzed=0L
    private var detections=0;private var error="";private var durationMs=0L
    private var measurement="Měření zatím neběželo.";private var previousTime: Double?=null
    @Synchronized fun capture(){captured++}
    @Synchronized fun deliver(aligned: Boolean){delivered++;if(aligned)mapped++}
    @Synchronized fun result(count: Int,millis: Long){analyzed++;detections=count;durationMs=millis;error=""}
    @Synchronized fun failure(message: String){error=message.replace('\n',' ').take(500)}
    @Synchronized fun measurements(tracks: List<TrackedVehicle>,time: Double,scaleReady: Boolean) {
        val fps=previousTime?.takeIf {time>it}?.let {"%.1f".format(java.util.Locale.ROOT,1/(time-it))} ?: "—"
        previousTime=time
        val longest=tracks.maxByOrNull {it.samples}
        measurement="Měřítko: ${if(scaleReady)"ano"else "chybí"}\nPlatné polohy: ${tracks.count {it.vehicle.ground!=null}}/${tracks.size}\nFrekvence analýzy: $fps FPS\nStavy: ${tracks.groupingBy {it.state.short}.eachCount().entries.joinToString {"${it.key}: ${it.value}"}.ifBlank {"bez objektů"}}\nNejdelší stopa: ${longest?.let {"#${it.id}, ${it.samples}/${it.requiredSamples} poloh, %.1f s".format(java.util.Locale.ROOT,it.spanSeconds)} ?: "žádná"}"
    }
    @Synchronized fun clear(){captured=0;delivered=0;mapped=0;analyzed=0;detections=0;durationMs=0;error="";measurement="Měření zatím neběželo.";previousTime=null}
    @Synchronized fun snapshot()=Snapshot(captured,delivered,mapped,analyzed,detections,durationMs,error,measurement)
    data class Snapshot(val captured: Long,val delivered: Long,val mapped: Long,val analyzed: Long,val detections: Int,val durationMs: Long,val error: String,val measurement: String="") {
        fun text()="Snímky kamery: $captured\nPředané snímky: $delivered\nSe zarovnáním: $mapped\nDokončené analýzy: $analyzed\nPoslední detekce: $detections\nČas analýzy: $durationMs ms\n$measurement\nChyba: ${error.ifBlank {"žádná"}}"
    }
}
