package cz.rabbithollow.field

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.*
import cz.rabbithollow.field.core.*
import kotlin.math.*

data class HudTarget(val box: Box,val title: String,val subtitle: String,val key: String=title,val groundAvailable: Boolean?=null)

class HudView(context: Context): View(context) {
    var bitmap: Bitmap?=null
    var arMode=false
    var planeOutline: List<V2> = emptyList()
    var mapping: FrameMapping?=null
        set(value){field=value;invalidate()}
    var viewport: Box?=null
    var analysisGuide: Box?=null
    private var previous=emptyMap<String,Box>()
    private var changedAt=0L
    var targets: List<HudTarget> = emptyList()
        set(value) {
            previous=field.associate {it.key to it.box};field=value;changedAt=SystemClock.elapsedRealtime()
            targetTime=changedAt;invalidate();postInvalidateDelayed(520)
        }
    var targetTime=0L
    var corners: List<V2> = emptyList()
    var calibrationGrid: List<Pair<V2,V2>> = emptyList()
    var selectedCorner=-1
    var calibrationEditing=false
        set(value){field=value;if(!value){releaseCalibrationImage();aim=null;draggingCorner=-1};invalidate()}
    var onCornerMove: ((Int,V2)->Unit)?=null
    var onCalibrationMiss: (()->Unit)?=null
    private var calibrationImage: Bitmap?=null
    var calibrationImageWidth=0;private set
    var calibrationImageHeight=0;private set
    private var lastCalibrationImage=0L
    private var aim: V2?=null
    private var draggingCorner=-1
    private var calibrationGesture=false
    private var calibrationMultitouch=false
    var onPoint: ((V2)->Unit)?=null
    var onFocus: ((Float,Float)->Unit)?=null
    var onPinch: ((Float)->Unit)?=null
    var pointMode=false
    var grid=false
    var labels=true
    var paused=false
    var measurementNote=""
    var measurementColor=Studio.violet
    var hint="ZAMIŘ NA ŠTÍTKY"
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG)
    private val path=Path()
    private val rect=RectF()
    private val pill=RectF()
    private val density=resources.displayMetrics.density
    private val mono=Typeface.create("monospace",Typeface.NORMAL)
    private val medium=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val usedLabels=Array(32){RectF()}
    private val noteBounds=RectF()
    private fun fitText(value: String,available: Float)=TextUtils.ellipsize(value,TextPaint(pen),available.coerceAtLeast(0f),TextUtils.TruncateAt.END).toString()
    private var focusX=0f;private var focusY=0f;private var focusTime=0L;private var focusState=0
    private var pinched=false
    private val pinch=ScaleGestureDetector(context,object: ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {pinched=true;onPinch?.invoke(detector.scaleFactor);return true}
    })
    fun updateCalibrationImage(source: Bitmap) {
        if(!calibrationEditing)return
        val now=SystemClock.elapsedRealtime()
        calibrationImageWidth=source.width;calibrationImageHeight=source.height
        if(calibrationImage!=null && (aim==null || now-lastCalibrationImage<100))return
        val owned=source.copy(Bitmap.Config.ARGB_8888,false)
        // Bitmapu nakreslenou hardwarovým Canvas může ještě držet RenderThread; uvolní ji GC.
        calibrationImage=owned;lastCalibrationImage=now
        if(aim!=null)invalidate()
    }
    private fun releaseCalibrationImage() {calibrationImage=null;calibrationImageWidth=0;calibrationImageHeight=0;lastCalibrationImage=0}
    override fun onDetachedFromWindow(){releaseCalibrationImage();super.onDetachedFromWindow()}
    fun focusAt(x: Float,y: Float) {focusX=x;focusY=y;focusTime=SystemClock.elapsedRealtime();focusState=0;invalidate()}
    fun focusResult(success: Boolean) {focusState=if(success)1 else -1;invalidate()}
    private fun currentMapping(): FrameMapping = mapping ?: bitmap?.let {FrameMapping.fit(it.width,it.height,width.coerceAtLeast(1),height.coerceAtLeast(1))} ?: FrameMapping.IDENTITY
    private fun xy(p: V2,m: FrameMapping): V2 = m.toView(p).let {V2(it.x*width,it.y*height)}
    private fun bracket(canvas: Canvas,r: RectF,color: Int,stroke: Float,arm: Float) {
        pen.style=Paint.Style.STROKE;pen.color=color;pen.strokeWidth=stroke
        canvas.drawLine(r.left,r.top,r.left+arm,r.top,pen);canvas.drawLine(r.left,r.top,r.left,r.top+arm,pen)
        canvas.drawLine(r.right,r.top,r.right-arm,r.top,pen);canvas.drawLine(r.right,r.top,r.right,r.top+arm,pen)
        canvas.drawLine(r.left,r.bottom,r.left+arm,r.bottom,pen);canvas.drawLine(r.left,r.bottom,r.left,r.bottom-arm,pen)
        canvas.drawLine(r.right,r.bottom,r.right-arm,r.bottom,pen);canvas.drawLine(r.right,r.bottom,r.right,r.bottom-arm,pen)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if(width==0 || height==0)return
        val now=SystemClock.elapsedRealtime()
        val m=currentMapping()
        val bounds=viewport ?: m.box(Box(0.0,0.0,1.0,1.0))
        val frame=RectF((bounds.left*width).toFloat().coerceAtLeast(0f),(bounds.top*height).toFloat().coerceAtLeast(0f),(bounds.right*width).toFloat().coerceAtMost(width.toFloat()),(bounds.bottom*height).toFloat().coerceAtMost(height.toFloat()))
        bitmap?.let {pen.style=Paint.Style.FILL;pen.isFilterBitmap=true;canvas.drawBitmap(it,null,frame,pen)}
        if(grid) {
            pen.color=0x38FFFFFF;pen.strokeWidth=density*.7f
            for(i in 1..2){val x=frame.left+frame.width()*i/3;val y=frame.top+frame.height()*i/3;canvas.drawLine(x,frame.top,x,frame.bottom,pen);canvas.drawLine(frame.left,y,frame.right,y,pen)}
        }
        if(!paused && planeOutline.size>=3 && mapping!=null) {
            val saved=canvas.save();canvas.clipRect(frame)
            path.reset();planeOutline.forEachIndexed {i,p->val q=xy(p,m);if(i==0)path.moveTo(q.x.toFloat(),q.y.toFloat())else path.lineTo(q.x.toFloat(),q.y.toFloat())};path.close()
            pen.style=Paint.Style.FILL;pen.color=0x30BB9DF9;canvas.drawPath(path,pen)
            pen.style=Paint.Style.STROKE;pen.color=Studio.violet;pen.strokeWidth=1.5f*density;canvas.drawPath(path,pen)
            canvas.restoreToCount(saved)
        }
        if(corners.isNotEmpty() && mapping!=null) {
            path.reset()
            corners.forEachIndexed {i,p->val q=xy(p,m);if(i==0)path.moveTo(q.x.toFloat(),q.y.toFloat())else path.lineTo(q.x.toFloat(),q.y.toFloat())}
            if(corners.size==4)path.close()
            pen.style=Paint.Style.FILL;pen.color=0x22BB9DF9;canvas.drawPath(path,pen)
            pen.style=Paint.Style.STROKE;pen.color=Studio.violet;pen.strokeWidth=1.5f*density;canvas.drawPath(path,pen)
            pen.color=0x70BB9DF9;pen.strokeWidth=density
            calibrationGrid.forEach {(a,b)->val x=xy(a,m);val y=xy(b,m);canvas.drawLine(x.x.toFloat(),x.y.toFloat(),y.x.toFloat(),y.y.toFloat(),pen)}
            corners.forEachIndexed {i,p->
                val q=xy(p,m);val radius=(if(calibrationEditing)13 else 9)*density
                pen.style=Paint.Style.FILL;pen.color=if(i==selectedCorner && calibrationEditing)Studio.violet else 0xEE241C32.toInt();canvas.drawCircle(q.x.toFloat(),q.y.toFloat(),radius,pen)
                pen.style=Paint.Style.STROKE;pen.color=Studio.violet;pen.strokeWidth=1.5f*density;canvas.drawCircle(q.x.toFloat(),q.y.toFloat(),radius,pen)
                pen.style=Paint.Style.FILL;pen.color=if(i==selectedCorner && calibrationEditing)Studio.background else Studio.violet
                pen.textSize=11*density;pen.typeface=mono
                val label="${i+1}";canvas.drawText(label,q.x.toFloat()-pen.measureText(label)/2,q.y.toFloat()+4*density,pen)
            }
        }
        var used=0
        noteBounds.setEmpty()
        if(measurementNote.isNotBlank() && height>70*density) {
            pen.typeface=medium;pen.textSize=11*density
            val label=fitText(measurementNote,width-48*density)
            noteBounds.set(12*density,12*density,min(width-12*density,pen.measureText(label)+36*density),43*density)
            usedLabels[used++].set(noteBounds)
        }
        val overlay=canvas.save();canvas.clipRect(frame)
        if(!paused && mapping!=null && now-targetTime<=500)targets.take(30).forEach {target->
            val old=previous[target.key]
            val t=((now-changedAt)/90f).coerceIn(0f,1f).toDouble()
            val b=if(old!=null && (old.center-target.box.center).length()<.12)Box(old.left+(target.box.left-old.left)*t,old.top+(target.box.top-old.top)*t,old.right+(target.box.right-old.right)*t,old.bottom+(target.box.bottom-old.bottom)*t)else target.box
            val mapped=m.box(b)
            rect.set((mapped.left*width).toFloat(),(mapped.top*height).toFloat(),(mapped.right*width).toFloat(),(mapped.bottom*height).toFloat())
            if(rect.width()<2 || rect.height()<2 || !RectF.intersects(rect,frame))return@forEach
            val arm=min(18*density,min(rect.width(),rect.height())*.26f)
            bracket(canvas,rect,0x508F65D0,4*density,arm)
            bracket(canvas,rect,Studio.violet,1.7f*density,arm)
            target.groundAvailable?.let {available->
                val foot=xy(b.foot,m)
                if(frame.contains(foot.x.toFloat(),foot.y.toFloat())) {
                    pen.style=Paint.Style.STROKE;pen.color=if(available)Studio.green else 0xFFE2C18A.toInt();pen.strokeWidth=1.5f*density
                    canvas.drawCircle(foot.x.toFloat(),foot.y.toFloat(),7*density,pen)
                    pen.style=Paint.Style.FILL;canvas.drawCircle(foot.x.toFloat(),foot.y.toFloat(),2*density,pen)
                }
            }
            // Krátká hloubková hrana tvoří hranatý zaměřovač bez zakrytí objektu.
            pen.color=0x80BB9DF9.toInt();pen.strokeWidth=density
            canvas.drawLine(rect.right,rect.top,rect.right+4*density,rect.top-4*density,pen)
            canvas.drawLine(rect.right+4*density,rect.top-4*density,rect.right+4*density,rect.top+arm*.7f,pen)
            if(labels && frame.width()>64*density) {
                pen.textSize=11*density;pen.typeface=mono
                val w=(pen.measureText(target.title)+18*density).coerceAtMost(min(280*density,frame.width()-16*density))
                val title=fitText(target.title,w-18*density)
                val labelHeight=(if(target.subtitle.isBlank())25 else 40)*density
                val safe=RectF(frame).apply {inset(8*density,6*density)}
                if(safe.height()<labelHeight)return@forEach
                val candidates=listOf(rect.left to rect.top-labelHeight-5*density,rect.left to rect.bottom+5*density,
                    rect.right+5*density to rect.centerY()-labelHeight/2,rect.left-w-5*density to rect.centerY()-labelHeight/2)
                val center=RectF(rect).apply {inset(width()*.2f,height()*.2f)}
                val position=candidates.map {(x,y)->
                    val left=x.coerceIn(safe.left,(safe.right-w).coerceAtLeast(safe.left));val top=y.coerceIn(safe.top,safe.bottom-labelHeight)
                    RectF(left,top,left+w,top+labelHeight)
                }.firstOrNull {candidate->!RectF.intersects(candidate,center) && (0 until used).none {RectF.intersects(usedLabels[it],candidate)}}
                if(position!=null && used<usedLabels.size) {
                    pill.set(position)
                    usedLabels[used++].set(pill)
                    pen.style=Paint.Style.FILL;pen.color=0xEB12131B.toInt();canvas.drawRect(pill,pen)
                    pen.color=Studio.violet;canvas.drawRect(pill.left,pill.top,pill.left+2*density,pill.bottom,pen)
                    canvas.drawText(title,pill.left+9*density,pill.top+16*density,pen)
                    if(target.subtitle.isNotBlank()) {
                        pen.typeface=medium;pen.textSize=9*density;pen.color=0xFFCED0DC.toInt()
                        canvas.drawText(fitText(target.subtitle,w-18*density),pill.left+9*density,pill.top+31*density,pen)
                    }
                }
            }
        }
        if(mapping!=null && !paused)analysisGuide?.let {guide->
            val bounds=m.box(guide)
            rect.set((bounds.left*width).toFloat(),(bounds.top*height).toFloat(),(bounds.right*width).toFloat(),(bounds.bottom*height).toFloat())
            if(RectF.intersects(rect,frame)){
                val arm=min(14*density,min(rect.width(),rect.height())*.4f)
                bracket(canvas,rect,Studio.violet,1.5f*density,arm)
                pen.color=Studio.violet;pen.strokeWidth=density
                canvas.drawLine(rect.centerX()-5*density,rect.centerY(),rect.centerX()+5*density,rect.centerY(),pen)
                canvas.drawLine(rect.centerX(),rect.centerY()-5*density,rect.centerX(),rect.centerY()+5*density,pen)
            }
        }
        canvas.restoreToCount(overlay)
        val focusAge=now-focusTime
        if(focusTime>0 && focusAge<1250) {
            val size=(27+5*(1-min(focusAge/180f,1f)))*density
            rect.set(focusX-size,focusY-size,focusX+size,focusY+size)
            val color=when(focusState){1->Studio.green;-1->0xFFE2C18A.toInt();else->Color.WHITE}
            bracket(canvas,rect,color,density,10*density);postInvalidateOnAnimation()
        }
        if(now-changedAt<100 && targets.isNotEmpty())postInvalidateOnAnimation()
        if(paused || targets.isEmpty()) {
            val label=if(paused)"ANALÝZA POZASTAVENA" else hint
            pen.typeface=medium;pen.textSize=10*density;pen.color=0xBBD8DEEA.toInt();pen.style=Paint.Style.FILL
            if(label.isNotBlank() && frame.width()>60*density && frame.height()>45*density)canvas.drawText(fitText(label,frame.width()-42*density),frame.left+21*density,frame.bottom-22*density,pen)
        }
        if(!noteBounds.isEmpty) {
            pen.typeface=medium;pen.textSize=11*density;pen.style=Paint.Style.FILL
            val label=fitText(measurementNote,noteBounds.width()-24*density)
            pen.color=0xF512131B.toInt();canvas.drawRoundRect(noteBounds,5*density,5*density,pen)
            pen.color=measurementColor;canvas.drawRoundRect(noteBounds.left+4*density,noteBounds.top+8*density,noteBounds.left+7*density,noteBounds.bottom-8*density,1.5f*density,1.5f*density,pen)
            canvas.drawText(label,noteBounds.left+13*density,noteBounds.top+20*density,pen)
        }
        if(calibrationEditing)drawMagnifier(canvas,m)
    }
    private fun drawMagnifier(canvas: Canvas,m: FrameMapping) {
        val point=aim ?: return;val source=calibrationImage ?: return
        val pointer=xy(point,m);val radius=54*density
        val cx=if(pointer.x>width*.5 && pointer.y<height*.5)radius+18*density else width-radius-18*density
        val cy=radius+62*density
        val sample=22f
        val src=RectF((point.x*source.width-sample).toFloat(),(point.y*source.height-sample).toFloat(),(point.x*source.width+sample).toFloat(),(point.y*source.height+sample).toFloat())
        val dst=RectF(cx-radius,cy-radius,cx+radius,cy+radius)
        val clip=Path().apply {addCircle(cx,cy,radius,Path.Direction.CW)}
        val saved=canvas.save();canvas.clipPath(clip);canvas.drawColor(Studio.background)
        val transform=Matrix().apply {setRectToRect(src,dst,Matrix.ScaleToFit.FILL)}
        pen.style=Paint.Style.FILL;pen.isFilterBitmap=true;canvas.drawBitmap(source,transform,pen);canvas.restoreToCount(saved)
        pen.style=Paint.Style.STROKE;pen.strokeWidth=2*density;pen.color=Studio.violet;canvas.drawCircle(cx,cy,radius,pen)
        canvas.drawLine(cx-10*density,cy,cx+10*density,cy,pen);canvas.drawLine(cx,cy-10*density,cx,cy+10*density,pen)
        pen.style=Paint.Style.FILL;pen.textSize=9*density;pen.typeface=medium;canvas.drawText("DETAIL BODU",cx-30*density,cy+radius+16*density,pen)
        pen.style=Paint.Style.STROKE;pen.strokeWidth=density;canvas.drawCircle(pointer.x.toFloat(),pointer.y.toFloat(),20*density,pen)
    }
    private fun calibrationTouch(event: MotionEvent): Boolean {
        val viewPoint=V2(event.x/width.coerceAtLeast(1).toDouble(),event.y/height.coerceAtLeast(1).toDouble())
        val visible=viewport?.let {viewPoint.x in it.left..it.right && viewPoint.y in it.top..it.bottom} ?: true
        val point=if(visible)mapping?.toImage(viewPoint)else null
        if(event.actionMasked==MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true);calibrationMultitouch=false;calibrationGesture=point!=null
            draggingCorner=corners.indices.minByOrNull {i->val p=xy(corners[i],currentMapping());hypot(p.x-event.x,p.y-event.y)}
                ?.takeIf {i->val p=xy(corners[i],currentMapping());hypot(p.x-event.x,p.y-event.y)<=32*density} ?: -1
            if(draggingCorner>=0)selectedCorner=draggingCorner
            aim=point;invalidate();return true
        }
        if(event.pointerCount>1 || event.actionMasked==MotionEvent.ACTION_POINTER_DOWN){calibrationMultitouch=true;aim=null;invalidate();return true}
        if(event.actionMasked==MotionEvent.ACTION_MOVE && !calibrationMultitouch && calibrationGesture) {
            aim=point
            if(point!=null && draggingCorner>=0)onCornerMove?.invoke(draggingCorner,point)
            invalidate()
        }
        if(event.actionMasked==MotionEvent.ACTION_UP) {
            performClick()
            if(!calibrationMultitouch && calibrationGesture && point!=null) {
                if(draggingCorner>=0)onCornerMove?.invoke(draggingCorner,point)
                else if(corners.size<4)onPoint?.invoke(point)
            } else if(!calibrationMultitouch)onCalibrationMiss?.invoke()
            aim=null;draggingCorner=-1;calibrationGesture=false;parent?.requestDisallowInterceptTouchEvent(false);invalidate()
        }
        if(event.actionMasked==MotionEvent.ACTION_CANCEL){aim=null;draggingCorner=-1;calibrationGesture=false;parent?.requestDisallowInterceptTouchEvent(false);invalidate()}
        return true
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if(calibrationEditing)return calibrationTouch(event)
        if(event.actionMasked==MotionEvent.ACTION_DOWN)pinched=false
        pinch.onTouchEvent(event)
        if(event.actionMasked==MotionEvent.ACTION_UP && !pinched) {
            performClick()
            val viewPoint=V2(event.x/width.toDouble(),event.y/height.toDouble())
            val visible=viewport?.let {viewPoint.x in it.left..it.right && viewPoint.y in it.top..it.bottom} ?: true
            val p=if(visible)currentMapping().toImage(viewPoint)else null
            if(p!=null)if(pointMode){if(mapping!=null)onPoint?.invoke(p)}else onFocus?.invoke(event.x,event.y)
        }
        return true
    }
    override fun performClick(): Boolean {super.performClick();return true}
}
