package cz.rabbithollow.field.core

import kotlin.math.*

/** Odhad optiky z ohniska a rozměrů senzoru. Nejde o laboratorní kalibraci objektivu. */
data class LensEstimate(val fx: Double,val fy: Double,val cx: Double,val cy: Double) {
    init {require(listOf(fx,fy,cx,cy).all {it.isFinite()} && fx>0 && fy>0)}
    fun ray(sensor: V2)=V3((sensor.x-cx)/fx,(sensor.y-cy)/fy,1.0).unit()
}

enum class AirState(val short: String,val detail: String) {
    FIX_PHONE("UPEVNI TELEFON","Polož telefon na pevnou oporu. Následování ptáka kamerou zkreslí výsledek; senzory nezachytí každé posunutí."),
    NEEDS_OPTICS("CHYBÍ OPTIKA","Odhad vyžaduje dostupné údaje objektivu a přiblížení 1×. Rozpoznávání funguje dál."),
    COLLECTING("SBÍRÁM LET","Čekám na souvislou stopu alespoň 0,8 s a několik platných poloh."),
    ANGULAR("POHYB °/s","Bez skutečné vzdálenosti uvádím jen úhlovou rychlost; km/h neurčuji."),
    ESTIMATE("ODHAD PŘÍČNĚ","Příčná složka = úhlová rychlost × zadaná vzdálenost. Nezahrnuje pohyb k telefonu ani od něj; nejde o skutečnou 3D rychlost."),
    UNSTABLE("NESTABILNÍ LET","Stopa kolísá nebo mění směr příliš rychle; rychlost pozastavena."),
    AMBIGUOUS("NEJASNÝ PTÁK","Překrývající se detekce nemohou sdílet rychlost.")
}
data class AirResult(val angularDegrees: Double?=null,val transverseKmh: Double?=null,val rangeMetres: Double?=null,
    val samples: Int=0,val spanSeconds: Double=0.0,val state: AirState)

/** Logaritmická mapa jednotkových paprsků: regrese malého úhlového pohybu, bez projekce na zem. */
class AirMotion {
    private data class Sample(val t: Double,val ray: V3)
    private val histories=mutableMapOf<Int,ArrayDeque<Sample>>()
    private val ranges=mutableMapOf<Int,Double>()
    private var lastTime=Double.NEGATIVE_INFINITY
    @Synchronized fun reset(){histories.clear();lastTime=Double.NEGATIVE_INFINITY;ranges.clear()}
    @Synchronized fun update(tracks: List<TrackedVehicle>,time: Double,bearing: ((V2)->V3?)?,rangeMetres: Map<Int,Double>,stationary: Boolean): Map<Int,AirResult> {
        if(!time.isFinite() || time<=lastTime)return emptyMap()
        if(time-lastTime>1.8)histories.clear()
        lastTime=time
        val present=tracks.map {it.id}.toSet();histories.keys.retainAll(present);ranges.keys.retainAll(present)
        return tracks.filter {MotionClasses.normalized(it.vehicle.label)=="bird"}.associate {track->
            val distance=rangeMetres[track.id]?.takeIf {it.isFinite() && it in 1.0..2000.0}
            if(distance!=ranges[track.id]){histories.remove(track.id);if(distance==null)ranges.remove(track.id)else ranges[track.id]=distance}
            fun blocked(state: AirState): AirResult {histories.remove(track.id);return AirResult(state=state)}
            val ray=bearing?.invoke(track.vehicle.box.center)?.takeIf {it.length().isFinite() && it.length()>1e-8}?.unit()
            val result=when {
                !stationary->blocked(AirState.FIX_PHONE)
                track.state==SpeedState.AMBIGUOUS->blocked(AirState.AMBIGUOUS)
                ray==null->blocked(AirState.NEEDS_OPTICS)
                else->{
                    val samples=histories.getOrPut(track.id){ArrayDeque()}
                    if(samples.lastOrNull()?.let {time-it.t>1.8}==true)samples.clear()
                    samples.addLast(Sample(time,ray))
                    while(samples.size>1 && time-samples.first().t>3.0)samples.removeFirst()
                    estimate(samples,distance)
                }
            }
            track.id to result
        }
    }
    private fun estimate(samples: ArrayDeque<Sample>,distance: Double?): AirResult {
        val span=samples.last().t-samples.first().t
        val minimum=if(samples.size>1 && span/(samples.size-1)>=.32)3 else 5
        fun result(state: AirState)=AirResult(samples=samples.size,spanSeconds=span,state=state)
        if(samples.size<minimum || span<.8)return result(AirState.COLLECTING)
        val origin=samples.first().ray
        val helper=if(abs(origin.y)<.9)V3(0.0,1.0,0.0)else V3(1.0,0.0,0.0)
        val x=(helper-origin*helper.dot(origin)).unit()
        val y=V3(origin.y*x.z-origin.z*x.y,origin.z*x.x-origin.x*x.z,origin.x*x.y-origin.y*x.x)
        val angles=samples.map {sample->
            val dot=sample.ray.dot(origin).coerceIn(-1.0,1.0);val angle=acos(dot)
            if(angle>1.2)return result(AirState.UNSTABLE)
            val tangent=sample.ray-origin*dot
            if(tangent.length()<1e-10)V2(0.0,0.0)else V2(tangent.dot(x),tangent.dot(y))*(angle/tangent.length())
        }
        val meanT=samples.map {it.t-samples.first().t}.average()
        val mean=angles.reduce {a,b->a+b}*(1.0/angles.size)
        val denominator=samples.sumOf {(it.t-samples.first().t-meanT).pow(2)}
        if(denominator<1e-8)return result(AirState.COLLECTING)
        val velocity=samples.mapIndexed {i,s->(angles[i]-mean)*(s.t-samples.first().t-meanT)}.reduce {a,b->a+b}*(1/denominator)
        val residual=sqrt(samples.mapIndexed {i,s->(angles[i]-(mean+velocity*(s.t-samples.first().t-meanT))).length().pow(2)}.average())
        if(residual>.012 || !velocity.finite())return result(AirState.UNSTABLE)
        return AirResult(Math.toDegrees(velocity.length()),distance?.let {velocity.length()*it*3.6},distance,samples.size,span,
            if(distance==null)AirState.ANGULAR else AirState.ESTIMATE)
    }
}

/** Klid vyžaduje čerstvé údaje obou senzorů. IMU není důkaz nulového posunu telefonu. */
class StationaryGate {
    private var gyroAt=Double.NEGATIVE_INFINITY
    private var accelerationAt=Double.NEGATIVE_INFINITY
    private var movedAt=Double.POSITIVE_INFINITY
    @Synchronized fun reset(){gyroAt=Double.NEGATIVE_INFINITY;accelerationAt=Double.NEGATIVE_INFINITY;movedAt=Double.POSITIVE_INFINITY}
    @Synchronized fun observe(gyro: Boolean,magnitude: Double,time: Double) {
        if(!magnitude.isFinite() || !time.isFinite())return
        if(gyro)gyroAt=time else accelerationAt=time
        if(!movedAt.isFinite() || magnitude>if(gyro).025 else .35)movedAt=time
    }
    @Synchronized fun ready(time: Double)=time.isFinite() && time-gyroAt in -1e-6..1.0 && time-accelerationAt in -1e-6..1.0 && time-movedAt>=1.0
}
