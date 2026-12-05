package cz.rabbithollow.field

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.text.InputType
import android.view.MotionEvent
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import cz.rabbithollow.field.core.ThermoLabel
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Workshop workflow for contact labels on equipment, not infrared imaging. */
internal class ThermoLabelDialog(private val activity: Activity, private val pick: () -> Unit) {
    private val refs = mutableListOf<ThermoLabel.Reference>()
    private val decoder = Executors.newSingleThreadExecutor()
    private var request = 0
    private var selection: ThermoLabel.Sample? = null
    private var bitmap: Bitmap? = null
    private var dialog: AlertDialog? = null
    private lateinit var image: ImageView
    private lateinit var status: TextView
    private lateinit var summary: TextView
    private lateinit var nominal: EditText
    private lateinit var add: Button
    private lateinit var read: Button
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()

    fun show() {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        fun label(value: String) = TextView(activity).apply {
            text = value
            setPadding(0, dp(6), 0, dp(6))
            content.addView(this)
        }
        fun action(value: String, onClick: () -> Unit) = Button(activity).apply {
            text = value
            setAllCaps(false)
            setOnClickListener { onClick() }
            content.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        label("Pouze barevný štítek nalepený na kontrolovaném povrchu. Nejde o termovizi ani o bezkontaktní měření. Nepoužívej k rozhodování o bezpečnosti.")
        label("Vyfoť stejný typ štítku při alespoň dvou známých teplotách. Použij stejné rozptýlené světlo, úhel a kameru, bez blesku a filtrů. Vyber vždy jednolitý střed barevného políčka.")
        action("Vybrat fotografii štítku", pick)
        image = ImageView(activity).apply {
            contentDescription = "Fotografie štítku. Klepni na střed barevného políčka."
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = ImageView.GONE
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); true }
                    MotionEvent.ACTION_UP -> {
                        parent.requestDisallowInterceptTouchEvent(false)
                        performClick()
                        sampleAt(event.x, event.y)
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> { parent.requestDisallowInterceptTouchEvent(false); true }
                    else -> true
                }
            }
            setOnClickListener { }
            content.addView(this, LinearLayout.LayoutParams(-1, dp(200)))
        }
        action("Odebrat vzorek uprostřed fotky") {
            if (bitmap == null) status.text = "Nejdřív vyber fotografii."
            else sampleAt(image.width / 2f, image.height / 2f)
        }
        status = label("Nejdřív vyber fotografii.")
        status.accessibilityLiveRegion = TextView.ACCESSIBILITY_LIVE_REGION_POLITE
        summary = label("")
        nominal = EditText(activity).apply {
            hint = "Známá referenční teplota (°C)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setSingleLine()
            content.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        add = action("Přidat referenci") { addReference() }
        read = action("Porovnat s kalibrací") { readLabel() }
        action("Smazat reference") {
            refs.clear()
            status.text = "Reference smazány."
            refresh()
        }
        refresh()
        dialog = AlertDialog.Builder(activity).setTitle("Teplotní štítek · experiment")
            .setView(ScrollView(activity).apply { addView(content) })
            .setNegativeButton("Zavřít", null).create().apply {
                setOnDismissListener {
                    request++
                    decoder.shutdownNow()
                    image.setImageDrawable(null)
                    bitmap = null
                    refs.clear()
                }
                show()
            }
    }

    fun dismiss() { dialog?.dismiss() }

    fun receive(uri: Uri) {
        if (dialog?.isShowing != true) return
        val id = ++request
        selection = null
        bitmap = null
        image.setImageDrawable(null)
        image.visibility = ImageView.GONE
        status.text = "Načítám fotografii…"
        refresh()
        decoder.execute {
            val result = runCatching { decode(activity.contentResolver, uri) }.getOrNull()
            activity.runOnUiThread {
                if (id == request && dialog?.isShowing == true) {
                    bitmap = result
                    image.setImageBitmap(result)
                    image.visibility = if (result == null) ImageView.GONE else ImageView.VISIBLE
                    status.text = if (result == null) "Fotografii se nepodařilo načíst."
                        else "Klepni doprostřed barevného políčka na štítku."
                }
            }
        }
    }

    private fun sampleAt(viewX: Float, viewY: Float) {
        val source = bitmap ?: return
        val drawable = image.drawable as? BitmapDrawable ?: return
        val inverse = android.graphics.Matrix()
        val point = floatArrayOf(viewX, viewY)
        if (!image.imageMatrix.invert(inverse)) return
        inverse.mapPoints(point)
        val x = (point[0] * source.width / drawable.bounds.width().coerceAtLeast(1)).toInt()
        val y = (point[1] * source.height / drawable.bounds.height().coerceAtLeast(1)).toInt()
        selection = if (point[0] >= 0f && point[1] >= 0f && x in 3 until source.width - 3 && y in 3 until source.height - 3) {
            ThermoLabel.sample(IntArray(49).apply { source.getPixels(this, 0, 7, x - 3, y - 3, 7, 7) })
        } else null
        status.text = if (selection == null) "Barva není čitelná. Zkus střed jednolitého políčka, bez stínu a odlesků."
            else "Vzorek barvy připraven. Přidej referenci nebo ho porovnej."
        refresh()
    }

    private fun addReference() {
        val sample = selection ?: return
        val degrees = nominal.text.toString().trim().replace(',', '.').toDoubleOrNull()
        if (degrees == null || !degrees.isFinite()) {
            nominal.error = "Zadej známou teplotu v °C."
            return
        }
        val ref = ThermoLabel.Reference(degrees, sample)
        if (!ThermoLabel.validReferences(refs + ref)) {
            status.text = "Reference má stejnou teplotu, příliš podobnou barvu, nebo je seznam plný."
            return
        }
        refs.add(ref)
        nominal.text.clear()
        selection = null
        status.text = "Reference přidána. Vyber nebo označ další vzorek."
        refresh()
    }

    private fun readLabel() {
        val sample = selection ?: return
        status.text = when (val result = ThermoLabel.read(sample, refs)) {
            is ThermoLabel.Result.Match -> "Orientační shoda s referencí: ${degrees(result.nominalC)} °C. Nejde o naměřenou teplotu."
            is ThermoLabel.Result.Unreadable -> when (result.problem) {
                ThermoLabel.Problem.NEED_REFERENCES -> "Potřebuji dvě různé referenční barvy."
                ThermoLabel.Problem.BAD_REFERENCES -> "Kalibraci nelze použít."
                ThermoLabel.Problem.NO_MATCH -> "Barva nemá shodu. Zkontroluj světlo a typ štítku."
                ThermoLabel.Problem.AMBIGUOUS -> "Barva leží mezi referencemi, teplotu nelze určit."
            }
        }
    }

    private fun refresh() {
        summary.text = if (refs.isEmpty()) "Reference: žádné (minimum 2)."
            else "Reference ${refs.size}/8: " + refs.joinToString { "${degrees(it.nominalC)} °C" }
        add.isEnabled = selection != null && refs.size < 8
        read.isEnabled = selection != null && refs.size >= 2
    }

    private fun degrees(value: Double) = value.toString().removeSuffix(".0").replace('.', ',')

    private fun decode(resolver: ContentResolver, uri: Uri): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        val size = maxOf(options.outWidth, options.outHeight)
        if (size <= 0 || size > 32768) return null
        var sample = 1
        while (size / sample > 1600) sample *= 2
        val pixels = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, pixels) }
    }
}
