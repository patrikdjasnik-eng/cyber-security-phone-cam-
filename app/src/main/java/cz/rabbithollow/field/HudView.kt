package cz.rabbithollow.field

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import cz.rabbithollow.field.core.*
import kotlin.math.*

data class HudTarget(val box: Box,val title: String,val subtitle: String)

class HudView(context: Context): View(context) {
    @Volatile var bitmap: Bitmap?=null
    var arMode=false
    var targets: List<HudTarget> = emptyList()
    var targetTime=0L
    var corners: List<V2> = emptyList()
    var onPoint: ((V2)->Unit)?=null
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    private val density=resources.displayMetrics.density
    private val violet=Color.rgb(185,146,255)
    private val type=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private fun frame(): RectF {
        if(arMode)return RectF(0f,0f,width.toFloat(),height.toFloat())
        val b=bitmap ?: return RectF(0f,0f,width.toFloat(),height.toFloat())
        val s=min(width.toFloat()/b.width,height.toFloat()/b.height)
        val w=b.width*s;val h=b.height*s
        return RectF((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2)
    }
    private fun point(p: V2,f: RectF)=PointF(f.left+p.x.toFloat()*f.width(),f.top+p.y.toFloat()*f.height())
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val f=frame()
        if(!arMode) {
            canvas.drawColor(Color.rgb(13,16,23))
            bitmap?.let { pen.reset();pen.isFilterBitmap=true;canvas.drawBitmap(it,null,f,pen) }
        }
        pen.reset();pen.isAntiAlias=true;pen.typeface=type
        // Jemné rohové značky označují celý záběr, nikoli výřez senzoru.
        pen.color=Color.argb(100,255,255,255);pen.strokeWidth=density
        val pad=12*density;val arm=12*density
        listOf(PointF(f.left+pad,f.top+pad),PointF(f.right-pad,f.top+pad),PointF(f.right-pad,f.bottom-pad),PointF(f.left+pad,f.bottom-pad)).forEachIndexed { i,p ->
            canvas.drawLine(p.x,p.y,p.x+if(i in listOf(0,3))arm else -arm,p.y,pen)
            canvas.drawLine(p.x,p.y,p.x,p.y+if(i<2)arm else -arm,pen)
        }
        if(corners.isNotEmpty()) {
            val path=Path();corners.forEachIndexed { i,p -> val q=point(p,f);if(i==0)path.moveTo(q.x,q.y) else path.lineTo(q.x,q.y) }
            if(corners.size==4)path.close()
            pen.color=Color.argb(30,185,146,255);pen.style=Paint.Style.FILL;canvas.drawPath(path,pen)
            pen.color=violet;pen.style=Paint.Style.STROKE;pen.strokeWidth=1.5f*density;canvas.drawPath(path,pen)
            corners.forEachIndexed { i,p -> val q=point(p,f);pen.style=Paint.Style.FILL;canvas.drawCircle(q.x,q.y,5*density,pen);pen.textSize=12*density;canvas.drawText("${i+1}",q.x+8*density,q.y-8*density,pen) }
        }
        if(SystemClock.elapsedRealtime()-targetTime>500)return
        targets.forEach { target ->
            val p=point(V2(target.box.left,target.box.top),f);val q=point(V2(target.box.right,target.box.bottom),f)
            val rect=RectF(min(p.x,q.x),min(p.y,q.y),max(p.x,q.x),max(p.y,q.y))
            val a=min(18*density,min(rect.width(),rect.height())*0.25f)
            pen.style=Paint.Style.STROKE;pen.strokeWidth=2*density;pen.color=violet
            for((x,sx) in listOf(rect.left to 1,rect.right to -1))for((y,sy)in listOf(rect.top to 1,rect.bottom to -1)) {
                canvas.drawLine(x,y,x+a*sx,y,pen);canvas.drawLine(x,y,x,y+a*sy,pen)
            }
            pen.style=Paint.Style.FILL;pen.textSize=12*density
            val label=target.title.take(44)
            val labelWidth=(pen.measureText(label)+14*density).coerceAtMost(width.toFloat())
            val lx=rect.left.coerceIn(0f,(width-labelWidth).coerceAtLeast(0f));val ly=(rect.top-28*density).coerceAtLeast(0f)
            pen.color=Color.argb(210,24,17,40);canvas.drawRoundRect(RectF(lx,ly,lx+labelWidth,ly+24*density),4*density,4*density,pen)
            pen.color=violet;canvas.drawText(label,lx+7*density,ly+16*density,pen)
            if(target.subtitle.isNotBlank()) {pen.textSize=10*density;pen.color=Color.WHITE;canvas.drawText(target.subtitle.take(40),rect.left.coerceAtLeast(0f),(rect.bottom+14*density).coerceAtMost(height-4*density),pen)}
        }
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(event.action==MotionEvent.ACTION_UP) {
            performClick()
            val f=frame()
            if(f.contains(event.x,event.y))onPoint?.invoke(V2(((event.x-f.left)/f.width()).toDouble(),((event.y-f.top)/f.height()).toDouble()))
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick();return true }
}
