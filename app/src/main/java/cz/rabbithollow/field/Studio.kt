package cz.rabbithollow.field

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView

object Studio {
    // CCTV-inspired graphite/navy surfaces with a restrained cyan tracking signal.
    val background=Color.rgb(7,11,17)
    val surface=Color.rgb(13,20,29)
    val raised=Color.rgb(19,30,42)
    val ink=Color.rgb(231,242,249)
    val muted=Color.rgb(137,160,176)
    val line=Color.rgb(37,59,73)
    val violet=Color.rgb(86,220,235)
    val accent=Color.rgb(16,112,139)
    val green=Color.rgb(111,224,174)
    private const val rowTint=0x1356DCEB
    private val feedback=ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_pressed),intArrayOf(android.R.attr.state_focused),intArrayOf()),
        intArrayOf(0x3356DCEB,0x2456DCEB,0x1C56DCEB)
    )

    fun dp(context: Context,value: Float)=value*context.resources.displayMetrics.density
    fun shape(context: Context,color: Int,stroke: Boolean=true,radius: Float=8f)=GradientDrawable().apply {
        setColor(color);cornerRadius=dp(context,radius)
        if(stroke)setStroke(dp(context,1f).toInt().coerceAtLeast(1),line)
    }

    /** Header and rail read as edge-to-edge shelves, not as individual tiles. */
    fun chrome(context: Context,bottom: Boolean)=object: Drawable() {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            paint.shader=LinearGradient(0f,bounds.top.toFloat(),0f,bounds.bottom.toFloat(),
                if(bottom)surface else raised,if(bottom)background else surface,Shader.TileMode.CLAMP)
            canvas.drawRect(bounds,paint)
            paint.shader=null
            paint.color=line
            val h=dp(context,1f)
            if(bottom)canvas.drawRect(bounds.left.toFloat(),bounds.top.toFloat(),bounds.right.toFloat(),bounds.top+h,paint)
            else canvas.drawRect(bounds.left.toFloat(),bounds.bottom-h,bounds.right.toFloat(),bounds.bottom.toFloat(),paint)
        }
        override fun setAlpha(alpha: Int){paint.alpha=alpha}
        override fun setColorFilter(filter: ColorFilter?){paint.colorFilter=filter}
        @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
    }

    fun ripple(context: Context,color: Int,stroke: Boolean=true)=RippleDrawable(
        feedback,
        if(color==accent)GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(112,82,182),Color.rgb(80,54,139))).apply {cornerRadius=dp(context,10f)}
        else shape(context,color,stroke,10f),
        shape(context,Color.WHITE,false,10f)
    )

    /** Row emphasis is a small edge stripe and a divider, not a bordered tile. */
    fun row(context: Context,selected: Boolean=false)=RippleDrawable(feedback,object: Drawable() {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            if(selected){
                paint.color=rowTint
                canvas.drawRect(bounds,paint)
            }
            paint.color=if(selected)violet else line
            val rule=dp(context,if(selected)1.5f else 1f)
            canvas.drawRect(bounds.left.toFloat(),bounds.bottom-rule,bounds.right.toFloat(),bounds.bottom.toFloat(),paint)
        }
        override fun setAlpha(alpha: Int){paint.alpha=alpha}
        override fun setColorFilter(filter: ColorFilter?){paint.colorFilter=filter}
        @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
    },shape(context,Color.WHITE,false,0f))

    /** The active marker is a locator on the rail, not a boxed navigation item. */
    fun nav(context: Context,selected: Boolean)=RippleDrawable(
        feedback,
        if(selected)object: Drawable() {
            private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
            private var halo: Shader?=null
            private var opacity=255

            override fun onBoundsChange(bounds: Rect) {
                val center=bounds.exactCenterX()
                val top=bounds.top.toFloat()
                val radius=(bounds.width()/2f).coerceIn(1f,dp(context,48f))
                val verticalRadius=dp(context,20f).coerceAtMost(radius)
                // Fade on both axes to prevent the visible square corners of a segment wash.
                halo=RadialGradient(center,top,radius,0x24DEC6FF,0x00DEC6FF,Shader.TileMode.CLAMP)
                    .apply {setLocalMatrix(Matrix().apply {setScale(1f,verticalRadius/radius,center,top)})}
            }

            override fun draw(canvas: Canvas) {
                val top=bounds.top.toFloat()
                val center=bounds.exactCenterX()
                val half=dp(context,11f).coerceAtMost(bounds.width()/2f)
                val thickness=dp(context,2f)
                halo?.let {
                    paint.color=Color.WHITE
                    paint.alpha=opacity
                    paint.shader=it
                    canvas.drawRect(bounds,paint)
                    paint.shader=null
                }
                paint.color=violet
                paint.alpha=opacity
                canvas.drawRoundRect(center-half,top,center+half,top+thickness,thickness/2f,thickness/2f,paint)
            }

            override fun setAlpha(alpha: Int){opacity=alpha;invalidateSelf()}
            override fun setColorFilter(filter: ColorFilter?){paint.colorFilter=filter;invalidateSelf()}
            @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
        }else null,shape(context,Color.WHITE,false,0f)
    )

}

/** Ikona je skutečně centrovaný View; nezávisí na skryté textové základně ani velikosti písma. */
class StudioIconButton(context: Context,iconName: String,label: String,active: Boolean=false): View(context) {
    private val icon=StudioIcon(context,iconName)
    init {
        minimumWidth=Studio.dp(context,48f).toInt();minimumHeight=minimumWidth
        isClickable=true;isFocusable=true;contentDescription=label;tooltipText=label;setActive(active)
    }
    fun setActive(active: Boolean) {
        isSelected=active;icon.iconColor=if(active)Studio.violet else Studio.ink
        background=Studio.ripple(context,if(active)0x1BDEC6FF else Color.TRANSPARENT,false);invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size=Studio.dp(context,22f).toInt();val x=(width-size)/2;val y=(height-size)/2
        icon.setBounds(x,y,x+size,y+size);icon.draw(canvas)
    }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(info);info.className="android.widget.Button"}
}

/** Monoline ikony mají stejnou optickou tloušťku a nenahrazují čitelné popisky. */
class StudioIcon(private val context: Context,private val name: String,var iconColor: Int=Studio.muted): Drawable() {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {style=Paint.Style.STROKE;strokeWidth=1.8f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val path=Path()
    override fun draw(canvas: Canvas) {
        val saved=canvas.save();canvas.translate(bounds.left.toFloat(),bounds.top.toFloat());canvas.scale(bounds.width()/24f,bounds.height()/24f)
        pen.color=iconColor;path.reset()
        fun line(x: Float,y: Float,xx: Float,yy: Float)=canvas.drawLine(x,y,xx,yy,pen)
        when(name) {
            "scan"->{line(3f,8f,3f,4f);line(3f,4f,7f,4f);line(17f,4f,21f,4f);line(21f,4f,21f,8f);line(3f,16f,3f,20f);line(3f,20f,7f,20f);line(17f,20f,21f,20f);line(21f,20f,21f,16f);for(x in listOf(7f,10f,12f,16f))line(x,8f,x,16f)}
            "speed"->{canvas.drawArc(RectF(3f,4f,21f,22f),185f,170f,false,pen);line(12f,13f,17f,8f);line(5f,18f,19f,18f);canvas.drawCircle(12f,13f,1f,pen)}
            "paw"->{
                for((x,y) in listOf(4.7f to 9.5f,9.3f to 6.5f,14.7f to 6.5f,19.3f to 9.5f))
                    canvas.drawOval(RectF(x-1.6f,y-2.4f,x+1.6f,y+2.4f),pen)
                path.moveTo(6f,17.4f)
                path.cubicTo(6f,15.2f,9.7f,11.8f,12f,11.8f)
                path.cubicTo(14.3f,11.8f,18f,15.2f,18f,17.4f)
                path.cubicTo(18f,21.2f,14.5f,19.9f,12f,19.9f)
                path.cubicTo(9.5f,19.9f,6f,21.2f,6f,17.4f)
                path.close()
                canvas.drawPath(path,pen)
            }
            "car"->{
                path.moveTo(4f,17.5f);path.lineTo(4f,12.5f);path.lineTo(6.3f,10.8f)
                path.lineTo(8f,6.6f);path.lineTo(16f,6.6f);path.lineTo(17.7f,10.8f)
                path.lineTo(20f,12.5f);path.lineTo(20f,17.5f);path.close();canvas.drawPath(path,pen)
                line(6.3f,10.8f,17.7f,10.8f)
                line(6.2f,17.5f,6.2f,19.5f);line(17.8f,17.5f,17.8f,19.5f)
                line(6.8f,14f,8.5f,14f);line(15.5f,14f,17.2f,14f)
            }
            "pause"->{line(8f,5f,8f,19f);line(16f,5f,16f,19f)}
            "play"->{path.moveTo(8f,4f);path.lineTo(19f,12f);path.lineTo(8f,20f);path.close();canvas.drawPath(path,pen)}
            "export"->{line(12f,3f,12f,15f);line(8f,7f,12f,3f);line(12f,3f,16f,7f);path.moveTo(5f,13f);path.lineTo(5f,20f);path.lineTo(19f,20f);path.lineTo(19f,13f);canvas.drawPath(path,pen)}
            "settings"->{for((x,y) in listOf(6f to 8f,12f to 16f,18f to 10f)){line(x,3f,x,y-2f);line(x,y+2f,x,21f);canvas.drawCircle(x,y,2f,pen)}}
            "expand"->{for((x,sx)in listOf(4f to 1,20f to -1))for((y,sy)in listOf(4f to 1,20f to -1)){line(x,y,x+5*sx,y);line(x,y,x,y+5*sy)}}
            "panel"->{canvas.drawRoundRect(RectF(3f,4f,21f,20f),2f,2f,pen);line(15f,4f,15f,20f)}
            "menu"->{for(x in listOf(5f,12f,19f))canvas.drawCircle(x,12f,.8f,pen)}
            "chevron"->{path.moveTo(9f,5f);path.lineTo(16f,12f);path.lineTo(9f,19f);canvas.drawPath(path,pen)}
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
    private val caption=TextView(context).apply {importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    private val glyph=View(context).apply {background=icon;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    private var renderedActive: Boolean?=null
    init {
        orientation=VERTICAL;gravity=Gravity.CENTER;isClickable=true;isFocusable=true;contentDescription=label
        minimumHeight=Studio.dp(context,68f).toInt();setPadding(Studio.dp(context,4f).toInt(),Studio.dp(context,9f).toInt(),Studio.dp(context,4f).toInt(),Studio.dp(context,9f).toInt())
        addView(glyph,LayoutParams(Studio.dp(context,24f).toInt(),Studio.dp(context,24f).toInt()))
        caption.text=label;caption.textSize=11f;caption.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL);caption.gravity=Gravity.CENTER
        caption.includeFontPadding=false;caption.maxLines=2
        addView(caption,LayoutParams(-1,-2).apply {topMargin=Studio.dp(context,6f).toInt()});setActive(false)
    }
    fun setActive(active: Boolean) {
        if(renderedActive==active)return
        renderedActive=active
        isSelected=active
        icon.iconColor=if(active)Studio.violet else Studio.muted
        glyph.invalidate()
        caption.setTextColor(icon.iconColor)
        background=Studio.nav(context,active)
    }
    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo){
        super.onInitializeAccessibilityNodeInfo(info)
        info.className="android.widget.Button"
    }
}
