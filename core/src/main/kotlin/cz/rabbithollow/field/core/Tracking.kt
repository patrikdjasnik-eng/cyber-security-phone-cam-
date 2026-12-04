package cz.rabbithollow.field.core

import kotlin.math.*

data class Vehicle(val box: Box,val label: String,val confidence: Double,val ground: V2?)
data class TrackedVehicle(val id: Int,val vehicle: Vehicle,val speedKmh: Double?,val samples: Int,
    val state: SpeedState=if(speedKmh==null)SpeedState.COLLECTING else SpeedState.MEASURED,val spanSeconds: Double=0.0)

/** Asociace porovnává všechny kandidáty současně, v obou směrech. Pořadí detekcí nerozhoduje o historii. */
class VehicleTracker {
    private data class Sample(val t: Double,val p: V2)
    private data class Track(val id: Int,var v: Vehicle,var last: Double,var imageVelocity: V2=V2(0.0,0.0),val samples: ArrayDeque<Sample> = ArrayDeque())
    private data class Edge(val detection: Int,val track: Int,val cost: Double)
    private data class Estimate(val speed: Double?,val state: SpeedState)
    private val tracks=mutableListOf<Track>()
    private var nextId=1
    private var lastTime=Double.NEGATIVE_INFINITY
    @Synchronized fun reset(){tracks.clear();lastTime=Double.NEGATIVE_INFINITY}
    @Synchronized fun update(vehicles: List<Vehicle>,time: Double,scaleReady: Boolean=vehicles.any {it.ground!=null}): List<TrackedVehicle> {
        if(!time.isFinite() || time<=lastTime)return emptyList()
        lastTime=time;tracks.removeAll {time-it.last>.65}
        val observations=vehicles.take(30)
        val old=tracks.toList()
        val edges=buildList {
            observations.forEachIndexed {i,v->old.forEachIndexed trackLoop@{j,t->
                if(MotionClasses.family(v.label)!=MotionClasses.family(t.v.label))return@trackLoop
                val dt=(time-t.last).coerceAtLeast(.001)
                val prediction=t.v.box.center+t.imageVelocity*dt.coerceAtMost(.35)
                val distance=(v.box.center-prediction).length()
                val overlap=v.box.iou(t.v.box)
                val areaRatio=(v.box.area/t.v.box.area.coerceAtLeast(1e-8)).coerceAtLeast(1e-8)
                if(distance>min(.30,.055+dt*.9) || areaRatio !in .25..4.0)return@trackLoop
                if(overlap<.01 && distance>.10)return@trackLoop
                add(Edge(i,j,1-overlap+distance*2+abs(ln(areaRatio))*.15))
            }}
        }
        val byDetection=observations.indices.associateWith {i->edges.filter {it.detection==i}.sortedBy {it.cost}}
        val byTrack=old.indices.associateWith {j->edges.filter {it.track==j}.sortedBy {it.cost}}
        val assigned=mutableSetOf<Int>();val ambiguousTracks=mutableSetOf<Int>()
        val output=observations.mapIndexed {i,v->
            val row=byDetection.getValue(i);val best=row.firstOrNull();val column=best?.let {byTrack.getValue(it.track)}.orEmpty()
            val rowClear=row.size<2 || row[1].cost-row[0].cost>=.16
            val colClear=column.size<2 || column[1].cost-column[0].cost>=.16
            val match=best?.takeIf {rowClear && colClear && column.firstOrNull()?.detection==i && it.track !in assigned}
            val ambiguous=best!=null && match==null
            if(ambiguous)ambiguousTracks.add(best!!.track)
            val t=if(match!=null){assigned.add(match.track);old[match.track]}else Track(nextId++,v,time).also {tracks.add(it)}
            val elapsed=time-t.last
            if(elapsed>.6)t.samples.clear()
            if(match!=null && elapsed>.001)t.imageVelocity=(v.box.center-t.v.box.center)*(1.0/elapsed)
            t.v=v;t.last=time
            var state=if(ambiguous)SpeedState.AMBIGUOUS else SpeedState.COLLECTING
            val point=v.ground
            if(point==null || !point.finite()){
                t.samples.clear();state=if(scaleReady)SpeedState.OUTSIDE_AREA else SpeedState.NEEDS_SCALE
            } else {
                val previous=t.samples.lastOrNull()
                if(previous!=null && (point-previous.p).length()/(time-previous.t).coerceAtLeast(.001)>90){t.samples.clear();state=SpeedState.UNSTABLE}
                t.samples.addLast(Sample(time,point))
                while(t.samples.isNotEmpty() && time-t.samples.first().t>2.0)t.samples.removeFirst()
            }
            val estimate=estimate(t.samples)
            if(state==SpeedState.COLLECTING)state=estimate.state
            val speed=estimate.speed.takeIf {state==SpeedState.MEASURED}
            TrackedVehicle(t.id,v,speed,t.samples.size,state,if(t.samples.isEmpty())0.0 else t.samples.last().t-t.samples.first().t)
        }
        // Nejednoznačná stará stopa se nesmí vracet jako skrytý kandidát s platnou rychlostí.
        ambiguousTracks.filter {it !in assigned}.forEach {tracks.remove(old[it])}
        return output
    }
    private fun estimate(samples: ArrayDeque<Sample>): Estimate {
        if(samples.size<5 || samples.last().t-samples.first().t<.4)return Estimate(null,SpeedState.COLLECTING)
        val t0=samples.first().t;val meanT=samples.map {it.t-t0}.average()
        val meanP=samples.map {it.p}.reduce {a,b->a+b}*(1.0/samples.size)
        val denominator=samples.sumOf {(it.t-t0-meanT).pow(2)}
        if(denominator<1e-6)return Estimate(null,SpeedState.COLLECTING)
        val velocity=samples.fold(V2(0.0,0.0)) {sum,s->sum+(s.p-meanP)*(s.t-t0-meanT)}*(1/denominator)
        val residual=sqrt(samples.sumOf {(it.p-(meanP+velocity*(it.t-t0-meanT))).length().pow(2)}/samples.size)
        if(residual>.45 || velocity.length()>80)return Estimate(null,SpeedState.UNSTABLE)
        return Estimate(velocity.length()*3.6,SpeedState.MEASURED)
    }
}
