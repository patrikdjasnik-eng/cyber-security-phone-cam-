package cz.rabbithollow.field

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import cz.rabbithollow.field.core.*
import org.json.JSONObject
import java.time.Instant
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.*

/** Nativní pracovní rozhraní. Kamera, databáze a výpočty zůstávají v telefonu. */
class MainActivity: ComponentActivity(),SensorEventListener {
    private enum class Tool { SPEED, SCAN, VEHICLE }
    @Volatile private var tool=Tool.SCAN
    @Volatile private var moving=false
    @Volatile private var paused=false
    @Volatile private var active=false
    @Volatile private var calibration: RoadCalibration?=null
    private val epoch=AtomicInteger(0)
    private val inferenceBusy=AtomicBoolean(false)
    private val inference=Executors.newSingleThreadExecutor()
    private val network=Executors.newSingleThreadExecutor()
    private val persistence=Executors.newSingleThreadExecutor()
    private val tracker=VehicleTracker()
    private lateinit var store: DataStore
    private lateinit var vision: OnDeviceVision
    private lateinit var feed: CameraFeed
    private lateinit var ar: MovingCamera
    private lateinit var hud: HudView
    private lateinit var gl: android.opengl.GLSurfaceView
    private lateinit var inspector: LinearLayout
    private lateinit var rows: LinearLayout
    private lateinit var status: TextView
    private lateinit var metric: TextView
    private lateinit var subtitle: TextView
    private lateinit var cameraTitle: TextView
    private lateinit var controls: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var vehicleMain: LinearLayout
    private lateinit var vehicleScroll: ScrollView
    private val navs=mutableMapOf<Tool,TextView>()
    private val scans=linkedMapOf<String,SavedScan>()
    private val speedRows=mutableListOf<Array<String>>()
    private val lastSpeedSaved=mutableMapOf<Int,Double>()
    private var lastScheduled=0L
    private var calibrating=false
    private var calibrationWidth=3.5
    private var calibrationLength=20.0
    private var draftPoints=mutableListOf<V2>()
    private var token=""
    private var vehicleIdentifier: EditText?=null
    private var vehicleResult: TextView?=null
    private var lookupBusy=false
    private var permissionRequested=false
    private var pendingCsv=""
    private val bg=Color.rgb(243,242,239)
    private val ink=Color.rgb(27,30,37)
    private val muted=Color.rgb(113,116,124)
    private val purple=Color.rgb(112,67,191)
    private val line=Color.rgb(222,221,218)
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> renderTool();if(allowed)startCamera() else setStatus("Pro tento nástroj je potřeba povolit zadní kameru.") }
    private val export=registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if(uri!=null)try { contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter(Charsets.UTF_8).use { it.write("\uFEFF");it.write(pendingCsv) };setStatus("CSV export byl uložen.") }
        catch(_:Exception){setStatus("Export se nepodařilo uložit. Zkus jiné umístění.")}
        pendingCsv=""
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor=bg;window.navigationBarColor=ink
        store=DataStore(this);vision=OnDeviceVision(this)
        store.scans().forEach { scans[key(it.raw,it.format)]=it }
        buildUi()
        feed=CameraFeed(this,{ bitmap,time->accept(bitmap,time,null) },{ message->setStatus(message) })
        ar=MovingCamera(this,gl,{ frame ->accept(frame.bitmap,frame.time,frame.projector) },{ message->setStatus(message) },{
            epoch.incrementAndGet();tracker.reset();runOnUiThread { hud.targets=emptyList();clearSpeedReadout();hud.postInvalidate() }
        })
        hud.onPoint={ p ->
            if(tool==Tool.SPEED && moving)ar.selectPlane(p)
            else if(calibrating && draftPoints.size<4) {
                draftPoints.add(p);hud.corners=draftPoints.toList();hud.invalidate()
                if(draftPoints.size==4)finishCalibration() else setStatus("Kalibrace: bod ${draftPoints.size+1}/4 po obvodu obdélníku")
            }
        }
        renderTool()
    }
    override fun onResume() {
        super.onResume();active=true
        getSystemService(SensorManager::class.java).let { sm ->
            listOf(Sensor.TYPE_GYROSCOPE,Sensor.TYPE_LINEAR_ACCELERATION).forEach { type -> sm.getDefaultSensor(type)?.let { sm.registerListener(this,it,SensorManager.SENSOR_DELAY_UI) } }
        }
        if(::feed.isInitialized)startCamera()
    }
    override fun onPause() {
        active=false;epoch.incrementAndGet()
        if(::feed.isInitialized)feed.stop()
        if(::ar.isInitialized)ar.stop()
        invalidateCalibration()
        getSystemService(SensorManager::class.java).unregisterListener(this)
        super.onPause()
    }
    override fun onDestroy() {
        feed.close();ar.close();inference.execute { vision.close() };inference.shutdown();network.shutdown();persistence.shutdown()
        token="";super.onDestroy()
    }
    private fun dp(value: Int)=(value*resources.displayMetrics.density).roundToInt()
    private fun shape(color: Int,radius: Int=8,stroke: Boolean=false)=GradientDrawable().apply { setColor(color);cornerRadius=dp(radius).toFloat();if(stroke)setStroke(dp(1),line) }
    private fun text(value: String,size: Float=14f,color: Int=ink,bold: Boolean=false)=TextView(this).apply {
        text=value;textSize=size;setTextColor(color);typeface=Typeface.create(if(bold)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
        includeFontPadding=false
    }
    private fun mono(value: String,size: Float=13f,color: Int=ink)=text(value,size,color).apply { typeface=Typeface.create("monospace",Typeface.NORMAL) }
    private fun button(label: String,accent: Boolean=false,action: ()->Unit)=text(label,12f,if(accent)Color.WHITE else ink,true).apply {
        gravity=Gravity.CENTER;minHeight=dp(44);setPadding(dp(13),dp(10),dp(13),dp(10))
        background=shape(if(accent)purple else Color.WHITE,7,!accent)
        isClickable=true;isFocusable=true;contentDescription=label
        setOnClickListener { action() }
    }
    private fun stack()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
    private fun addGap(parent: LinearLayout,height: Int=12) { parent.addView(View(this),LinearLayout.LayoutParams(1,dp(height))) }
    private fun section(parent: LinearLayout,label: String) { parent.addView(text(label.uppercase(Locale.ROOT),10f,muted,true).apply { letterSpacing=.12f });addGap(parent,10) }
    private fun buildUi() {
        val root=stack().apply { setBackgroundColor(bg) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v,insets ->
            val bars=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);insets
        }
        val top=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL;setPadding(dp(18),0,dp(18),0)}
        top.addView(text("RH",19f,purple,true).apply { setPadding(0,0,dp(12),0) })
        top.addView(text("FIELD",17f,ink,true).apply { letterSpacing=.14f })
        top.addView(text("  /  RabbitHollow",12f,muted),LinearLayout.LayoutParams(0,-2,1f))
        top.addView(mono("MÍSTNÍ ZPRACOVÁNÍ",9f,muted))
        root.addView(top,LinearLayout.LayoutParams(-1,dp(50)))
        val divider=View(this).apply {setBackgroundColor(line)};root.addView(divider,LinearLayout.LayoutParams(-1,dp(1)))
        val body=LinearLayout(this)
        val rail=stack().apply { setPadding(dp(8),dp(18),dp(8),dp(8));setBackgroundColor(Color.rgb(250,249,247)) }
        listOf(Tool.SPEED to "01\nPROVOZ",Tool.SCAN to "02\nSKLAD",Tool.VEHICLE to "03\nVOZIDLO").forEach { (item,label) ->
            val nav=text(label,11f,muted,true).apply {
                gravity=Gravity.CENTER;setLineSpacing(dp(7).toFloat(),1f);setPadding(dp(3),dp(12),dp(3),dp(12));minHeight=dp(70)
                contentDescription=when(item){Tool.SPEED->"Měření rychlosti";Tool.SCAN->"Skladový multiskener";Tool.VEHICLE->"Prověření vozidla"}
                isClickable=true;isFocusable=true;setOnClickListener { switchTool(item) }
            }
            navs[item]=nav;rail.addView(nav,LinearLayout.LayoutParams(-1,dp(76)).apply {bottomMargin=dp(8)})
        }
        rail.addView(View(this),LinearLayout.LayoutParams(1,0,1f));rail.addView(mono("v0.1",10f,muted).apply {gravity=Gravity.CENTER})
        body.addView(rail,LinearLayout.LayoutParams(dp(82),-1))
        content=LinearLayout(this).apply {setPadding(dp(14),dp(12),dp(14),dp(12))}
        val cameraPane=stack()
        val cameraHeader=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL;setPadding(dp(4),0,dp(4),0)}
        cameraTitle=text("MULTISKENER",12f,ink,true)
        cameraHeader.addView(cameraTitle,LinearLayout.LayoutParams(0,-2,1f));cameraHeader.addView(mono("ZADNÍ KAMERA",9f,muted))
        cameraPane.addView(cameraHeader,LinearLayout.LayoutParams(-1,dp(29)))
        val preview=FrameLayout(this).apply {setBackgroundColor(ink);clipToOutline=true;background=shape(ink,10)}
        gl=android.opengl.GLSurfaceView(this);preview.addView(gl,FrameLayout.LayoutParams(-1,-1))
        hud=HudView(this);preview.addView(hud,FrameLayout.LayoutParams(-1,-1))
        vehicleMain=stack().apply {setPadding(dp(24),dp(20),dp(24),dp(20));setBackgroundColor(Color.WHITE)}
        vehicleScroll=ScrollView(this).apply {addView(vehicleMain);visibility=View.GONE;setBackgroundColor(Color.WHITE)}
        preview.addView(vehicleScroll,FrameLayout.LayoutParams(-1,-1))
        cameraPane.addView(preview,LinearLayout.LayoutParams(-1,0,1f))
        status=text("Připravuji kameru…",11f,muted).apply { maxLines=2;setPadding(dp(2),dp(7),dp(2),0) }
        cameraPane.addView(status,LinearLayout.LayoutParams(-1,dp(38)))
        controls=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL}
        cameraPane.addView(controls,LinearLayout.LayoutParams(-1,dp(48)))
        content.addView(cameraPane,LinearLayout.LayoutParams(0,-1,1f))
        val scroll=ScrollView(this).apply { isFillViewport=true;clipToPadding=false }
        inspector=stack().apply { setPadding(dp(18),dp(6),0,dp(12)) }
        scroll.addView(inspector)
        val panelWidth=(resources.configuration.screenWidthDp*.31).toInt().coerceIn(230,320)
        content.addView(scroll,LinearLayout.LayoutParams(dp(panelWidth),-1))
        body.addView(content,LinearLayout.LayoutParams(0,-1,1f));root.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }
    private fun switchTool(next: Tool) {
        if(tool==next)return
        epoch.incrementAndGet();feed.stop();ar.stop();tool=next;paused=false
        hud.bitmap=null;hud.targets=emptyList();invalidateCalibration();renderTool();startCamera()
    }
    private fun renderTool() {
        navs.forEach { (item,v)->v.setTextColor(if(item==tool)purple else muted);v.background=shape(if(item==tool)Color.rgb(235,227,248) else Color.TRANSPARENT,8) }
        inspector.removeAllViews();controls.removeAllViews();hud.arMode=false
        vehicleScroll.visibility=if(tool==Tool.VEHICLE)View.VISIBLE else View.GONE
        gl.visibility=if(tool==Tool.SPEED && moving)View.VISIBLE else View.INVISIBLE
        cameraTitle.text=when(tool){Tool.SCAN->"MULTISKENER / CELÝ ZÁBĚR";Tool.SPEED->if(moving)"PROVOZ / POHYB · EXPERIMENTÁLNÍ" else "PROVOZ / STANOVIŠTĚ";Tool.VEHICLE->"VOZIDLO / DATOVÉ ZDROJE"}
        inspector.addView(text(when(tool){Tool.SCAN->"Skladový přehled";Tool.SPEED->"Dopravní přehled";Tool.VEHICLE->"Prověření vozidla"},21f,ink,true));addGap(inspector,5)
        inspector.addView(text(when(tool){Tool.SCAN->"Více štítků. Jeden záběr.";Tool.SPEED->"Každé vozidlo má vlastní stopu.";Tool.VEHICLE->"VIN nebo registrační značka."},12f,muted));addGap(inspector,20)
        metric=mono(if(tool==Tool.SCAN)"${scans.size}" else "—",38f)
        subtitle=text(if(tool==Tool.SCAN)"unikátních kódů v evidenci" else "sledovaných vozidel",11f,muted)
        if(tool!=Tool.VEHICLE){inspector.addView(metric);addGap(inspector,4);inspector.addView(subtitle);addGap(inspector,18)}
        rows=stack()
        when(tool) {
            Tool.SCAN -> {
                section(inspector,"Poslední skeny · klepni pro detail");inspector.addView(rows);renderScanRows()
                addGap(inspector,14)
                inspector.addView(button("Evidence tiskáren") { printerForm() });addGap(inspector,8)
                inspector.addView(button("Vyprázdnit evidenci") { confirmClearScans() })
                inspector.addView(text("Počet kódů není počet fyzických kusů se stejným EAN.",10f,muted).apply {setPadding(0,dp(12),0,0)})
            }
            Tool.SPEED -> {
                section(inspector,"Způsob měření")
                val modes=LinearLayout(this)
                modes.addView(button("Pevná",!moving) { changeMotion(false) },LinearLayout.LayoutParams(0,dp(44),1f).apply {rightMargin=dp(6)})
                modes.addView(button("Pohyb",moving) { changeMotion(true) },LinearLayout.LayoutParams(0,dp(44),1f))
                inspector.addView(modes);addGap(inspector,12)
                inspector.addView(text(if(moving)"Vyber rovinu vozovky klepnutím do obrazu. AR sledování kompenzuje pohyb kamery. Výsledek vyžaduje ověření proti referenci." else "Telefon upevni. Vyber čtyři rohy známého obdélníku na rovné vozovce a zadej jeho skutečné rozměry.",12f,muted))
                addGap(inspector,12);section(inspector,"Aktivní stopy");inspector.addView(rows)
                inspector.addView(text("Orientační měření · metrologicky neověřeno",10f,muted).apply {setPadding(0,dp(12),0,0)})
            }
            Tool.VEHICLE -> renderVehiclePanel()
        }
        if(tool!=Tool.VEHICLE) {
            if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)controls.addView(button("Povolit kameru",true) {permissionRequested=false;startCamera()},LinearLayout.LayoutParams(-2,dp(44)).apply {rightMargin=dp(6)})
            controls.addView(button(if(paused)"Pokračovat" else "Pauza") { paused=!paused;epoch.incrementAndGet();tracker.reset();hud.targets=emptyList();renderTool() },LinearLayout.LayoutParams(-2,dp(44)).apply {rightMargin=dp(6)})
            if(tool==Tool.SPEED && !moving)controls.addView(button("Kalibrace",true) { calibrationDialog() },LinearLayout.LayoutParams(-2,dp(44)).apply {rightMargin=dp(6)})
            controls.addView(button("CSV") { exportCsv() },LinearLayout.LayoutParams(-2,dp(44)).apply {rightMargin=dp(6)})
            if(!moving || tool==Tool.SCAN) {
                controls.addView(button("−") { changeZoom(0f) },LinearLayout.LayoutParams(dp(44),dp(44)))
                val zoom=SeekBar(this).apply {
                    max=100;progress=0;contentDescription="Přiblížení zadní kamery"
                    setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(view: SeekBar?,value: Int,fromUser: Boolean) { if(fromUser)changeZoom(value/100f) }
                        override fun onStartTrackingTouch(view: SeekBar?)=Unit
                        override fun onStopTrackingTouch(view: SeekBar?)=Unit
                    })
                }
                controls.addView(zoom,LinearLayout.LayoutParams(0,dp(44),1f))
                controls.addView(button("Objektiv") { invalidateCalibration();epoch.incrementAndGet();feed.nextLens() },LinearLayout.LayoutParams(-2,dp(44)).apply {rightMargin=dp(6)})
                if(tool==Tool.SCAN)controls.addView(button("Světlo") {feed.toggleTorch()},LinearLayout.LayoutParams(-2,dp(44)))
            }
        }
    }
    private fun changeMotion(value: Boolean) {
        if(moving==value)return
        epoch.incrementAndGet();feed.stop();ar.stop();moving=value;hud.targets=emptyList();hud.bitmap=null;invalidateCalibration();renderTool();startCamera()
    }
    private fun startCamera() {
        if(!active || tool==Tool.VEHICLE)return
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {if(!permissionRequested){permissionRequested=true;permissions.launch(Manifest.permission.CAMERA)};return}
        if(tool==Tool.SPEED && moving)ar.start() else feed.start()
    }
    private fun changeZoom(fraction: Float) { invalidateCalibration();epoch.incrementAndGet();feed.zoom(fraction);setStatus("Změna přiblížení · kalibraci vozovky proveď znovu") }
    private fun accept(bitmap: android.graphics.Bitmap,time: Double,projector: ((V2)->V2?)?) {
        if(!active || tool==Tool.VEHICLE)return
        hud.bitmap=bitmap;hud.postInvalidateOnAnimation()
        val now=SystemClock.elapsedRealtime()
        if(paused || calibrating || now-lastScheduled<100 || !inferenceBusy.compareAndSet(false,true))return
        lastScheduled=now;val version=epoch.get();val currentTool=tool;val isMoving=moving
        inference.execute {
            try {
                if(currentTool==Tool.SCAN) {
                    val codes=vision.codes(bitmap)
                    runOnUiThread { if(version==epoch.get() && active)applyCodes(codes) }
                } else {
                    val detections=vision.vehicles(bitmap)
                    if(version!=epoch.get())return@execute
                    val mapping=if(isMoving)projector else calibration?.let { c -> { p: V2 -> c.project(p) } }
                    val vehicles=detections.map { it.copy(ground=mapping?.invoke(it.box.foot)) }
                    val tracked=tracker.update(vehicles,time)
                    runOnUiThread { if(version==epoch.get() && active)applyVehicles(tracked,time) }
                }
            } catch(_:Exception) { if(version==epoch.get())setStatus(if(currentTool==Tool.SCAN)"Čtení štítků selhalo. Zkus lepší světlo nebo aplikaci obnovit." else "Detektor vozidel není dostupný. Model musí být součástí APK.") }
            finally { inferenceBusy.set(false) }
        }
    }
    private fun key(raw: String,format: String)="$format\u0000$raw"
    private fun applyCodes(codes: List<CodeHit>) {
        var changed=false
        val newRecords=mutableListOf<SavedScan>()
        hud.targets=codes.map { code ->
            val raw=code.value?.takeIf { it.isNotBlank() && it.length<=4096 }
            if(raw!=null && key(raw,code.format) !in scans && scans.size<5000) {
                val scan=SavedScan(raw,code.format,Instant.now().toString());scans[key(raw,code.format)]=scan;newRecords.add(scan);changed=true
            }
            HudTarget(code.box,if(raw==null)"${code.format} / NEPŘEČTENO" else code.format,raw?.replace('\u001d','|')?.take(36) ?: "Přibliž štítek nebo uprav světlo")
        }
        hud.targetTime=SystemClock.elapsedRealtime();hud.invalidate()
        metric.text="${scans.size}";subtitle.text="unikátních kódů · ${codes.count { it.value!=null }} v záběru"
        if(changed) { persistence.execute {try {store.saveScans(newRecords)} catch(_:Exception){setStatus("Skeny jsou v paměti, ale nejdou uložit. Exportuj CSV a zkontroluj volné místo.")}};renderScanRows();hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
        setStatus(if(scans.size>=5000)"Evidence je plná (5 000). Exportuj ji a založ novou." else "Celý záběr · ${codes.size} označených štítků · offline čtení")
    }
    private fun renderScanRows() {
        rows.removeAllViews()
        if(scans.isEmpty())rows.addView(text("Zamiř na několik štítků.\nVýsledky se uloží do telefonu.",12f,muted))
        scans.values.toList().takeLast(10).reversed().forEach { scan ->
            val row=stack().apply {setPadding(dp(11),dp(10),dp(11),dp(10));background=shape(Color.WHITE,7,true);isClickable=true;isFocusable=true;setOnClickListener {showLabel(scan)}}
            row.addView(text(scan.format,9f,purple,true));addGap(row,5);row.addView(mono(scan.raw.replace('\u001d','|').take(50),12f))
            rows.addView(row,LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(7)})
        }
    }
    private fun applyVehicles(vehicles: List<TrackedVehicle>,time: Double) {
        hud.targets=vehicles.map { t -> HudTarget(t.vehicle.box,"#${t.id}  ${t.speedKmh?.let { "%.0f km/h".format(Locale.ROOT,it) } ?: "ČEKÁM"}","${vehicleName(t.vehicle.label)} · ${(t.vehicle.confidence*100).roundToInt()} % detekce") }
        hud.targetTime=SystemClock.elapsedRealtime();hud.invalidate();metric.text="${vehicles.size}"
        subtitle.text="${vehicles.count { it.speedKmh!=null }} s odhadem rychlosti"
        rows.removeAllViews()
        vehicles.take(8).forEach { t ->
            rows.addView(mono("#${t.id.toString().padEnd(3)} ${t.speedKmh?.let { "%5.1f km/h".format(Locale.ROOT,it) } ?: "  — km/h"}",15f).apply {setPadding(0,dp(6),0,dp(6))})
            if(t.speedKmh!=null && time-(lastSpeedSaved[t.id] ?: Double.NEGATIVE_INFINITY)>=1 && speedRows.size<5000) {
                lastSpeedSaved[t.id]=time
                speedRows.add(arrayOf(Instant.now().toString(),t.id.toString(),t.vehicle.label,"%.2f".format(Locale.ROOT,t.speedKmh),if(moving)"pohyb_experimentalni" else "pevna_kamera",t.samples.toString()))
            }
        }
        if(!moving)setStatus(if(calibration==null)"Pro rychlost v km/h je potřeba kalibrace. Detekce vozidel běží." else "Kalibrace aktivní · rychlost jen uvnitř označené plochy")
    }
    private fun vehicleName(value: String)=when(value){"car"->"osobní";"truck"->"nákladní";"bus"->"autobus";"motorcycle"->"motocykl";else->"vozidlo"}
    private fun clearSpeedReadout() {if(tool==Tool.SPEED && ::rows.isInitialized){rows.removeAllViews();metric.text="—";subtitle.text="čekám na nové platné měření"}}
    private fun invalidateCalibration() { calibration=null;calibrating=false;draftPoints.clear();tracker.reset();lastSpeedSaved.clear();clearSpeedReadout();if(::hud.isInitialized){hud.corners=emptyList();hud.targets=emptyList();hud.postInvalidate()} }
    private fun calibrationDialog() {
        val form=stack().apply {setPadding(dp(22),dp(8),dp(22),0)}
        form.addView(text("Na vozovce vyber obdélník se známými rozměry. Body: levý bližší, pravý bližší, pravý vzdálenější, levý vzdálenější. Po zadání už telefonem nehýbej.",13f,muted))
        val width=input("Šířka v metrech",calibrationWidth.toString(),true);val length=input("Délka v metrech",calibrationLength.toString(),true)
        form.addView(width);form.addView(length)
        val dialog=AlertDialog.Builder(this).setTitle("Kalibrace vozovky").setView(form).setNegativeButton("Zrušit",null).setPositiveButton("Vybrat 4 body",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val w=width.text.toString().replace(',','.').toDoubleOrNull();val l=length.text.toString().replace(',','.').toDoubleOrNull()
            if(w==null || l==null || !w.isFinite() || !l.isFinite() || w !in .5..100.0 || l !in 1.0..200.0) {width.error="Šířka 0,5–100 m; délka 1–200 m";return@setOnClickListener}
            invalidateCalibration();epoch.incrementAndGet();calibrationWidth=w;calibrationLength=l;calibrating=true;setStatus("Kalibrace: vyber bližší levý roh (1/4)");dialog.dismiss()
        } };dialog.show()
    }
    private fun finishCalibration() {
        try {calibration=RoadCalibration(draftPoints.toList(),calibrationWidth,calibrationLength);calibrating=false;tracker.reset();setStatus("Kalibrace uložena · telefon musí zůstat pevný")}
        catch(e: IllegalArgumentException){invalidateCalibration();setStatus(e.message ?: "Neplatná kalibrace. Zkus ji znovu.")}
    }
    override fun onSensorChanged(event: SensorEvent) {
        if(tool!=Tool.SPEED || moving || calibration==null)return
        val magnitude=sqrt(event.values.take(3).sumOf { it.toDouble()*it })
        if((event.sensor.type==Sensor.TYPE_GYROSCOPE && magnitude>.12) || (event.sensor.type==Sensor.TYPE_LINEAR_ACCELERATION && magnitude>1.2)) {
            epoch.incrementAndGet();invalidateCalibration();setStatus("Telefon se pohnul. Proveď novou kalibraci vozovky.")
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?,accuracy: Int)=Unit
    private fun setStatus(message: String) { runOnUiThread { if(::status.isInitialized && status.text.toString()!=message)status.text=message } }
    private fun input(hint: String,value: String="",decimal: Boolean=false)=EditText(this).apply {
        this.hint=hint;setText(value);textSize=14f;setTextColor(ink);setHintTextColor(muted);setSingleLine()
        inputType=if(decimal)InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_TEXT
        minHeight=dp(48)
    }
    private fun formDialog(title: String,form: LinearLayout,positive: String="Uložit",save: ()->Boolean) {
        val scroll=ScrollView(this).apply {addView(form)}
        val dialog=AlertDialog.Builder(this).setTitle(title).setView(scroll).setNegativeButton("Zavřít",null).setPositiveButton(positive,null).create()
        dialog.setOnShowListener {dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {if(save())dialog.dismiss()}};dialog.show()
    }
    private fun confirmClearScans() { AlertDialog.Builder(this).setTitle("Vyprázdnit evidenci skenů?").setMessage("Nejdřív můžeš uložit CSV. Katalog zboží a tiskáren zůstane zachovaný.")
        .setNegativeButton("Zrušit",null).setPositiveButton("Vyprázdnit") {_,_->paused=true;epoch.incrementAndGet();persistence.execute {store.clearScans()};scans.clear();hud.targets=emptyList();renderTool()}.show() }
    private fun exportCsv() {
        pendingCsv=if(tool==Tool.SCAN)buildString {
            appendLine(Labels.csv("format","hodnota","prvni_sken_utc"));scans.values.forEach {appendLine(Labels.csv(it.format,it.raw,it.firstSeen))}
        } else buildString {appendLine(Labels.csv("cas_utc","stopa_id","trida","odhad_kmh","rezim","pocet_vzorku"));speedRows.forEach {appendLine(Labels.csv(*it))}}
        export.launch("RabbitHollow-${if(tool==Tool.SCAN)"skeny" else "rychlost"}-${System.currentTimeMillis()}.csv")
    }
    private fun infoRow(parent: LinearLayout,label: String,value: String?) {
        parent.addView(text(label,10f,muted,true).apply {setPadding(0,dp(10),0,dp(4))})
        parent.addView(text(value?.takeIf { it.isNotBlank() && it!="null" } ?: "Nezjištěno",14f,ink).apply {setTextIsSelectable(true)})
    }
    private fun detailForm()=stack().apply {setPadding(dp(22),0,dp(22),dp(18))}
    private fun showLabel(scan: SavedScan) {
        val parsed=Labels.parse(scan.raw)
        val gtin=Labels.gtinFromScan(scan.raw,scan.format)
        val form=detailForm();infoRow(form,"PŘEČTENÝ KÓD / ${scan.format}",scan.raw.replace('\u001d','|'))
        parsed.fields.forEach {infoRow(form,"AI ${it.ai} · ${it.title}",it.value)}
        parsed.issues.forEach {infoRow(form,"UPOZORNĚNÍ NA OBSAH",it)}
        if(!parsed.gs1 && scan.format=="CODE 128")form.addView(button("Rozebrat jako GS1") { showLabel(scan.copy(raw="]C1${scan.raw}")) })
        val printer=runCatching { JSONObject(scan.raw).takeIf { it.optString("schema")=="rabbithollow.label.v1" }?.optString("printerId") }.getOrNull()
        if(!printer.isNullOrBlank()) {
            val data=store.get("printer",printer)
            infoRow(form,"ID TISKÁRNY Z ETIKETY",printer)
            infoRow(form,"VÝROBCE / MODEL",data?.let { "${it.optString("maker")} / ${it.optString("model")}" })
            infoRow(form,"ROK VÝROBY TISKÁRNY",data?.optString("year"));infoRow(form,"ZDROJ EVIDENCE TISKÁRNY",data?.optString("source"))
        } else infoRow(form,"TISKÁRNA ETIKETY","Nelze určit: kód neobsahuje odkaz do evidence tiskáren.")
        val productCode=gtin ?: runCatching { JSONObject(scan.raw).takeIf {it.optString("schema")=="rabbithollow.label.v1"}?.optString("productCode") }.getOrNull()?.takeIf {it.isNotBlank()}
        val catalogKey=productCode ?: scan.raw
        addGap(form,12)
        form.addView(button("Karta zboží",true) {productCard(catalogKey)})
        if(Labels.normalizeVin(scan.raw)!=null) {addGap(form,8);form.addView(button("Prověřit VIN") {switchTool(Tool.VEHICLE);vehicleIdentifier?.setText(scan.raw)})}
        AlertDialog.Builder(this).setTitle("Detail etikety").setView(ScrollView(this).apply {addView(form)}).setPositiveButton("Zavřít",null).show()
    }
    private fun productCard(code: String) {
        val form=detailForm();val local=store.get("catalog",code);val public=store.get("product",code);val prices=store.get("prices",code)
        infoRow(form,"KÓD ZBOŽÍ",code)
        listOf("name" to "NÁZEV","brand" to "ZNAČKA","manufacturer" to "VÝROBCE","supplier" to "DODAVATEL","distribution" to "DISTRIBUCE").forEach { (key,title)->
            infoRow(form,title,local?.optString(key)?.takeIf { it.isNotBlank() } ?: public?.optString(key))
        }
        infoRow(form,"MÍSTO VÝROBY UVEDENÉ V KATALOGU",public?.optString("manufacturing_places"))
        infoRow(form,"ZDROJ FIREMNÍCH ÚDAJŮ",local?.optString("source"));infoRow(form,"ZDROJ VEŘEJNÝCH ÚDAJŮ",public?.optString("source"))
        infoRow(form,"VEŘEJNÁ DATA NAČTENA",public?.optString("cached_at"))
        val p=prices?.optJSONArray("observations")
        if(p==null || p.length()==0)infoRow(form,"CENOVÁ POZOROVÁNÍ","Žádná uložená cena. Cenu neodhadujeme.") else {
            infoRow(form,"CENY / OPEN PRICES","Jednotlivá hlášení, nikoli úplná tržní cena.")
            for(i in 0 until p.length()) {
                val item=p.getJSONObject(i)
                infoRow(form,"${item.optString("date")} · ${item.optString("location")}","${item.opt("price")} ${item.optString("currency")} / ${item.optString("per")}\n${item.optString("source")}")
            }
            infoRow(form,"CENY NAČTENY",prices.optString("cached_at"))
        }
        addGap(form,14);form.addView(button("Upravit místní katalog") {catalogForm(code)})
        addGap(form,8)
        val note=text("Veřejné katalogy pokrývají hlavně potraviny. Chybějící údaje zůstanou prázdné.",11f,muted)
        val online=button("Dohledat online",true) {
            if(lookupBusy){note.text="Jiný dotaz právě běží.";return@button}
            if(code.length !in setOf(8,12,13,14) || !Labels.validCheckDigit(code)){note.text="Pro online katalog je potřeba platný GTIN/EAN; SSCC palety není kód zboží.";return@button}
            lookupBusy=true;note.text="Načítám Open Food Facts a cenová pozorování…"
            network.execute {
                val messages=mutableListOf<String>()
                try {val data=RemoteData.product(code);if(data==null)messages.add("Výrobek nebyl v katalogu nalezen.") else {store.put("product",code,data);messages.add("Veřejná karta zboží uložena.")}}
                catch(_:Exception){messages.add("Katalog nelze načíst. Uložená data zůstala zachována.")}
                try {val data=RemoteData.prices(code);store.put("prices",code,data);messages.add("Cenová hlášení: ${data.getJSONArray("observations").length()}.")}
                catch(_:Exception){messages.add("Cenový zdroj není dostupný. Uložené ceny zůstaly zachovány.")}
                runOnUiThread {lookupBusy=false;note.text=messages.joinToString("\n")+"\nPro nové údaje kartu znovu otevři."}
            }
        }
        form.addView(online);addGap(form,8);form.addView(note)
        infoRow(form,"DATA A LICENCE","Open Food Facts / Open Prices · ODbL · komunitní data")
        AlertDialog.Builder(this).setTitle("Karta zboží").setView(ScrollView(this).apply {addView(form)}).setPositiveButton("Zavřít",null).show()
    }
    private fun catalogForm(code: String) {
        val form=detailForm();val current=store.get("catalog",code)
        val inputs=listOf("name" to "Název zboží","brand" to "Značka","manufacturer" to "Výrobce","supplier" to "Dodavatel","distribution" to "Distribuce / skladová cesta","source" to "Zdroj údajů (např. WMS)").associate { (key,title)->key to input(title,current?.optString(key).orEmpty()).also {form.addView(it)} }
        formDialog("Místní katalog",form) {
            if(inputs.getValue("name").text.isBlank() || inputs.getValue("source").text.isBlank()){inputs.getValue("source").error="Vyplň název a zdroj údajů.";false}
            else {val body=JSONObject();inputs.forEach { (k,v)->body.put(k,v.text.toString().trim().take(500)) };store.put("catalog",code,body);setStatus("Karta zboží uložena do telefonu.");true}
        }
    }
    private fun printerForm() {
        val form=detailForm()
        form.addView(text("Kód musí obsahovat vlastní JSON: schema=rabbithollow.label.v1 a printerId. Rok výroby se nezaměňuje s datem tisku nebo výroby zboží. Uložením aktualizuješ záznam stejného ID.",12f,muted))
        val id=input("ID tiskárny");val maker=input("Výrobce");val model=input("Označení modelu");val year=input("Rok výroby");val source=input("Zdroj (štítek tiskárny, evidence…)")
        listOf(id,maker,model,year,source).forEach {form.addView(it)}
        formDialog("Evidence tiskárny",form) {
            val y=year.text.toString().toIntOrNull()
            if(id.text.isBlank() || maker.text.isBlank() || model.text.isBlank() || y==null || y !in 1970..java.time.Year.now().value || source.text.isBlank()) {source.error="Vyplň ID, výrobce, model, platný rok a zdroj.";false}
            else {store.put("printer",id.text.toString().trim(),JSONObject().put("maker",maker.text.toString()).put("model",model.text.toString()).put("year",y).put("source",source.text.toString()));true}
        }
    }
    private fun renderVehiclePanel() {
        val preferences=getSharedPreferences("connections",MODE_PRIVATE)
        val endpoint=preferences.getString("vehicle_endpoint","").orEmpty()
        infoRow(inspector,"PŘIPOJENÍ",if(endpoint.isBlank())"Konektor není připojen" else endpoint)
        vehicleIdentifier=input("VIN / SPZ").also {inspector.addView(it)}
        val reason=input("Účel / číslo případu");inspector.addView(reason);addGap(inspector,10)
        val note=text("Uložené výsledky jsou dostupné offline. Nový dotaz vyžaduje připojený zdroj.",11f,muted)
        inspector.addView(button("Prověřit vozidlo",true) {
            val identifier=vehicleIdentifier!!.text.toString().trim().uppercase(Locale.ROOT)
            val cacheKey="$endpoint\n$identifier"
            val cached=store.get("vehicle",cacheKey)
            if(endpoint.isBlank() || token.isBlank()) {vehicleResult?.text=if(cached!=null)vehicleText(cached) else "Žádný uložený záznam. Připoj schválené API v nastavení konektoru.";return@button}
            if(lookupBusy){note.text="Jiný dotaz právě běží.";return@button}
            val purpose=reason.text.toString();val currentToken=token;val version=epoch.get()
            lookupBusy=true;note.text="Načítám údaje vozidla…"
            network.execute {
                try {val result=RemoteData.vehicle(endpoint,currentToken,identifier,purpose).put("queried_identifier",identifier);store.put("vehicle",cacheKey,result)
                    runOnUiThread {if(version==epoch.get() && vehicleIdentifier?.text.toString().trim().uppercase(Locale.ROOT)==identifier){vehicleResult?.text=vehicleText(store.get("vehicle",cacheKey)!!);note.text="Dotaz dokončen."}}}
                catch(e:Exception){runOnUiThread {if(version==epoch.get() && vehicleIdentifier?.text.toString().trim().uppercase(Locale.ROOT)==identifier){vehicleResult?.text=cached?.let {vehicleText(it)} ?: "Žádná uložená data.";note.text=(if(e is IllegalArgumentException || e is DataUnavailable)e.message else "Zdroj není dostupný. Ověř připojení.")+"\nZobrazená uložená data nebyla aktualizována."}}}
                finally {runOnUiThread {lookupBusy=false}}
            }
        });addGap(inspector,8)
        inspector.addView(button("Nastavit konektor") {connectionForm()});addGap(inspector,8)
        inspector.addView(button("Smazat uložené výpisy") {AlertDialog.Builder(this).setTitle("Smazat uložená vozidla?").setNegativeButton("Zrušit",null).setPositiveButton("Smazat") {_,_->store.clearVehicleCache();vehicleResult?.text="Uložené výpisy smazány."}.show()})
        addGap(inspector,10);inspector.addView(note)
        vehicleMain.removeAllViews()
        section(vehicleMain,"Záznam vozidla")
        vehicleMain.addView(text("Přehled podle dostupných dat",24f,ink,true));addGap(vehicleMain,10)
        vehicleResult=text("Zadej VIN nebo SPZ vpravo.\n\nTechnické údaje  ·  STK  ·  nájezd  ·  historie\n\nKonektor čeká na připojení datového zdroje. Uložené výpisy lze číst i bez internetu.",14f,muted).also {it.setTextIsSelectable(true);vehicleMain.addView(it)}
        status.text="Vozidlo: údaje z připojeného systému / uložené výpisy"
        hud.bitmap=null
        controls.addView(button("O konektoru") {AlertDialog.Builder(this).setTitle("Vozidla").setMessage("Konektor přijímá VIN nebo SPZ. Výpis může obsahovat technické údaje, STK, nájezd, události a vlastnictví podle dostupnosti zdroje. Přístup k Cebia ani státním registrům není součástí APK.").setPositiveButton("Rozumím",null).show()})
    }
    private fun vehicleText(data: JSONObject): String = buildString {
        appendLine("Vozidlo: ${data.optString("queried_identifier")}")
        appendLine("Zdroj: ${data.optString("source")}");appendLine("Načteno: ${data.optString("cached_at")}");appendLine("Stav údajů: ${data.optString("as_of","neuveden")}")
        if(data.optString("status")=="not_found") {append("V připojeném zdroji nenalezeno.");return@buildString}
        val v=data.optJSONObject("vehicle") ?: return@buildString
        val names=mapOf("make" to "Značka","model" to "Model","year" to "Rok výroby","fuel" to "Palivo","odometer_km" to "Nájezd (km)","inspection_valid_to" to "Platnost STK","accidents" to "Záznamy poškození","stolen" to "Pátrání","owner_type" to "Typ vlastníka","owner" to "Vlastník (dle zdroje)")
        names.forEach { (key,title)->appendLine("\n$title\n${v.opt(key)?.takeIf { it!=JSONObject.NULL } ?: "Nezjištěno"}") }
    }
    private fun connectionForm() {
        val preferences=getSharedPreferences("connections",MODE_PRIVATE);val form=detailForm()
        val endpoint=input("HTTPS endpoint vozidlového API",preferences.getString("vehicle_endpoint","").orEmpty())
        val secret=input("Dočasný Bearer token",token).apply {inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD}
        form.addView(text("Endpoint zůstane uložený. Token je pouze v paměti této aplikace. Použij přístup určený pro mobilní klient, nikoli hlavní servisní klíč.",12f,muted));form.addView(endpoint);form.addView(secret)
        formDialog("Připojení zdroje",form) {
            val url=endpoint.text.toString().trim()
            val valid=runCatching {val u=java.net.URI(url);u.scheme=="https" && !u.host.isNullOrEmpty() && u.userInfo==null && u.fragment==null}.getOrDefault(false)
            if(!valid){endpoint.error="Použij platnou HTTPS adresu bez hesla v URL.";false}
            else {preferences.edit().putString("vehicle_endpoint",url).apply();token=secret.text.toString();renderTool();true}
        }
    }
}
