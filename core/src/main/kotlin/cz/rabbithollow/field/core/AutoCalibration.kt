package cz.rabbithollow.field.core

import kotlin.math.*

data class PlaneCandidate(val id: Int,val area: Double,val heightBelowCamera: Double,val distance: Double,val worldHeight: Double)

/** Výběr je heuristika pro vodorovnou plochu pod kamerou, nikoli rozpoznání významu „silnice“. */
class AutoCalibration {
    private var candidate: PlaneCandidate?=null
    private var since=0.0;private var last=Double.NEGATIVE_INFINITY;private var samples=0
    var progress=0.0;private set
    fun reset(){candidate=null;since=0.0;last=Double.NEGATIVE_INFINITY;samples=0;progress=0.0}
    fun observe(candidates: List<PlaneCandidate>,time: Double): Int? {
        if(!time.isFinite() || time<=last)return null
        val gap=time-last;last=time
        val choice=candidates.filter {it.area.isFinite() && it.area>=.75 && it.heightBelowCamera in .45..3.0 && it.distance in .3..15.0 && it.worldHeight.isFinite()}
            .sortedWith(compareByDescending<PlaneCandidate>{it.heightBelowCamera}.thenByDescending {it.area}).firstOrNull()
        if(choice==null){candidate=null;samples=0;progress=0.0;return null}
        if(gap>.3 || candidate?.id!=choice.id || abs(candidate!!.worldHeight-choice.worldHeight)>.08) {
            candidate=choice;since=time;samples=1;progress=0.0;return null
        }
        samples++;progress=min(((time-since)/.8).coerceIn(0.0,1.0),samples/6.0)
        return choice.id.takeIf {progress>=1.0}
    }
}

/** Neměnný snímek skutečně zmapované AR plochy, bezpečný i mimo vlákno kamery. */
class GroundPatch(val plane: RoadPlane,polygon: List<V2>) {
    val polygon=polygon.toList()
    fun project(camera: V3,ray: V3): V2? = plane.intersect(camera,ray)?.let {p->V2(p.x,p.z).takeIf {contains(it)}}
    fun contains(p: V2): Boolean {
        if(!p.finite() || polygon.size<3)return false
        var inside=false
        polygon.indices.forEach {i->
            val a=polygon[i];val b=polygon[(i+1)%polygon.size];val edge=b-a
            val cross=edge.x*(p.y-a.y)-edge.y*(p.x-a.x)
            if(abs(cross)<1e-6 && (p.x-a.x)*(p.x-b.x)+(p.y-a.y)*(p.y-b.y)<=1e-6)return true
            if((a.y>p.y)!=(b.y>p.y) && p.x<(b.x-a.x)*(p.y-a.y)/(b.y-a.y)+a.x)inside=!inside
        }
        return inside
    }
    companion object {
        /** Ořezává pouze kreslenou vrstvu, nikoli náhled kamery. */
        fun clipImagePolygon(points: List<V2>): List<V2> {
            if(points.any {!it.finite()})return emptyList()
            var output=points
            for(axis in 0..1)for(bound in listOf(0.0,1.0)) {
                val input=output;output=buildList {
                    if(input.isEmpty())return@buildList
                    fun coordinate(p: V2)=if(axis==0)p.x else p.y
                    fun inside(p: V2)=if(bound==0.0)coordinate(p)>=bound else coordinate(p)<=bound
                    input.indices.forEach {i->
                        val a=input[i];val b=input[(i+1)%input.size];val ai=inside(a);val bi=inside(b)
                        if(ai)add(a)
                        if(ai!=bi){val t=(bound-coordinate(a))/(coordinate(b)-coordinate(a));add(a+(b-a)*t)}
                    }
                }
            }
            return output
        }
    }
}
