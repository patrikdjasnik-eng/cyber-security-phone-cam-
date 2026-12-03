package cz.rabbithollow.field.core

import java.nio.ByteBuffer

/** Přímý převod YUV420 s respektováním obou stride. Nepoužívá ztrátový mezikrok JPEG. */
object YuvRgb {
    data class Plane(val data: ByteBuffer,val rowStride: Int,val pixelStride: Int)
    fun convert(width: Int,height: Int,y: Plane,u: Plane,v: Plane): IntArray {
        require(width>0 && height>0 && width%2==0 && height%2==0)
        fun validate(p: Plane,w: Int,h: Int) {require(p.pixelStride>0 && p.rowStride>0 && p.data.position()+(h-1)*p.rowStride+(w-1)*p.pixelStride<p.data.limit())}
        validate(y,width,height);validate(u,width/2,height/2);validate(v,width/2,height/2)
        val result=IntArray(width*height);val yStart=y.data.position();val uStart=u.data.position();val vStart=v.data.position()
        for(row in 0 until height)for(col in 0 until width) {
            val yy=((y.data.get(yStart+row*y.rowStride+col*y.pixelStride).toInt() and 255)-16).coerceAtLeast(0)*1192
            val uu=(u.data.get(uStart+row/2*u.rowStride+col/2*u.pixelStride).toInt() and 255)-128
            val vv=(v.data.get(vStart+row/2*v.rowStride+col/2*v.pixelStride).toInt() and 255)-128
            val r=((yy+1634*vv) shr 10).coerceIn(0,255);val g=((yy-833*vv-400*uu) shr 10).coerceIn(0,255);val b=((yy+2066*uu) shr 10).coerceIn(0,255)
            result[row*width+col]=(255 shl 24) or (r shl 16) or (g shl 8) or b
        }
        return result
    }
}
