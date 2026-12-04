package cz.rabbithollow.field.core

import kotlin.math.*

/** Rozpracované body nejsou aktivní kalibrace. Neplatný tah lze opravit bez ztráty ostatních bodů. */
class CalibrationDraft(val width: Double,val length: Double) {
    private val values=mutableListOf<V2>()
    val points: List<V2> get()=values.toList()
    init {require(validDimensions(width,length)) {"Šířka musí být 0,5–100 m a délka 1–200 m."}}
    fun add(point: V2): Boolean {if(values.size>=4 || !inside(point))return false;values.add(point);return true}
    fun move(index: Int,point: V2): Boolean {if(index !in values.indices || !inside(point))return false;values[index]=point;return true}
    fun undo() {if(values.isNotEmpty())values.removeAt(values.lastIndex)}
    fun clear(){values.clear()}
    fun assess(imageWidth: Int,imageHeight: Int): CalibrationAssessment {
        if(values.size<4)return CalibrationAssessment(null,"Bod ${values.size+1}/4 · ${cornerNames[values.size]}","Podrž prst, zamiř s lupou a uvolni. Očíslované body můžeš přetahovat.")
        val model=try {RoadCalibration(points,width,length)}catch(e: IllegalArgumentException){return CalibrationAssessment(null,"Uprav rohy plochy",e.message ?: "Body netvoří použitelný obdélník v perspektivě.")}
        if(imageWidth<=0 || imageHeight<=0)return CalibrationAssessment(null,"Čekám na snímek kamery","Pro kontrolu velikosti plochy potřebuji skutečné rozlišení analýzy.")
        val pixelPoints=values.map {V2(it.x*imageWidth,it.y*imageHeight)}
        val minEdge=pixelPoints.indices.minOf {i->(pixelPoints[(i+1)%4]-pixelPoints[i]).length()}
        if(minEdge<16.0)return CalibrationAssessment(null,"Plocha je příliš úzká","Nejkratší hrana má jen ${minEdge.roundToInt()} px. Vyber větší nebo bližší plochu.")
        // Citlivost převodu na posun obrazového bodu o 1 px, nikoli odhad přesnosti rychloměru.
        val sensitivities=buildList {
            for(x in listOf(.25,.5,.75))for(y in listOf(.25,.5,.75)) {
                val p=model.imagePoint(V2(width*x,length*y)) ?: continue
                val ground=model.project(p) ?: continue
                listOf(V2(1.0/imageWidth,0.0),V2(0.0,1.0/imageHeight)).forEach {step->model.project(p+step)?.let {add((it-ground).length())}}
            }
        }
        if(sensitivities.isEmpty())return CalibrationAssessment(null,"Plocha je degenerovaná","Přetáhni rohy tak, aby plocha byla větší a měla jasně oddělené hrany.")
        val sensitivity=sensitivities.max()
        val warning=sensitivity>.15
        return CalibrationAssessment(model,if(warning)"Použitelné s hrubším rozlišením"else "Plocha připravena ke kontrole",
            "Zkontroluj mřížku a skutečné rozměry. Pro aktivaci klepni na Použít.",sensitivity,warning)
    }
    companion object {
        val cornerNames=listOf("bližší levý roh","bližší pravý roh","vzdálenější pravý roh","vzdálenější levý roh")
        fun validDimensions(width: Double,length: Double)=width.isFinite() && length.isFinite() && width in .5..100.0 && length in 1.0..200.0
        fun parseDimension(text: String): Double?=text.trim().replace(',','.').toDoubleOrNull()?.takeIf {it.isFinite()}
        private fun inside(p: V2)=p.finite() && p.x in 0.0..1.0 && p.y in 0.0..1.0
    }
}

data class CalibrationAssessment(val model: RoadCalibration?,val title: String,val detail: String,val metresPerPixel: Double?=null,val warning: Boolean=false) {
    val usable get()=model!=null
    fun grid(): List<Pair<V2,V2>> = model?.let {c->buildList {
        for(t in listOf(.25,.5,.75)) {
            val a=c.imagePoint(V2(c.width*t,0.0));val b=c.imagePoint(V2(c.width*t,c.length))
            val d=c.imagePoint(V2(0.0,c.length*t));val e=c.imagePoint(V2(c.width,c.length*t))
            if(a!=null && b!=null)add(a to b)
            if(d!=null && e!=null)add(d to e)
        }
    }}.orEmpty()
}
