package cz.rabbithollow.field

import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import cz.rabbithollow.field.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w412dp-h915dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimalUiTest {
    private fun find(view: View,label: String): View? {
        if(view.contentDescription?.toString()==label)return view
        if(view is ViewGroup)for(i in 0 until view.childCount)find(view.getChildAt(i),label)?.let {return it}
        return null
    }
    private fun textContains(view: View,value: String): Boolean=when(view) {
        is TextView->view.text.toString().contains(value)
        is ViewGroup->(0 until view.childCount).any {textContains(view.getChildAt(it),value)}
        else->false
    }
    private fun layout(root: View) {repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(412,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(915,View.MeasureSpec.EXACTLY));root.layout(0,0,412,915)}}
    private fun field(activity: MainActivity,name: String)=MainActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.get(activity)
    private fun bird(id: Int=1)=TrackedVehicle(id,Vehicle(Box(.2+id*.1,.2,.3+id*.1,.35),"bird",.85,null),null,0,SpeedState.NEEDS_SCALE)
    private fun apply(activity: MainActivity,animals: List<TrackedVehicle>,air: Map<Int,AirResult>) {
        MainActivity::class.java.getDeclaredMethod("applyAnimals",List::class.java,Map::class.java,Double::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,animals,air,1.0)
    }
    @Test fun animalTabSwitchesGroundAndFlightWithoutChangingTrafficMode() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content);layout(root)
        for(label in listOf("Sklad","Provoz","Příroda","Vozidlo")){val nav=find(root,label)!!;assertTrue(nav.width>=48);assertEquals(View.VISIBLE,nav.visibility)}
        find(root,"Příroda")!!.performClick();layout(root)
        assertTrue((find(root,"Stav měření") as TextView).text.contains("Automaticky hledám"))
        find(root,"Let")!!.performClick();layout(root)
        val stage=root.findViewWithTag<ViewGroup>("camera-stage")
        assertEquals(View.VISIBLE,stage.getChildAt(0).visibility);assertEquals(View.INVISIBLE,stage.getChildAt(1).visibility)
        assertNotNull(find(root,"1× / let"));assertNull(find(root,"Zaměřit AR"))
        find(root,"Provoz")!!.performClick();layout(root)
        assertEquals(View.VISIBLE,stage.getChildAt(1).visibility);assertNotNull(find(root,"Zaměřit AR"))
        controller.stop().destroy()
    }
    @Test fun groundBirdDoesNotGetSpeedUntilTheGroundAssumptionIsExplicit() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
        find(root,"Příroda")!!.performClick();layout(root)
        apply(activity,listOf(bird()),emptyMap())
        val hud=root.findViewWithTag<ViewGroup>("camera-stage").getChildAt(2) as HudView
        assertTrue(hud.targets.single().title.contains("ZVOL LET"));assertFalse(hud.targets.single().title.contains("km/h"))
        assertTrue((find(root,"Stav měření") as TextView).text.contains("vyber způsob"))
        assertNotNull(find(root,"Informace: pták #1"));controller.stop().destroy()
    }
    @Test fun calculatedFlightReachesNativeReadoutWithItsTransverseQualification() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
        find(root,"Příroda")!!.performClick();find(root,"Let")!!.performClick();layout(root)
        val gate=field(activity,"stationaryGate") as StationaryGate
        val now=android.os.SystemClock.elapsedRealtime()/1000.0
        for(i in 0..12){val t=now-1.2+i*.1;gate.observe(true,0.0,t);gate.observe(false,0.0,t)}
        val estimator=AirMotion();val birds=listOf(bird());var results=emptyMap<Int,AirResult>()
        for(i in 0..10){val t=i*.1;results=estimator.update(birds,t,{V3(sin(.05*t),0.0,cos(.05*t))},mapOf(1 to 20.0),true)}
        val hud=root.findViewWithTag<ViewGroup>("camera-stage").getChildAt(2) as HudView;hud.mapping=FrameMapping.IDENTITY
        apply(activity,birds,results);layout(root)
        assertTrue(hud.targets.single().title.contains("≈ 3.6 km/h příčně"));assertTrue(textContains(root,"≈ 3.6 km/h příčně"))
        assertTrue((find(root,"Stav měření") as TextView).text.contains("příčné"))
        val csv=field(activity,"animalRows") as List<*>
        val row=csv.single() as Array<*>;assertEquals("",row[3]);assertEquals("3.600",row[4]);assertEquals("20.000",row[6])
        val bitmap=Bitmap.createBitmap(412,915,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        val file=File("build/ui-previews/priroda-let-test.png");file.parentFile!!.mkdirs();file.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
        controller.stop().destroy()
    }
    @Test fun birdCardShowsCategoryLimitsAndItsDistanceIsNotSharedWithAnotherBird() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
        find(root,"Příroda")!!.performClick();find(root,"Let")!!.performClick()
        apply(activity,listOf(bird(1),bird(2)),mapOf(1 to AirResult(state=AirState.ANGULAR),2 to AirResult(state=AirState.ANGULAR)))
        find(root,"Informace: pták #1")!!.performClick()
        val card=ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(textContains(card.window!!.decorView,"Konkrétní druh, věk a pohlaví neurčeny."))
        find(card.window!!.decorView,"Vzdálenost ptáka #1")!!.performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val range=ShadowAlertDialog.getLatestAlertDialog();val input=find(range.window!!.decorView,"Vzdálenost ptáka v metrech") as EditText
        input.setText("30,5");range.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val ranges=field(activity,"airRanges") as Map<*,*>
        assertEquals(30.5,ranges[1]);assertFalse(ranges.containsKey(2));assertFalse(range.isShowing)
        card.dismiss();controller.stop().destroy()
    }
    @Test fun expiredBirdTrackCannotReceiveANewDistance() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        val activity=controller.get();val root=activity.findViewById<View>(android.R.id.content)
        find(root,"Příroda")!!.performClick();find(root,"Let")!!.performClick();apply(activity,listOf(bird()),emptyMap())
        find(root,"Informace: pták #1")!!.performClick();val card=ShadowAlertDialog.getLatestAlertDialog()
        find(card.window!!.decorView,"Vzdálenost ptáka #1")!!.performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        val range=ShadowAlertDialog.getLatestAlertDialog()
        val input=find(range.window!!.decorView,"Vzdálenost ptáka v metrech") as EditText
        input.setText("20");apply(activity,emptyList(),emptyMap());range.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        assertTrue(range.isShowing);assertTrue(input.error.toString().contains("už není"));assertTrue((field(activity,"airRanges") as Map<*,*>).isEmpty())
        range.dismiss();card.dismiss();controller.stop().destroy()
    }
}
