package cz.rabbithollow.field

import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], qualifiers="w412dp-h915dp-port-mdpi")
class Release061UiTest {
    private fun find(view: View, predicate: (View)->Boolean): View? {
        if(predicate(view))return view
        if(view is ViewGroup)for(i in 0 until view.childCount)find(view.getChildAt(i),predicate)?.let {return it}
        return null
    }
    private fun anyText(root: View, value: String) = find(root) {it is TextView && it.text.contains(value)}

    @Test fun arShowsWhyMeasurementWaitsAndOpensManualFallbackDirectly() {
        val c=Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        try {
            val root=c.get().findViewById<View>(android.R.id.content)
            requireNotNull(find(root){it.contentDescription=="Provoz"}).performClick()
            val status=root.findViewWithTag<TextView>("camera-status")
            assertTrue(status.text.contains("Automaticky hledám měřenou zem"))
            requireNotNull(find(root){it.contentDescription=="Ruční nastavení"}).performClick()
            val popup=ShadowAlertDialog.getLatestAlertDialog()
            assertNotNull(anyText(requireNotNull(popup.window).decorView,"Ruční kalibrace plochy"))
            popup.dismiss()
        } finally {c.stop().destroy()}
    }

    @Test fun productOpensFromScanWithIngredientsZerosAndMissingValuesDistinct() {
        val ean="5901234123457"
        val c=Robolectric.buildActivity(MainActivity::class.java)
        val store=DataStore(c.get())
        store.saveScans(listOf(SavedScan(ean,"EAN-13","2026-12-01T10:00:00Z")))
        store.put("product",ean,JSONObject()
            .put("name","Testovací šunka")
            .put("ingredients","Vepřové maso, sůl")
            .put("ingredients_language","cs")
            .put("nutrition_basis","100 g")
            .put("nutrition",JSONObject().put("protein_g",18.1).put("sugars_g",0)))
        store.close()
        c.create().start().visible()
        try {
            val root=c.get().findViewById<View>(android.R.id.content)
            val optIn=anyText(root,"Rozpoznávat potraviny online po skenu") as CheckBox
            assertFalse(optIn.isChecked)
            requireNotNull(anyText(root,"Testovací šunka")).let {(it.parent as View).performClick()}
            val popup=ShadowAlertDialog.getLatestAlertDialog()
            val dialogRoot=requireNotNull(popup.window).decorView
            assertNotNull(anyText(dialogRoot,"Vepřové maso, sůl"))
            assertNotNull(anyText(dialogRoot,"Bílkoviny: 18,1 g"))
            assertNotNull(anyText(dialogRoot,"z toho cukry: 0 g"))
            assertNotNull(anyText(dialogRoot,"Tuky: Neuvedeno"))
            popup.dismiss()
        } finally {c.stop().destroy()}
    }
}
