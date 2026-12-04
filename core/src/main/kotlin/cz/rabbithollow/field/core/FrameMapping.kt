package cz.rabbithollow.field.core

import kotlin.math.*

/** Obě soustavy jsou normalizované. Zachovává letterbox, rotaci i rozdílné výřezy streamů. */
data class FrameMapping(val a: Double,val b: Double,val c: Double,val d: Double,val tx: Double,val ty: Double) {
    init { require(listOf(a,b,c,d,tx,ty).all { it.isFinite() } && abs(a*d-b*c)>1e-10) }
    fun toView(p: V2)=V2(a*p.x+b*p.y+tx,c*p.x+d*p.y+ty)
    fun toImage(p: V2): V2? {
        val determinant=a*d-b*c;val x=p.x-tx;val y=p.y-ty
        return V2((d*x-b*y)/determinant,(-c*x+a*y)/determinant)
            .takeIf { it.finite() && it.x in 0.0..1.0 && it.y in 0.0..1.0 }
    }
    fun box(box: Box): Box {
        val points=listOf(toView(V2(box.left,box.top)),toView(V2(box.right,box.top)),toView(V2(box.right,box.bottom)),toView(V2(box.left,box.bottom)))
        return Box(points.minOf {it.x},points.minOf {it.y},points.maxOf {it.x},points.maxOf {it.y})
    }
    companion object {
        val IDENTITY=FrameMapping(1.0,0.0,0.0,1.0,0.0,0.0)
        fun fromPoints(origin: V2,x: V2,y: V2)=FrameMapping(x.x-origin.x,y.x-origin.x,x.y-origin.y,y.y-origin.y,origin.x,origin.y)
        fun fit(imageWidth: Int,imageHeight: Int,viewWidth: Int,viewHeight: Int): FrameMapping {
            require(minOf(imageWidth,imageHeight,viewWidth,viewHeight)>0)
            val scale=min(viewWidth.toDouble()/imageWidth,viewHeight.toDouble()/imageHeight)
            val width=imageWidth*scale/viewWidth;val height=imageHeight*scale/viewHeight
            return FrameMapping(width,0.0,0.0,height,(1-width)/2,(1-height)/2)
        }
    }
}

/** Logaritmický ovladač dává stejný prostor širokému ohnisku i přiblížení. */
object ZoomScale {
    fun ratio(progress: Double,min: Double,max: Double): Double {
        require(min>0 && max>=min)
        return min*exp(ln(max/min)*progress.coerceIn(0.0,1.0))
    }
    fun progress(ratio: Double,min: Double,max: Double): Double {
        require(min>0 && max>=min)
        return if(max==min)0.0 else (ln(ratio.coerceIn(min,max)/min)/ln(max/min)).coerceIn(0.0,1.0)
    }
}
