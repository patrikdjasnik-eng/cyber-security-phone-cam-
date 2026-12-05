package cz.rabbithollow.field

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.content.pm.ActivityInfo
import android.util.Size
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.OutputTransform
import cz.rabbithollow.field.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w412dp-h915dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@androidx.annotation.OptIn(androidx.camera.view.TransformExperimental::class)
class StudioUiTest {
    private fun find(view: View,label: String): View? {
        if(view.contentDescription?.toString()==label)return view
        if(view is ViewGroup)for(i in 0 until view.childCount){find(view.getChildAt(i),label)?.let {return it}}
        return null
    }
    private fun layout(root: View,width: Int=412,height: Int=915) {
        repeat(2) {
            root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            root.layout(0,0,width,height)
        }
    }
    private fun visibleBounds(view: View): Rect {
        val bounds=Rect();assertTrue("${view.contentDescription} musí být vidět",view.getGlobalVisibleRect(bounds))
        assertTrue(bounds.width()>0 && bounds.height()>0);return bounds
    }
    private fun snapshot(root: View,name: String,width: Int=412,height: Int=915) {
        layout(root,width,height)
        val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        val file=File("build/ui-previews/$name.png");file.parentFile!!.mkdirs();file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun rendersNativeScannerAndKeepsActionsAccessible() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val root=controller.get().findViewById<View>(android.R.id.content)
        assertNotNull(find(root,"Sklad"));assertNotNull(find(root,"Provoz"));assertNotNull(find(root,"Vozidlo"))
        assertNotNull(find(root,"Kvalita kamery a expozice"));assertNotNull(find(root,"Celá obrazovka"))
        snapshot(root,"sklad")
        find(root,"Provoz")!!.performClick();snapshot(root,"provoz")
        assertTrue((find(root,"Stav měření") as TextView).text.contains("Automaticky hledám"))
        assertNotNull(find(root,"Zaměřit AR"));assertNotNull(find(root,"Automaticky"))
        find(root,"Ruční")!!.performClick();snapshot(root,"provoz-rucni")
        assertTrue((find(root,"Stav měření") as TextView).text.contains("Chybí kalibrace"))
        assertNotNull(find(root,"Nastavit měřenou plochu"));assertNotNull(find(root,"Diagnostika měření"))
        find(root,"Vozidlo")!!.performClick();snapshot(root,"vozidlo")
        controller.stop().destroy()
    }
    @Test fun enlargedPreviewDoesNotHideExitControl() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val root=controller.get().findViewById<View>(android.R.id.content)
        find(root,"Celá obrazovka")!!.performClick()
        snapshot(root,"kamera-cela-obrazovka")
        val exit=find(root,"Ukončit celou obrazovku")!!
        val bounds=visibleBounds(exit);assertEquals(48,bounds.width());assertEquals(48,bounds.height())
        assertTrue(bounds.right<=root.width)
        exit.performClick();controller.stop().destroy()
    }
    @Test fun portraitManifestAndSingleColumnKeepCameraAndNavigationUsable() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,activity.packageManager.getActivityInfo(activity.componentName,0).screenOrientation)
        layout(root)
        val camera=visibleBounds(root.findViewWithTag("camera-pane"));val results=visibleBounds(root.findViewWithTag("results-panel"))
        val nav=visibleBounds(root.findViewWithTag("bottom-navigation"));val stage=visibleBounds(root.findViewWithTag("camera-stage"))
        assertEquals(camera.left,results.left);assertEquals(camera.width(),results.width())
        assertTrue(results.top>=camera.bottom);assertTrue(nav.top>=results.bottom);assertTrue(stage.height()>300)
        listOf("Sklad","Provoz","Vozidlo","Kvalita kamery a expozice","Celá obrazovka").forEach {visibleBounds(find(root,it)!!)}
        controller.stop().destroy()
    }
    @Test @Config(qualifiers="w360dp-h640dp-port-mdpi") fun narrowPhoneCanHideResultsAndKeepAnExitInReach() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val root=controller.get().findViewById<View>(android.R.id.content)
        layout(root,360,640)
        val original=visibleBounds(root.findViewWithTag("camera-stage")).height()
        find(root,"Sbalit panel výsledků")!!.performClick();layout(root,360,640)
        assertEquals(View.GONE,root.findViewWithTag<View>("results-panel").visibility)
        assertTrue(visibleBounds(root.findViewWithTag("camera-stage")).height()>original)
        visibleBounds(find(root,"Zobrazit panel výsledků")!!)
        find(root,"Celá obrazovka")!!.performClick();layout(root,360,640)
        val exit=visibleBounds(find(root,"Ukončit celou obrazovku")!!)
        assertEquals(48,exit.width());assertEquals(48,exit.height())
        find(root,"Ukončit celou obrazovku")!!.performClick();snapshot(root,"kompaktni-telefon",360,640)
        controller.stop().destroy()
    }
    @Test fun vehicleFormUsesTheFullPortraitPageWhenTheCameraPanelWasHidden() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val root=controller.get().findViewById<View>(android.R.id.content)
        find(root,"Sbalit panel výsledků")!!.performClick();find(root,"Vozidlo")!!.performClick();layout(root)
        assertEquals(View.GONE,root.findViewWithTag<View>("camera-pane").visibility)
        val bounds=visibleBounds(root.findViewWithTag("results-panel"));assertTrue(bounds.height()>650)
        assertNotNull(find(root,"Nastavit konektor"));visibleBounds(find(root,"Sklad")!!)
        find(root,"Sklad")!!.performClick();layout(root)
        assertEquals(View.VISIBLE,root.findViewWithTag<View>("camera-pane").visibility)
        assertEquals(View.GONE,root.findViewWithTag<View>("results-panel").visibility)
        controller.stop().destroy()
    }
    @Test fun cameraXTransformMatchesNormalizedGeometryForDifferentResolutions() {
        val sourceMatrix=Matrix().apply {setScale(640f,360f);postTranslate(640f,360f)}
        val targetMatrix=Matrix().apply {setScale(500f,281.25f);postTranslate(500f,400f)}
        val source=OutputTransform(sourceMatrix,Size(1280,720));val target=OutputTransform(targetMatrix,Size(1280,720))
        val points=floatArrayOf(0f,0f,1280f,0f,0f,720f);CoordinateTransform(source,target).mapPoints(points)
        val m=FrameMapping.fromPoints(V2(points[0]/1000.0,points[1]/800.0),V2(points[2]/1000.0,points[3]/800.0),V2(points[4]/1000.0,points[5]/800.0))
        assertNull(m.toImage(V2(.5,.02)))
        val p=V2(.3,.6);val back=m.toImage(m.toView(p))!!;assertEquals(p.x,back.x,1e-6);assertEquals(p.y,back.y,1e-6)
    }
    @Test fun reticlePreservesTheCenterOfTheObjectAndRejectsLetterboxTaps() {
        val context=org.robolectric.RuntimeEnvironment.getApplication()
        val hud=HudView(context).apply {hint="";mapping=FrameMapping.fit(1920,1080,1000,800)}
        hud.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));hud.layout(0,0,1000,800)
        hud.targets=listOf(HudTarget(Box(.2,.2,.6,.7),"DEMO","",key="one"))
        val bitmap=Bitmap.createBitmap(1000,800,Bitmap.Config.ARGB_8888);val canvas=Canvas(bitmap);canvas.drawColor(0xFF20252D.toInt());hud.draw(canvas)
        val center=hud.mapping!!.toView(V2(.4,.45))
        assertEquals(0xFF20252D.toInt(),bitmap.getPixel((center.x*1000).toInt(),(center.y*800).toInt()))
        val corner=hud.mapping!!.toView(V2(.2,.2))
        assertNotEquals(0xFF20252D.toInt(),bitmap.getPixel((corner.x*1000).toInt()+3,(corner.y*800).toInt()))
        assertNull(hud.mapping!!.toImage(V2(.5,.01)));bitmap.recycle()
    }
    @Test fun diagnosticsCanBeCopiedWithoutImagesOrScanValues() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
        find(root,"Provoz")!!.performClick();find(root,"Diagnostika měření")!!.performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val text=activity.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
        assertTrue(text.contains("VeloScope ${BuildConfig.VERSION_NAME}"));assertTrue(text.contains("Metrická plocha:"));assertTrue(text.contains("Dokončené analýzy:"))
        controller.stop().destroy()
    }
    @Test fun footMarkerDistinguishesValidGroundFromAnUnmappedPosition() {
        val hud=HudView(org.robolectric.RuntimeEnvironment.getApplication()).apply {hint="";mapping=FrameMapping.IDENTITY;labels=false}
        hud.layout(0,0,400,400)
        val bitmap=Bitmap.createBitmap(400,400,Bitmap.Config.ARGB_8888)
        for(available in listOf(true,false)) {
            hud.targets=listOf(HudTarget(Box(.2,.2,.6,.7),"", "",groundAvailable=available))
            val canvas=Canvas(bitmap);canvas.drawColor(0xFF20252D.toInt());hud.draw(canvas)
            assertEquals(if(available)Studio.green else 0xFFE2C18A.toInt(),bitmap.getPixel(160,280))
        }
        bitmap.recycle()
    }
    @Test fun calibratedMotionReachesTheNativeKmhReadout() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
        find(root,"Provoz")!!.performClick();layout(root)
        val hud=root.findViewWithTag<ViewGroup>("camera-stage").getChildAt(2) as HudView
        hud.mapping=FrameMapping.IDENTITY
        MainActivity::class.java.getDeclaredField("metricReady").apply {isAccessible=true}.setBoolean(activity,true)
        val calibration=RoadCalibration(listOf(V2(.1,.1),V2(.9,.1),V2(.9,.9),V2(.1,.9)),8.0,20.0)
        val tracker=VehicleTracker();var result=emptyList<TrackedVehicle>()
        for(i in 0..10) {
            val time=i*.1;val bottom=.2+time*.12;val box=Box(.4,bottom-.15,.6,bottom)
            result=tracker.update(listOf(Vehicle(box,"person",.9,calibration.project(box.foot))),time,true)
        }
        MainActivity::class.java.getDeclaredMethod("applyVehicles",List::class.java,Double::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,result,1.0)
        fun containsKmh(view: View): Boolean=when(view){is TextView->view.text.toString().contains("10.8 km/h");is ViewGroup->(0 until view.childCount).any {containsKmh(view.getChildAt(it))};else->false}
        assertTrue("Vypočtená rychlost se musí dostat až do nativního panelu",containsKmh(root))
        assertTrue(hud.targets.single().title.contains("10.8 km/h"))
        snapshot(root,"mereni-kmh-test")
        controller.stop().destroy()
    }
}
