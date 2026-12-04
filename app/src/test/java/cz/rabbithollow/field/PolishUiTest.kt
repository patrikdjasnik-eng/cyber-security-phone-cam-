package cz.rabbithollow.field

import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.TextView
import cz.rabbithollow.field.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w360dp-h640dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PolishUiTest {
    private fun find(view: View,label: String): View? {
        if(view.contentDescription?.toString()==label)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)find(view.getChildAt(i),label)?.let {return it}
        return null
    }
    private fun layout(root: View,width: Int=360,height: Int=640) {
        repeat(4){root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));root.layout(0,0,width,height)}
    }
    private fun bounds(view: View): Rect {val b=Rect();assertTrue("${view.contentDescription ?: view.tag} viditelný",view.getGlobalVisibleRect(b));return b}
    private fun noClippedText(view: TextView) {
        assertTrue("Text ${view.text}: celý řádek se musí vejít",view.layout.height<=view.height-view.compoundPaddingTop-view.compoundPaddingBottom)
        for(i in 0 until view.layout.lineCount)assertTrue("Text ${view.text}: konec řádku",view.layout.getLineRight(i)<=view.width-view.compoundPaddingLeft-view.compoundPaddingRight+1)
    }
    private fun save(root: View,name: String,width: Int=360,height: Int=640) {
        layout(root,width,height);val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        val file=File("build/ui-previews/$name.png");file.parentFile!!.mkdirs();file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun enlargedTextStaysInsideItsToolbarAndFixedActionsRemainSeparate() {
        RuntimeEnvironment.setFontScale(1.6f)
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        try {
            val root=controller.get().findViewById<View>(android.R.id.content)
            for(label in listOf("Sklad","Provoz","Příroda")) {
                find(root,label)!!.performClick();layout(root)
                val scroller=root.findViewWithTag<HorizontalScrollView>("camera-actions")
                val settings=find(root,"Kvalita kamery a expozice")!!;val expand=find(root,"Celá obrazovka")!!
                assertTrue(settings is StudioIconButton);assertTrue(expand is StudioIconButton)
                val scrollBounds=bounds(scroller);val settingsBounds=bounds(settings);val expandBounds=bounds(expand)
                assertTrue(scrollBounds.right<settingsBounds.left);assertTrue(settingsBounds.right<=expandBounds.left)
                assertEquals(48,expandBounds.width());assertEquals(48,expandBounds.height())
                val actions=scroller.getChildAt(0) as ViewGroup
                for(i in 0 until actions.childCount){val v=actions.getChildAt(i);if(v is TextView)noClippedText(v)}
                noClippedText(root.findViewWithTag("camera-status"))
                assertTrue("Náhled nesmí zaniknout kvůli ovládání",bounds(root.findViewWithTag("camera-stage")).height()>=120)
                scroller.fullScroll(View.FOCUS_RIGHT);layout(root)
                assertFalse(Rect.intersects(bounds(settings),bounds(expand)))
            }
            root.findViewWithTag<HorizontalScrollView>("camera-actions").scrollTo(0,0)
            save(root,"veloscope-kompaktni-velke-pismo")
        } finally {controller.stop().destroy();RuntimeEnvironment.setFontScale(1f)}
    }
    @Test fun statusLineChangesDoNotMoveTheCameraOrExpandButton() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        try {
            val root=controller.get().findViewById<View>(android.R.id.content);layout(root)
            val status=root.findViewWithTag<TextView>("camera-status");val stage=root.findViewWithTag<View>("camera-stage")
            val before=bounds(stage);val expand=bounds(find(root,"Celá obrazovka")!!)
            status.text="Krátký stav";layout(root);assertEquals(before,bounds(stage))
            status.text="Dlouhý konkrétní důvod čekání na metrickou rovinu včetně několika údajů a dalšího vysvětlení pro uživatele.";layout(root)
            assertEquals(before,bounds(stage));assertEquals(expand,bounds(find(root,"Celá obrazovka")!!));noClippedText(status)
        }finally {controller.stop().destroy()}
    }
    @Test fun renamedLauncherHasAnAdaptiveIconAndUserDataKeepsTheSamePackage() {
        val app=RuntimeEnvironment.getApplication();val info=app.packageManager.getApplicationInfo(app.packageName,0)
        assertEquals("VeloScope",app.packageManager.getApplicationLabel(info).toString())
        assertEquals("cz.rabbithollow.field.preview",app.packageName)
        val icon=app.getDrawable(R.mipmap.ic_launcher)!!;assertTrue(icon is AdaptiveIconDrawable)
        val bitmap=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888);icon.setBounds(0,0,512,512);icon.draw(Canvas(bitmap))
        val file=File("build/ui-previews/veloscope-ikona.png");file.parentFile!!.mkdirs();file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test @Config(qualifiers="w412dp-h915dp-port-mdpi") fun allNativeScreensAndSettingsShareTheNewIdentity() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        try {
            val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
            for((label,file) in listOf("Sklad" to "sklad","Provoz" to "provoz","Příroda" to "priroda","Vozidlo" to "vozidlo")) {
                find(root,label)!!.performClick();layout(root,412,915)
                assertEquals("VeloScope",root.findViewWithTag<TextView>("brand-name").text.toString())
                save(root,"veloscope-$file",412,915)
            }
            find(root,"Příroda")!!.performClick();find(root,"Let")!!.performClick();save(root,"veloscope-let",412,915)
            find(root,"Kvalita kamery a expozice")!!.performClick();shadowOf(Looper.getMainLooper()).idle()
            val dialog=ShadowAlertDialog.getLatestAlertDialog();val body=dialog.window!!.decorView
            save(body,"veloscope-nastaveni",380,760);dialog.dismiss()
        } finally {controller.stop().destroy()}
    }
    @Test fun annotationsCannotPaintIntoCameraLetterboxingEvenWithLongLabels() {
        val hud=HudView(RuntimeEnvironment.getApplication()).apply {
            hint="";mapping=FrameMapping.IDENTITY;viewport=Box(.3,.1,.7,.9)
            targets=listOf(HudTarget(Box(.32,.3,.68,.6),"#12 PŘÍLIŠ DLOUHÝ POPISEK OBJEKTU S RYCHLOSTÍ 128.5 km/h","Dlouhý doplňující text s kategorií a výsledkem detekce"))
        }
        hud.layout(0,0,400,400);val bitmap=Bitmap.createBitmap(400,400,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap)
        val base=0xFF20252D.toInt();canvas.drawColor(base);hud.draw(canvas)
        for(x in listOf(10,110,290,390))for(y in 0 until 400)assertEquals("Popisek mimo skutečný obraz x=$x y=$y",base,bitmap.getPixel(x,y))
        assertEquals(base,bitmap.getPixel(200,180));bitmap.recycle()
    }
    @Test fun aNewDetectionFrameDoesNotReplaceTheRowDuringAFingerTap() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        try {
            val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
            find(root,"Příroda")!!.performClick();find(root,"Let")!!.performClick()
            val first=TrackedVehicle(7,Vehicle(Box(.3,.3,.4,.4),"bird",.85,null),null,0,SpeedState.NEEDS_SCALE)
            val bind=MainActivity::class.java.getDeclaredMethod("applyAnimals",List::class.java,Map::class.java,Double::class.javaPrimitiveType).apply {isAccessible=true}
            bind.invoke(activity,listOf(first),emptyMap<Int,AirResult>(),1.0);layout(root)
            val row=find(root,"Informace: pták #7")!!
            val now=android.os.SystemClock.uptimeMillis()
            val down=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,20f,20f,0)
            row.dispatchTouchEvent(down);down.recycle()
            bind.invoke(activity,listOf(first.copy(vehicle=first.vehicle.copy(confidence=.9))),emptyMap<Int,AirResult>(),1.1);layout(root)
            assertSame("Nový snímek nesmí zrušit rozehraný dotyk",row,find(root,"Informace: pták #7"))
            val up=android.view.MotionEvent.obtain(now,now+120,android.view.MotionEvent.ACTION_UP,20f,20f,0)
            row.dispatchTouchEvent(up);up.recycle();shadowOf(Looper.getMainLooper()).idle()
            val dialog=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(dialog);assertTrue(dialog.isShowing);dialog.dismiss()
        }finally {controller.stop().destroy()}
    }
}
