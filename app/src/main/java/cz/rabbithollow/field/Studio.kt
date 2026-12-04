package cz.rabbithollow.field

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

object Studio {
    val background=Color.rgb(12,14,18)
    val surface=Color.rgb(23,26,32)
    val raised=Color.rgb(31,35,43)
    val ink=Color.rgb(237,240,246)
    val muted=Color.rgb(151,160,177)
    val line=Color.rgb(46,52,63)
    val violet=Color.rgb(187,157,249)
    val accent=Color.rgb(113,81,170)
    val green=Color.rgb(139,214,177)
    fun dp(context: Context,value: Float)=value*context.resources.displayMetrics.density
    fun shape(context: Context,color: Int,stroke: Boolean=true,radius: Float=8f)=GradientDrawable().apply {
        setColor(color);cornerRadius=dp(context,radius);if(stroke)setStroke(dp(context,1f).toInt().coerceAtLeast(1),line)
    }
    fun ripple(context: Context,color: Int,stroke: Boolean=true)=RippleDrawable(ColorStateList.valueOf(0x20FFFFFF),shape(context,color,stroke),shape(context,Color.WHITE,false))
}

/** Monoline ikony mají stejnou optickou tloušťku a nenahrazují čitelné popisky. */
class StudioIcon(private val context: Context,private val name: String,var iconColor: Int=Studio.muted): Drawable() {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=1.65f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val path=Path()
    override fun draw(canvas: Canvas) {
        val saved=canvas.save();canvas.translate(bounds.left.toFloat(),bounds.top.toFloat());canvas.scale(bounds.width()/24f,bounds.height()/24f)
        pen.color=iconColor;path.reset()
        fun line(x: Float,y: Float,xx: Float,yy: Float)=canvas.drawLine(x,y,xx,yy,pen)
        when(name) {
            "scan"->{line(3f,8f,3f,4f);line(3f,4f,7f,4f);line(17f,4f,21f,4f);line(21f,4f,21f,8f);line(3f,16f,3f,20f);line(3f,20f,7f,20f);line(17f,20f,21f,20f);line(21f,20f,21f,16f);for(x in listOf(7f,10f,12f,16f))line(x,8f,x,16f)}
            "speed"->{canvas.drawArc(RectF(3f,4f,21f,22f),185f,170f,false,pen);line(12f,13f,17f,8f);line(5f,18f,19f,18f);canvas.drawCircle(12f,13f,1f,pen)}
            "paw"->{canvas.drawOval(RectF(3f,6f,7f,12f),pen);canvas.drawOval(RectF(8f,3f,12f,9f),pen);canvas.drawOval(RectF(14f,3f,18f,9f),pen);canvas.drawOval(RectF(19f,7f,23f,13f),pen);path.moveTo(6f,18f);path.cubicTo(6f,14f,10f,11f,13f,11f);path.cubicTo(16f,11f,20f,15f,20f,18f);path.cubicTo(20f,22f,16f,20f,13f,20f);path.cubicTo(10f,20f,6f,23f,6f,18f);canvas.drawPath(path,pen)}
            "car"->{path.moveTo(4f,16f);path.lineTo(4f,12f);path.lineTo(6f,11f);path.lineTo(8f,6f);path.lineTo(17f,6f);path.lineTo(19f,11f);path.lineTo(21f,12f);path.lineTo(21f,17f);path.lineTo(4f,17f);canvas.drawPath(path,pen);line(6f,11f,19f,11f);line(6f,18f,6f,20f);line(19f,18f,19f,20f);line(7f,14f,9f,14f);line(16f,14f,18f,14f)}
            "pause"->{line(8f,5f,8f,19f);line(16f,5f,16f,19f)}
            "play"->{path.moveTo(8f,4f);path.lineTo(19f,12f);path.lineTo(8f,20f);path.close();canvas.drawPath(path,pen)}
            "export"->{line(12f,3f,12f,15f);line(8f,7f,12f,3f);line(12f,3f,16f,7f);path.moveTo(5f,13f);path.lineTo(5f,20f);path.lineTo(19f,20f);path.lineTo(19f,13f);canvas.drawPath(path,pen)}
            "settings"->{for((x,y) in listOf(6f to 8f,12f to 16f,18f to 10f)){line(x,3f,x,y-2f);line(x,y+2f,x,21f);canvas.drawCircle(x,y,2f,pen)}}
            "expand"->{for((x,sx)in listOf(4f to 1,20f to -1))for((y,sy)in listOf(4f to 1,20f to -1)){line(x,y,x+5*sx,y);line(x,y,x,y+5*sy)}}
            "panel"->{canvas.drawRoundRect(RectF(3f,4f,21f,20f),2f,2f,pen);line(15f,4f,15f,20f)}
            "lens"->{canvas.drawCircle(12f,12f,8.5f,pen);canvas.drawCircle(12f,12f,4f,pen);line(17f,5f,19f,3f)}
            "torch"->{path.moveTo(14f,2f);path.lineTo(5f,14f);path.lineTo(11f,14f);path.lineTo(10f,22f);path.lineTo(20f,9f);path.lineTo(13f,9f);path.close();canvas.drawPath(path,pen)}
            "minus"->line(5f,12f,19f,12f)
            "plus"->{line(5f,12f,19f,12f);line(12f,5f,12f,19f)}
            "close"->{line(6f,6f,18f,18f);line(18f,6f,6f,18f)}
            "grid"->{for(x in listOf(8f,16f))line(x,3f,x,21f);for(y in listOf(8f,16f))line(3f,y,21f,y)}
            "focus"->{canvas.drawRoundRect(RectF(4f,4f,20f,20f),3f,3f,pen);canvas.drawCircle(12f,12f,3f,pen)}
            else->{canvas.drawCircle(12f,12f,8f,pen);line(12f,8f,12f,13f);line(12f,16f,12f,16.2f)}
        }
        canvas.restoreToCount(saved)
    }
    override fun setAlpha(alpha: Int){pen.alpha=alpha}
    override fun setColorFilter(filter: ColorFilter?){pen.colorFilter=filter}
    @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth()=Studio.dp(context,22f).toInt()
    override fun getIntrinsicHeight()=Studio.dp(context,22f).toInt()
}

class StudioNav(context: Context,val label: String,iconName: String): LinearLayout(context) {
    private val icon=StudioIcon(context,iconName)
    private val caption=TextView(context)
    private val glyph=View(context).apply {background=icon}
    init {
        orientation=VERTICAL;gravity=Gravity.CENTER;isClickable=true;isFocusable=true;contentDescription=label
        setPadding(0,Studio.dp(context,10f).toInt(),0,Studio.dp(context,10f).toInt())
        addView(glyph,LayoutParams(Studio.dp(context,24f).toInt(),Studio.dp(context,24f).toInt()))
        caption.text=label;caption.textSize=9f;caption.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);caption.gravity=Gravity.CENTER
        addView(caption,LayoutParams(-1,-2).apply {topMargin=Studio.dp(context,8f).toInt()});setActive(false)
    }
    fun setActive(active: Boolean) {
        isSelected=active;icon.iconColor=if(active)Studio.violet else Studio.muted;glyph.invalidate();caption.setTextColor(icon.iconColor)
        background=Studio.ripple(context,if(active)Color.rgb(44,37,59) else Color.TRANSPARENT,false)
    }
}
