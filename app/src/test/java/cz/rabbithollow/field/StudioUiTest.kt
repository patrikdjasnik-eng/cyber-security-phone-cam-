package cz.rabbithollow.field

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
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
@Config(sdk=[34],qualifiers="w1000dp-h450dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@androidx.annotation.OptIn(androidx.camera.view.TransformExperimental::class)
class StudioUiTest {
    private fun find(view: View,label: String): View? {
        if(view.contentDescription?.toString()==label)return view
        if(view is ViewGroup)for(i in 0 until view.childCount){find(view.getChildAt(i),label)?.let {return it}}
        return null
    }
    private fun snapshot(root: View,name: String) {
        root.measure(View.MeasureSpec.makeMeasureSpec(1200,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(540,View.MeasureSpec.EXACTLY))
        root.layout(0,0,1200,540)
        val bitmap=Bitmap.createBitmap(1200,540,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        val file=File("build/ui-previews/$name.png");file.parentFile!!.mkdirs();file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun rendersNativeScannerAndKeepsActionsAccessible() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val root=controller.get().findViewById<View>(android.R.id.content)
        assertNotNull(find(root,"Sklad"));assertNotNull(find(root,"Provoz"));assertNotNull(find(root,"Vozidlo"))
        assertNotNull(find(root,"Kvalita kamery a expozice"));assertNotNull(find(root,"Celá obrazovka"))
        snapshot(root,"sklad")
        find(root,"Provoz")!!.performClick();snapshot(root,"provoz")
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
        assertNotNull(find(root,"Celá obrazovka"));assertEquals(View.VISIBLE,find(root,"Celá obrazovka")!!.visibility)
        find(root,"Celá obrazovka")!!.performClick();controller.stop().destroy()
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
}
