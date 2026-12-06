package cz.rabbithollow.field.core

import kotlin.math.abs

/** Experimentální rovina: pouze téměř vodorovná, skutečně vzorkovaná plocha. */
data class DepthGround(val height: Double, val polygon: List<V2>) {
    companion object {
        fun fit(points: List<V3>, camera: V3): DepthGround? {
            if (!camera.y.isFinite()) return null
            val valid = points.filter { p ->
                p.x.isFinite() && p.y.isFinite() && p.z.isFinite() &&
                    camera.y-p.y in .45..3.0 && (p-camera).length() in .4..8.0
            }
            if (valid.size < 6) return null
            val ordered = valid.sortedBy { it.y }
            // Preferuj níže ležící souvislou skupinu, ne kapotu nebo stůl.
            val group = ordered.asSequence().map { seed ->
                ordered.filter { abs(it.y-seed.y) <= .075 }
            }.firstOrNull { it.size >= 6 && it.size >= valid.size*.65 } ?: return null
            val height = group[group.size/2].y
            val points2 = group.map { V2(it.x,it.z) }.distinct().sortedWith(compareBy<V2>{it.x}.thenBy{it.y})
            if (points2.size < 4) return null
            fun cross(a: V2,b: V2,c: V2): Double =
                (b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x)
            fun half(input: List<V2>): List<V2> {
                val hull=mutableListOf<V2>()
                for(p in input) {
                    while(hull.size>=2 && cross(hull[hull.size-2],hull.last(),p)<=1e-8) hull.removeAt(hull.lastIndex)
                    hull.add(p)
                }
                return hull.dropLast(1)
            }
            val hull=half(points2)+half(points2.reversed())
            if(hull.size<3) return null
            val area=abs(hull.indices.sumOf { i ->
                val a=hull[i]; val b=hull[(i+1)%hull.size]; a.x*b.y-a.y*b.x
            })/2
            if(area<.5) return null
            return DepthGround(height,hull)
        }
    }
}
