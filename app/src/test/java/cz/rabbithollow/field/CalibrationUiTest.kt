package cz.rabbithollow.field

import android.app.AlertDialog
import android.graphics.*
import android.os.SystemClock
import android.view.*
import android.widget.EditText
import android.widget.TextView
import cz.rabbithollow.field.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w412dp-h915dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalibrationUiTest {
    private fun find(view: View,label: String): View? {
        if(view.contentDescription?.toString()==label)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)find(view.getChildAt(i),label)?.let {return it}
        return null
    }
    private fun layout(root: View) {repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(412,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(915,View.MeasureSpec.EXACTLY));root.layout(0,0,412,915)}}
    private fun save(root: View,name: String) {
        layout(root);val image=Bitmap.createBitmap(412,915,Bitmap.Config.ARGB_8888);root.draw(Canvas(image))
        val file=File("build/ui-previews/$name.png");file.parentFile!!.mkdirs();file.outputStream().use {image.compress(Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    private fun hud(root: View)=(root.findViewWithTag<ViewGroup>("camera-stage").getChildAt(2) as HudView)
    private fun event(view: HudView,action: Int,p: V2) {
        val q=view.mapping!!.toView(p);val time=SystemClock.uptimeMillis()
        val event=MotionEvent.obtain(time,time,action,(q.x*view.width).toFloat(),(q.y*view.height).toFloat(),0)
        view.onTouchEvent(event);event.recycle()
    }
    private fun tap(view: HudView,p: V2){event(view,MotionEvent.ACTION_DOWN,p);event(view,MotionEvent.ACTION_UP,p)}
    private val points=listOf(V2(.1,.8),V2(.9,.8),V2(.75,.2),V2(.25,.2))
    private fun start(root: View): Bitmap {
        find(root,"Provoz")!!.performClick();find(root,"Ruční")!!.performClick();layout(root)
        hud(root).mapping=FrameMapping.fit(540,960,hud(root).width,hud(root).height)
        find(root,"Kalibrace")!!.performClick()
        val dialog=ShadowAlertDialog.getLatestAlertDialog();val form=dialog.window!!.decorView
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        hud(root).mapping=FrameMapping.fit(540,960,hud(root).width,hud(root).height)
        (find(form,"Šířka plochy") as EditText).setText("3,0")
        (find(form,"Délka plochy") as EditText).setText("10")
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();layout(root)
        val view=hud(root);view.mapping=FrameMapping.fit(540,960,view.width,view.height)
        val source=Bitmap.createBitmap(540,960,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(source);canvas.drawColor(0xFF20252D.toInt());val pen=Paint().apply {color=0xFF4B525E.toInt();strokeWidth=2f}
        for(x in 0..540 step 60)canvas.drawLine(x.toFloat(),0f,x.toFloat(),960f,pen)
        for(y in 0..960 step 60)canvas.drawLine(0f,y.toFloat(),540f,y.toFloat(),pen)
        view.bitmap=source;view.updateCalibrationImage(source);SystemClock.sleep(900)
        return source
    }
    @Test fun fourPointsRequireReviewAndCanBeRepairedBeforeApplying() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val root=controller.get().findViewById<View>(android.R.id.content);val source=start(root);val view=hud(root)
        assertFalse(find(root,"Použít")!!.isEnabled)
        points.forEach {tap(view,it)}
        assertTrue(view.calibrationEditing);assertEquals(4,view.corners.size);assertTrue(find(root,"Použít")!!.isEnabled)
        event(view,MotionEvent.ACTION_DOWN,points[0]);event(view,MotionEvent.ACTION_MOVE,points[2]);event(view,MotionEvent.ACTION_UP,points[2])
        assertFalse(find(root,"Použít")!!.isEnabled);assertEquals(4,view.corners.size)
        // Dva shodné body opravíme přes callback stejného ovladače bez zadání zbylých rohů.
        view.onCornerMove!!.invoke(0,points[0]);assertTrue(find(root,"Použít")!!.isEnabled)
        save(root,"kalibrace-kontrola")
        find(root,"Použít")!!.performClick();assertFalse(view.calibrationEditing)
        assertTrue((find(root,"Stav měření") as TextView).text.contains("Kalibrace použita"))
        controller.stop().destroy();source.recycle()
    }
    @Test fun undoKeepsDimensionsAndCancelRestoresNormalCameraTools() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val root=controller.get().findViewById<View>(android.R.id.content);val source=start(root);val view=hud(root)
        tap(view,points[0]);tap(view,points[1]);find(root,"Zpět")!!.performClick()
        assertEquals(1,view.corners.size);assertFalse(find(root,"Použít")!!.isEnabled)
        event(view,MotionEvent.ACTION_DOWN,points[0]);event(view,MotionEvent.ACTION_MOVE,V2(.2,.7));save(root,"kalibrace-lupa")
        event(view,MotionEvent.ACTION_CANCEL,V2(.2,.7))
        find(root,"Zrušit")!!.performClick();assertFalse(view.calibrationEditing);assertTrue(view.corners.isEmpty())
        assertEquals(View.VISIBLE,find(root,"Kvalita kamery a expozice")!!.visibility)
        controller.stop().destroy();source.recycle()
    }
    @Test fun emptyDimensionsAreNeverFilledWithAnAssumedRoadWidth() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val root=controller.get().findViewById<View>(android.R.id.content)
        find(root,"Provoz")!!.performClick();find(root,"Ruční")!!.performClick();find(root,"Kalibrace")!!.performClick()
        val dialog=ShadowAlertDialog.getLatestAlertDialog();val width=find(dialog.window!!.decorView,"Šířka plochy") as EditText
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(width.text.isEmpty());dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();assertNotNull(width.error)
        dialog.dismiss();controller.stop().destroy()
    }
    @Test fun calibrationOwnsItsLoupeImageAndRejectsLetterboxTouches() {
        val view=HudView(org.robolectric.RuntimeEnvironment.getApplication()).apply {calibrationEditing=true;mapping=FrameMapping.fit(540,960,400,400)}
        view.layout(0,0,400,400)
        val source=Bitmap.createBitmap(540,960,Bitmap.Config.ARGB_8888);view.updateCalibrationImage(source);source.recycle()
        var points=0;view.onPoint={points++}
        val down=MotionEvent.obtain(0,0,MotionEvent.ACTION_DOWN,1f,200f,0);val up=MotionEvent.obtain(0,0,MotionEvent.ACTION_UP,1f,200f,0)
        view.onTouchEvent(down);view.onTouchEvent(up);assertEquals(0,points);down.recycle();up.recycle()
        tap(view,V2(.5,.5));assertEquals(1,points)
        val output=Bitmap.createBitmap(400,400,Bitmap.Config.ARGB_8888);view.draw(Canvas(output));output.recycle()
        view.calibrationEditing=false;assertEquals(0,view.calibrationImageWidth)
    }
    @Test fun automaticPlaneHighlightDoesNotPaintOutsideTheVisibleCameraViewport() {
        val view=HudView(org.robolectric.RuntimeEnvironment.getApplication()).apply {
            arMode=true;hint="";mapping=FrameMapping.IDENTITY;viewport=Box(.2,.1,.8,.9)
            planeOutline=listOf(V2(0.0,0.0),V2(1.0,0.0),V2(1.0,1.0),V2(0.0,1.0))
        }
        view.layout(0,0,400,400)
        val output=Bitmap.createBitmap(400,400,Bitmap.Config.ARGB_8888);val canvas=Canvas(output);canvas.drawColor(0xFF20252D.toInt());view.draw(canvas)
        assertEquals(0xFF20252D.toInt(),output.getPixel(10,200))
        assertNotEquals(0xFF20252D.toInt(),output.getPixel(200,200));output.recycle()
    }
}
