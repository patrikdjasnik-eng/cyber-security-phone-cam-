package cz.rabbithollow.field.core

import kotlin.math.*

data class Vehicle(val box: Box, val label: String, val confidence: Double, val ground: V2?)
data class TrackedVehicle(val id: Int, val vehicle: Vehicle, val speedKmh: Double?, val samples: Int)

/** Konzervativní asociace: při nejednoznačnosti zahodí rychlost místo přenosu mezi auty. */
class VehicleTracker {
    private data class Sample(val t: Double,val p: V2)
    private data class Track(val id: Int,var v: Vehicle,var last: Double,val samples: ArrayDeque<Sample> = ArrayDeque())
    private val tracks=mutableListOf<Track>()
    private var nextId=1
    private var lastTime=Double.NEGATIVE_INFINITY
    @Synchronized fun reset() { tracks.clear();lastTime=Double.NEGATIVE_INFINITY }
    @Synchronized fun update(vehicles: List<Vehicle>, time: Double): List<TrackedVehicle> {
        if(!time.isFinite() || time<=lastTime)return emptyList()
        lastTime=time
        tracks.removeAll { time-it.last>0.6 }
        val unused=tracks.toMutableSet()
        return vehicles.take(30).map { v ->
            val candidates=unused.mapNotNull { t ->
                val distance=(v.box.center-t.v.box.center).length()
                val overlap=v.box.iou(t.v.box)
                if(distance>0.16 || (overlap<0.03 && distance>0.065))null else t to (1-overlap+distance*2)
            }.sortedBy { it.second }
            val ambiguous=candidates.size>1 && candidates[1].second-candidates[0].second<0.16
            val track=if(!ambiguous)candidates.firstOrNull()?.first else null
            val t=track ?: Track(nextId++,v,time).also { tracks.add(it) }
            unused.remove(t)
            if(time-t.last>0.3)t.samples.clear()
            t.v=v;t.last=time
            val point=v.ground
            if(point==null || !point.finite())t.samples.clear() else {
                val previous=t.samples.lastOrNull()
                if(previous!=null && (point-previous.p).length()/(time-previous.t).coerceAtLeast(0.001)>90)t.samples.clear()
                t.samples.addLast(Sample(time,point))
                while(t.samples.isNotEmpty() && time-t.samples.first().t>1.0)t.samples.removeFirst()
            }
            TrackedVehicle(t.id,v,estimate(t.samples),t.samples.size)
        }
    }
    private fun estimate(samples: ArrayDeque<Sample>): Double? {
        if(samples.size<6 || samples.last().t-samples.first().t<0.5)return null
        val t0=samples.first().t
        val meanT=samples.map { it.t-t0 }.average()
        val meanP=samples.map { it.p }.reduce { a,b->a+b }*(1.0/samples.size)
        val denominator=samples.sumOf { (it.t-t0-meanT).pow(2) }
        if(denominator<1e-6)return null
        val velocity=samples.fold(V2(0.0,0.0)) { sum,s -> sum+(s.p-meanP)*(s.t-t0-meanT) }*(1/denominator)
        val residual=sqrt(samples.sumOf { (it.p-(meanP+velocity*(it.t-t0-meanT))).length().pow(2) }/samples.size)
        if(residual>0.45 || velocity.length()>80)return null
        return velocity.length()*3.6
    }
}
