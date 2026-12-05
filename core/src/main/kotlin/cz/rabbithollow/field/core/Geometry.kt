package cz.rabbithollow.field.core

import kotlin.math.*

data class V2(val x: Double, val y: Double) {
    operator fun plus(b: V2) = V2(x + b.x, y + b.y)
    operator fun minus(b: V2) = V2(x - b.x, y - b.y)
    operator fun times(s: Double) = V2(x * s, y * s)
    fun length() = hypot(x, y)
    fun finite() = x.isFinite() && y.isFinite()
}
data class V3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(b: V3) = V3(x + b.x, y + b.y, z + b.z)
    operator fun minus(b: V3) = V3(x - b.x, y - b.y, z - b.z)
    operator fun times(s: Double) = V3(x * s, y * s, z * s)
    fun dot(b: V3) = x*b.x + y*b.y + z*b.z
    fun length() = sqrt(dot(this))
    fun unit() = this * (1.0 / length())
}
data class Box(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val foot get() = V2((left+right)/2, bottom)
    val center get() = V2((left+right)/2, (top+bottom)/2)
    val area get() = max(0.0, right-left)*max(0.0, bottom-top)
    fun iou(b: Box): Double {
        val intersection = max(0.0, min(right,b.right)-max(left,b.left))*max(0.0,min(bottom,b.bottom)-max(top,b.top))
        return intersection / max(1e-12, area+b.area-intersection)
    }
}

/** Čtyři body po obvodu skutečného obdélníku. Transformace platí pouze uvnitř. */
class RoadCalibration(val corners: List<V2>, val width: Double, val length: Double) {
    private val h: DoubleArray
    init {
        require(width.isFinite() && length.isFinite() && width in 0.5..100.0 && length in 1.0..200.0) { "Neplatné rozměry v metrech." }
        require(corners.size == 4 && corners.all { it.finite() && it.x in 0.0..1.0 && it.y in 0.0..1.0 }) { "Zvol čtyři body v obrazu." }
        val crosses = corners.indices.map { i ->
            val a = corners[(i+1)%4]-corners[i]; val b = corners[(i+2)%4]-corners[(i+1)%4]
            a.x*b.y-a.y*b.x
        }
        require(crosses.all { it > 0.0001 } || crosses.all { it < -0.0001 }) { "Body musí tvořit vypouklý čtyřúhelník po obvodu." }
        val area = abs(corners.indices.sumOf { i -> corners[i].x*corners[(i+1)%4].y - corners[(i+1)%4].x*corners[i].y })/2
        require(area >= 0.005) { "Kalibrační plocha je příliš malá." }
        val target = listOf(V2(0.0,0.0), V2(width,0.0), V2(width,length),V2(0.0,length))
        val matrix = Array(8) { DoubleArray(9) }
        corners.forEachIndexed { i,p ->
            val q=target[i]
            matrix[i*2] = doubleArrayOf(p.x,p.y,1.0,0.0,0.0,0.0,-q.x*p.x,-q.x*p.y,q.x)
            matrix[i*2+1] = doubleArrayOf(0.0,0.0,0.0,p.x,p.y,1.0,-q.y*p.x,-q.y*p.y,q.y)
        }
        for (c in 0..7) {
            val pivot=(c..7).maxBy { abs(matrix[it][c]) }
            require(abs(matrix[pivot][c])>1e-10) { "Kalibrace je degenerovaná." }
            val swap=matrix[c]; matrix[c]=matrix[pivot];matrix[pivot]=swap
            val divisor=matrix[c][c];for(k in c..8) matrix[c][k]/=divisor
            for(r in 0..7) if(r!=c) { val factor=matrix[r][c];for(k in c..8)matrix[r][k]-=factor*matrix[c][k] }
        }
        h=DoubleArray(9) { if(it==8)1.0 else matrix[it][8] }
    }
    fun project(p: V2): V2? {
        if(!p.finite())return null
        val signs=corners.indices.map { i -> val a=corners[i];val b=corners[(i+1)%4];(b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x) }
        if(!(signs.all { it>=-1e-8 } || signs.all { it<=1e-8 }))return null
        val w=h[6]*p.x+h[7]*p.y+h[8]
        if(abs(w)<1e-8)return null
        return V2((h[0]*p.x+h[1]*p.y+h[2])/w,(h[3]*p.x+h[4]*p.y+h[5])/w).takeIf { it.finite() }
    }
    /** Zpětný převod metrů pro perspektivní kontrolní mřížku. */
    fun imagePoint(p: V2): V2? {
        if(!p.finite() || p.x !in 0.0..width || p.y !in 0.0..length)return null
        val a=h[0]-p.x*h[6];val b=h[1]-p.x*h[7];val c=h[3]-p.y*h[6];val d=h[4]-p.y*h[7]
        val u=p.x-h[2];val v=p.y-h[5];val determinant=a*d-b*c
        if(abs(determinant)<1e-10)return null
        return V2((u*d-b*v)/determinant,(a*v-u*c)/determinant).takeIf {it.finite()}
    }
}

/** Paprsek v ARCore světě: metry, nikoli odhad podle velikosti auta. */
data class RoadPlane(val origin: V3, val normal: V3) {
    fun intersect(camera: V3, ray: V3): V3? {
        if(ray.length()<1e-9 || normal.length()<1e-9)return null
        val n=normal.unit();val d=ray.unit();val denominator=n.dot(d)
        if(abs(denominator)<0.08)return null
        val t=n.dot(origin-camera)/denominator
        return if(t in 0.3..60.0)camera+d*t else null
    }
}
