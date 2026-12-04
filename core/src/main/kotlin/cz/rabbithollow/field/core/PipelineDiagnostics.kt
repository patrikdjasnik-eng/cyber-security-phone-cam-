package cz.rabbithollow.field.core

/** Provozní počitadla bez obrázků, VIN, čárových kódů a přístupových údajů. */
class PipelineDiagnostics {
    private var captured=0L;private var delivered=0L;private var mapped=0L;private var analyzed=0L
    private var detections=0;private var error="";private var durationMs=0L
    @Synchronized fun capture(){captured++}
    @Synchronized fun deliver(aligned: Boolean){delivered++;if(aligned)mapped++}
    @Synchronized fun result(count: Int,millis: Long){analyzed++;detections=count;durationMs=millis;error=""}
    @Synchronized fun failure(message: String){error=message.replace('\n',' ').take(500)}
    @Synchronized fun clear(){captured=0;delivered=0;mapped=0;analyzed=0;detections=0;durationMs=0;error=""}
    @Synchronized fun snapshot()=Snapshot(captured,delivered,mapped,analyzed,detections,durationMs,error)
    data class Snapshot(val captured: Long,val delivered: Long,val mapped: Long,val analyzed: Long,val detections: Int,val durationMs: Long,val error: String) {
        fun text()="Snímky kamery: $captured\nPředané snímky: $delivered\nSe zarovnáním: $mapped\nDokončené analýzy: $analyzed\nPoslední detekce: $detections\nČas analýzy: $durationMs ms\nChyba: ${error.ifBlank {"žádná"}}"
    }
}
