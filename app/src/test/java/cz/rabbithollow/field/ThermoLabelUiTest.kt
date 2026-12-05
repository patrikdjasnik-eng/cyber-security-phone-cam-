package cz.rabbithollow.field

import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-port-mdpi")
class ThermoLabelUiTest {
    @Test fun experimentIsInAppMenuAndCannotReportWithoutCalibration() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().visible()
        try {
            val root = controller.get().findViewById<View>(android.R.id.content)
            requireNotNull(find(root) { it.contentDescription == "Více možností" }).performClick()
            val menu = ShadowAlertDialog.getLatestAlertDialog()
            val position = (0 until menu.listView.adapter.count).first {
                menu.listView.adapter.getItem(it) == "Teplotní štítek · experiment"
            }
            menu.listView.performItemClick(null, position, menu.listView.adapter.getItemId(position))
            val tool = ShadowAlertDialog.getLatestAlertDialog()
            assertNotSame(menu, tool)
            val dialogRoot = requireNotNull(tool.window).decorView
            assertNotNull(find(dialogRoot) { it is TextView && it.text.contains("Nejde o termovizi") })
            assertTrue(button(dialogRoot, "Vybrat fotografii štítku").isEnabled)
            assertFalse(button(dialogRoot, "Přidat referenci").isEnabled)
            assertFalse(button(dialogRoot, "Porovnat s kalibrací").isEnabled)
            tool.dismiss()
        } finally {
            controller.stop().destroy()
        }
    }

    private fun button(root: View, caption: String): Button =
        requireNotNull(find(root) { it is Button && it.text == caption }) as Button

    private fun find(view: View, match: (View) -> Boolean): View? {
        if (match(view)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) find(view.getChildAt(i), match)?.let { return it }
        }
        return null
    }
}
