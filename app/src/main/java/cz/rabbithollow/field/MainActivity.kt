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
import android.util.Log
import android.text.InputType
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.camera.view.PreviewView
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
    private enum class Tool { SPEED, SCAN, NATURE, VEHICLE, VISION }
    @Volatile private var tool=Tool.SCAN
    @Volatile private var moving=true
    @Volatile private var paused=false
    @Volatile private var active=false
    @Volatile private var calibration: RoadCalibration?=null
    private val epoch=AtomicInteger(0)
    private val inferenceBusy=AtomicBoolean(false)
    private val inference=Executors.newSingleThreadExecutor()
    private val network=Executors.newSingleThreadExecutor()
    private val persistence=Executors.newSingleThreadExecutor()
    private val tracker=VehicleTracker()
    private val plateReaderDelegate=lazy {PlateReader()}
    private val pendingPlate=java.util.concurrent.atomic.AtomicReference<Pair<Int,Int>?>(null)
    private val plateBusy=AtomicBoolean(false)
    private var plateRead: Triple<Int,Int,String>?=null // epocha, stopa, kandidát
    private var trafficIds=emptySet<Int>()
    private val airMotion=AirMotion()
    private val stationaryGate=StationaryGate()
    @Volatile private var animalAir=false
    @Volatile private var birdsOnGround=false
    private val airRanges=java.util.concurrent.ConcurrentHashMap<Int,Double>()
    private var latestAnimals=emptyList<TrackedVehicle>()
    private var latestAir=emptyMap<Int,AirResult>()
    private val animalRows=mutableListOf<Array<String>>()
    private val measuring get()=tool==Tool.SPEED || tool==Tool.NATURE
    private val flying get()=tool==Tool.NATURE && animalAir
    private enum class VisionMode { OBJECTS, MOTION, SPATIAL, MATERIAL }
    @Volatile private var visionMode=VisionMode.OBJECTS
    private var opticalPrevious: IntArray?=null
    private var opticalTime=0.0
    private var opticalEpoch=-1
    private var opticalSize=0L
    private val usingAr get()=(measuring && !flying && moving) || (tool==Tool.VISION && visionMode==VisionMode.SPATIAL)
    private val diagnostics=PipelineDiagnostics()
    private var measurementHint: TextView?=null
    private var metricReady=false
    private var arHasScale=false
    private var groundPhase: GroundPhase?=null
    private var detectorFault=false
    private lateinit var store: DataStore
    private val visionDelegate=lazy {OnDeviceVision(this)}
    private val vision by visionDelegate
    private lateinit var feed: CameraFeed
    private var ar: MovingCamera?=null
    private lateinit var hud: HudView
    private lateinit var gl: android.opengl.GLSurfaceView
    private lateinit var previewView: PreviewView
    private lateinit var rail: LinearLayout
    private lateinit var topbar: LinearLayout
    private lateinit var inspectorControl: StudioIconButton
    private lateinit var immersiveControl: StudioIconButton
    private lateinit var settingsControl: StudioIconButton
    private lateinit var inspectorScroll: ScrollView
    private lateinit var cameraMeta: TextView
    private lateinit var zoomText: TextView
    private lateinit var cameraPane: LinearLayout
    private var zoomBar: SeekBar?=null
    private var torchControl: StudioIconButton?=null
    private var immersive=false
    private var inspectorVisible=true
    private var latestCamera=CameraStatus()
    private lateinit var inspector: LinearLayout
    private lateinit var rows: LinearLayout
    private lateinit var status: TextView
    private lateinit var metric: TextView
    private lateinit var subtitle: TextView
    private lateinit var cameraTitle: TextView
    private lateinit var controls: LinearLayout
    private lateinit var content: LinearLayout
    private lateinit var vehicleMain: LinearLayout
    private val navs=mutableMapOf<Tool,StudioNav>()
    private val scans=linkedMapOf<String,SavedScan>()
    private val speedRows=mutableListOf<Array<String>>()
    private val lastSpeedSaved=mutableMapOf<Int,Double>()
    private var lastScheduled=0L
    private var calibrating=false
    private var calibrationWidth=0.0
    private var calibrationLength=0.0
    private var calibrationDraft: CalibrationDraft?=null
    private var calibrationQuality: TextView?=null
    private var calibrationApply: TextView?=null
    private var calibrationUndo: TextView?=null
    private var calibrationNotice: String?=null
    private var calibrationMotionAt=-10_000L
    private val calibrationStabilityRefresh=Runnable {if(calibrating)refreshCalibrationEditor()}
    private var arStatus="Zamiř na zem a chvíli telefonem pomalu pohybuj."
    private var token=""
    private var vehicleIdentifier: EditText?=null
    private var vehicleResult: TextView?=null
    private var lookupBusy=false
    private var autoFood=false
    private var autoFoodBusy=false
    private var foodConsentPromptOpen=false
    private val foodConsentEpoch=AtomicInteger(0)
    private var nextFoodLookup=0L
    private var foodStatus: TextView?=null
    private val foodAttempts=linkedMapOf<String,Long>()
    private val foodNames=mutableMapOf<String,String>()
    private var permissionRequested=false
    private var pendingCsv=""
    private val bg=Studio.background
    private val ink=Studio.ink
    private val muted=Studio.muted
    private val purple=Studio.violet
    private val line=Studio.line
    private var thermoLabel: ThermoLabelDialog? = null
    private val thermoPhoto = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) thermoLabel?.receive(uri)
    }
    private val permissions=registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> renderTool();if(allowed)startCamera() else setStatus("Pro tento nástroj je potřeba povolit zadní kameru.") }
    private val export=registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if(uri!=null)try { contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter(Charsets.UTF_8).use { it.write("\uFEFF");it.write(pendingCsv) };setStatus("CSV export byl uložen.") }
        catch(_:Exception){setStatus("Export se nepodařilo uložit. Zkus jiné umístění.")}
        pendingCsv=""
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor=bg;window.navigationBarColor=bg
        WindowInsetsControllerCompat(window,window.decorView).isAppearanceLightStatusBars=false
        store=DataStore(this)
        autoFood=getSharedPreferences("catalog_options",MODE_PRIVATE).getBoolean("auto_food",false)
        val savedCalibration=getSharedPreferences("calibration",MODE_PRIVATE)
        val savedWidth=CalibrationDraft.parseDimension(savedCalibration.getString("width","").orEmpty())
        val savedLength=CalibrationDraft.parseDimension(savedCalibration.getString("length","").orEmpty())
        if(savedWidth!=null && savedLength!=null && CalibrationDraft.validDimensions(savedWidth,savedLength)){calibrationWidth=savedWidth;calibrationLength=savedLength}
        store.scans().forEach { scans[key(it.raw,it.format)]=it }
        buildUi()
        feed=CameraFeed(this,previewView,{frame->accept(frame)},{state->cameraState(state)},{message->setStatus(message)},{success->hud.focusResult(success)})
        feed.shouldAnalyze={active && tool!=Tool.VEHICLE && !paused && !inferenceBusy.get()}
        feed.diagnostics=diagnostics
        feed.setQuality(runCatching {CameraQuality.valueOf(getSharedPreferences("camera",MODE_PRIVATE).getString("quality","BALANCED")!!)}.getOrDefault(CameraQuality.BALANCED))
        hud.onFocus={x,y->if(!usingAr){hud.focusAt(x,y);feed.focus(x,y)}}
        hud.onPinch={scale->if(!calibrating && (!usingAr)){invalidateCalibration();epoch.incrementAndGet();feed.zoomRatio(latestCamera.zoom*scale)}}
        hud.onPoint={ p ->
            if(usingAr)ar?.selectPlane(p)
            else if(calibrating && calibrationDraft?.add(p)==true){calibrationNotice=null;hud.selectedCorner=calibrationDraft!!.points.lastIndex;refreshCalibrationEditor()}
        }
        hud.onCornerMove={index,p->if(calibrating && calibrationDraft?.move(index,p)==true){calibrationNotice=null;refreshCalibrationEditor()}}
        hud.onCalibrationMiss={setStatus("Zvol bod uvnitř skutečného obrazu kamery.")}
        renderTool()
    }
    override fun onResume() {
        super.onResume();active=true;stationaryGate.reset()
        getSystemService(SensorManager::class.java).let { sm ->
            listOf(Sensor.TYPE_GYROSCOPE,Sensor.TYPE_LINEAR_ACCELERATION).forEach { type -> sm.getDefaultSensor(type)?.let { sm.registerListener(this,it,SensorManager.SENSOR_DELAY_UI) } }
        }
        if(::feed.isInitialized)startCamera()
    }
    override fun onPause() {
        active=false;epoch.incrementAndGet()
        if(::feed.isInitialized)feed.stop()
        ar?.stop()
        val wasEditing=calibrating;invalidateCalibration();if(wasEditing)renderTool()
        getSystemService(SensorManager::class.java).unregisterListener(this)
        super.onPause()
    }
    override fun onDestroy() {
        thermoLabel?.dismiss();thermoLabel=null
        feed.close();ar?.close();inference.execute {if(visionDelegate.isInitialized())vision.close();if(plateReaderDelegate.isInitialized())plateReaderDelegate.value.close()};inference.shutdown();network.shutdown();persistence.shutdown()
        token="";super.onDestroy()
    }
    private fun dp(value: Int)=(value*resources.displayMetrics.density).roundToInt()
    private fun shape(color: Int,radius: Int=8,stroke: Boolean=false)=GradientDrawable().apply { setColor(color);cornerRadius=dp(radius).toFloat();if(stroke)setStroke(dp(1),line) }
    private fun text(value: String,size: Float=14f,color: Int=ink,bold: Boolean=false)=TextView(this).apply {
        text=value;textSize=size;setTextColor(color);typeface=Typeface.create(if(bold)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
        includeFontPadding=false;setLineSpacing(dp(2).toFloat(),1f)
    }
    private fun mono(value: String,size: Float=13f,color: Int=ink)=text(value,size,color).apply { typeface=Typeface.create("monospace",Typeface.NORMAL) }
    private fun button(label: String,accent: Boolean=false,action: ()->Unit)=text(label,12f,if(accent)Color.WHITE else ink,true).apply {
        gravity=Gravity.CENTER;minHeight=dp(48);setPadding(dp(14),dp(12),dp(14),dp(12));maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;setLineSpacing(0f,1f)
        background=if(accent)Studio.ripple(this@MainActivity,Studio.accent,false)else Studio.row(this@MainActivity)
        isClickable=true;isFocusable=true;contentDescription=label
        setOnClickListener { action() }
    }
    private fun modeButton(label: String,selected: Boolean,action: ()->Unit)=button(label,false,action).apply {
        background=Studio.row(this@MainActivity,selected);setTextColor(if(selected)purple else muted)
    }
    private fun stack()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
    private fun addGap(parent: LinearLayout,height: Int=12) { parent.addView(View(this),LinearLayout.LayoutParams(1,dp(height))) }
    private fun section(parent: LinearLayout,label: String) { parent.addView(text(label.uppercase(Locale.ROOT),10f,muted,true).apply { letterSpacing=.12f });addGap(parent,10) }
    private fun buildUi() {
        val root=stack().apply {setBackgroundColor(bg)}
        ViewCompat.setOnApplyWindowInsetsListener(root) {v,insets->
            val bars=insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);insets
        }
        topbar=LinearLayout(this).apply {tag="brand-header";background=Studio.chrome(this@MainActivity,false);gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(64);setPadding(dp(16),dp(4),dp(8),dp(4))}
        topbar.addView(ImageView(this).apply {setImageResource(R.mipmap.ic_launcher);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO},LinearLayout.LayoutParams(dp(40),dp(40)).apply {marginEnd=dp(10)})
        val wordmark=stack()
        wordmark.addView(text(getString(R.string.app_name),17f,ink,true).apply {tag="brand-name";maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;letterSpacing=.01f})
        wordmark.addView(text("MĚŘENÍ A SKEN",10f,muted).apply {maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
        topbar.addView(wordmark,LinearLayout.LayoutParams(0,-2,1f))
        topbar.addView(iconButton("menu","Více možností"){appMenu()},LinearLayout.LayoutParams(dp(48),dp(48)))
        inspectorControl=iconButton("panel","Sbalit panel výsledků") {toggleInspector()}
        topbar.addView(inspectorControl,LinearLayout.LayoutParams(dp(48),dp(48)))
        root.addView(topbar,LinearLayout.LayoutParams(-1,-2))
        content=stack().apply {setPadding(dp(12),dp(8),dp(12),dp(8))}
        cameraPane=stack().apply {tag="camera-pane"}
        val header=LinearLayout(this).apply {tag="camera-header";gravity=Gravity.CENTER_VERTICAL;setPadding(dp(2),dp(3),dp(2),dp(10));isBaselineAligned=false}
        cameraTitle=text("MULTISKENER",10f,ink,true).apply {letterSpacing=.08f;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END}
        header.addView(cameraTitle,LinearLayout.LayoutParams(0,-2,1f).apply {marginEnd=dp(8)})
        cameraMeta=mono("PŘIPRAVUJI KAMERU",8f,Studio.violet).apply {
            maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;gravity=Gravity.CENTER
            setPadding(dp(9),dp(7),dp(9),dp(7));background=Studio.shape(this@MainActivity,Studio.raised,true,6f)
        };header.addView(cameraMeta,LinearLayout.LayoutParams(-2,-2))
        cameraPane.addView(header,LinearLayout.LayoutParams(-1,-2))
        val stage=FrameLayout(this).apply {
            tag="camera-stage";background=Studio.shape(this@MainActivity,Color.rgb(7,11,17),true,12f)
            clipChildren=true;clipToPadding=true;clipToOutline=true
        }
        previewView=PreviewView(this)
        stage.addView(previewView,FrameLayout.LayoutParams(-1,-1))
        gl=android.opengl.GLSurfaceView(this).apply {visibility=View.INVISIBLE}
        stage.addView(gl,FrameLayout.LayoutParams(-1,-1))
        stage.addView(SurveillanceChromeView(this),FrameLayout.LayoutParams(-1,-1))
        hud=HudView(this);stage.addView(hud,FrameLayout.LayoutParams(-1,-1))
        stage.addOnLayoutChangeListener {_,l,t,r,b,ol,ot,orr,ob->
            if(r-l!=orr-ol || b-t!=ob-ot){
                hud.targets=emptyList();hud.mapping=null
                if(metricReady && measuring && !flying && !calibrating) {
                    metricReady=false;epoch.incrementAndGet()
                    clearSpeedReadout();updateMeasurementHint()
                }
            }
        }
        vehicleMain=stack()
        cameraPane.addView(stage,LinearLayout.LayoutParams(-1,0,1f))
        status=text("Připravuji kameru…",11f,muted).apply {
            tag="camera-status";minHeight=dp(48);minLines=2;maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(dp(2),dp(8),dp(2),dp(6))
            contentDescription="Podrobný stav kamery";setOnClickListener {AlertDialog.Builder(this@MainActivity).setTitle("Stav kamery").setMessage(text).setPositiveButton("Zavřít",null).show()}
        }
        cameraPane.addView(status,LinearLayout.LayoutParams(-1,-2))
        controls=LinearLayout(this).apply {tag="scrolling-actions";gravity=Gravity.CENTER_VERTICAL;clipChildren=true}
        val toolbar=HorizontalScrollView(this).apply {tag="camera-actions";isHorizontalScrollBarEnabled=true;isScrollbarFadingEnabled=false;isHorizontalFadingEdgeEnabled=true;setFadingEdgeLength(dp(12));clipChildren=true;clipToPadding=true;isFillViewport=false;overScrollMode=View.OVER_SCROLL_NEVER;addView(controls,ViewGroup.LayoutParams(-2,-2))}
        val tools=LinearLayout(this).apply {tag="camera-toolbar";gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(56);isBaselineAligned=false;clipChildren=true}
        tools.addView(toolbar,LinearLayout.LayoutParams(0,-2,1f).apply {marginEnd=dp(8)})
        tools.addView(View(this).apply {tag="toolbar-separator";setBackgroundColor(line)},LinearLayout.LayoutParams(dp(1),dp(24)).apply {marginEnd=dp(5)})
        settingsControl=iconButton("settings","Kvalita kamery a expozice"){cameraSettings()}
        tools.addView(settingsControl,LinearLayout.LayoutParams(dp(48),dp(48)))
        immersiveControl=iconButton("expand","Celá obrazovka"){toggleImmersive()}
        tools.addView(immersiveControl,LinearLayout.LayoutParams(dp(48),dp(48)))
        cameraPane.addView(tools,LinearLayout.LayoutParams(-1,-2))
        content.addView(cameraPane,LinearLayout.LayoutParams(-1,0,1f))
        inspectorScroll=ScrollView(this).apply {tag="results-panel";isFillViewport=true;clipToPadding=true;scrollBarStyle=View.SCROLLBARS_INSIDE_INSET;setBackgroundColor(bg)}
        inspector=stack().apply {tag="results-content";setPadding(dp(4),dp(18),dp(8),dp(18))}
        inspectorScroll.addView(inspector)
        content.addView(inspectorScroll,LinearLayout.LayoutParams(-1,dp(224)).apply {topMargin=dp(8)})
        content.addOnLayoutChangeListener {_,_,t,_,b,_,ot,_,ob->if(b-t!=ob-ot)resizeInspector(b-t)}
        root.addView(content,LinearLayout.LayoutParams(-1,0,1f))
        rail=LinearLayout(this).apply {tag="bottom-navigation";orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(12),dp(4),dp(12),dp(4));background=Studio.chrome(this@MainActivity,true);isBaselineAligned=false}
        listOf(Triple(Tool.SCAN,"Sklad","scan"),Triple(Tool.SPEED,"Provoz","speed"),Triple(Tool.NATURE,"Příroda","paw"),Triple(Tool.VEHICLE,"Vozidlo","car"),Triple(Tool.VISION,"Vision","focus")).forEach {(item,label,icon)->
            val nav=StudioNav(this,label,icon).apply {setOnClickListener {switchTool(item)}}
            navs[item]=nav;rail.addView(nav,LinearLayout.LayoutParams(0,-2,1f))
        }
        root.addView(rail,LinearLayout.LayoutParams(-1,-2));setContentView(root)
    }
    private fun resizeInspector(available: Int=content.height) {
        if(available<=0)return
        val vehicle=tool==Tool.VEHICLE
        val chrome=cameraPane.findViewWithTag<View>("camera-header").measuredHeight+status.measuredHeight+cameraPane.findViewWithTag<View>("camera-toolbar").measuredHeight
        val maximum=(available-chrome-dp(168)).coerceAtLeast(dp(96)).coerceAtMost(dp(280))
        val height=if(vehicle)0 else (available*.31f).roundToInt().coerceIn(dp(96).coerceAtMost(maximum),maximum)
        val params=inspectorScroll.layoutParams as LinearLayout.LayoutParams
        val weight=if(vehicle)1f else 0f;val margin=if(vehicle)0 else dp(8)
        if(params.height!=height || params.weight!=weight || params.topMargin!=margin){params.height=height;params.weight=weight;params.topMargin=margin;inspectorScroll.layoutParams=params}
    }
    private fun updateWorkspaceLayout() {
        cameraPane.visibility=if(tool==Tool.VEHICLE)View.GONE else View.VISIBLE
        inspectorScroll.visibility=if(tool==Tool.VEHICLE || (!immersive && inspectorVisible))View.VISIBLE else View.GONE
        inspectorControl.visibility=if(tool==Tool.VEHICLE)View.INVISIBLE else View.VISIBLE
        inspectorControl.contentDescription=if(inspectorVisible)"Sbalit panel výsledků"else "Zobrazit panel výsledků"
        resizeInspector()
    }
    private fun iconButton(icon: String,label: String,active: Boolean=false,action: ()->Unit)=StudioIconButton(this,icon,label,active).apply {setOnClickListener {action()}}
    private fun appMenu() {
        AlertDialog.Builder(this).setTitle(getString(R.string.app_name)).setItems(arrayOf("O aplikaci", "Licence modelů", "Teplotní štítek · experiment", "Vision Lab · objekty, text a barvy")) {_,index->
            if(index==3) switchTool(Tool.VISION)
            else if(index==2) {
                thermoLabel = ThermoLabelDialog(this) { thermoPhoto.launch("image/*") }.also { it.show() }
            } else if(index==0)AlertDialog.Builder(this).setTitle(getString(R.string.app_name)).setMessage("Verze ${BuildConfig.VERSION_NAME}\n\nOptické měření, skenování štítků a rozpoznávání zvířat.\n\nSnímky se zpracovávají v telefonu. Online katalogy a konektor vozidel používají síť po tvém zadání. Rychlosti jsou experimentální a vyžadují správné měřítko.\n\nRabbitHollow / Patrik Djasník").setPositiveButton("Zavřít",null).show()
            else {
                val body=assets.open("licenses/EfficientDet-Apache-2.0.txt").bufferedReader().use {it.readText()}
                AlertDialog.Builder(this).setTitle("Licence modelů").setView(ScrollView(this).apply {addView(text(body,12f,muted).apply {setPadding(dp(22),dp(12),dp(22),dp(12));setTextIsSelectable(true)})}).setPositiveButton("Zavřít",null).show()
            }
        }.setNegativeButton("Zavřít",null).show()
    }
    private fun toggleInspector() {
        inspectorVisible=!inspectorVisible
        updateWorkspaceLayout()
        hud.targets=emptyList()
    }
    private fun toggleImmersive() {
        immersive=!immersive
        topbar.visibility=if(immersive)View.GONE else View.VISIBLE
        rail.visibility=if(immersive)View.GONE else View.VISIBLE
        updateWorkspaceLayout()
        immersiveControl.contentDescription=if(immersive)"Ukončit celou obrazovku"else "Celá obrazovka"
        immersiveControl.tooltipText=immersiveControl.contentDescription
        val insets=WindowInsetsControllerCompat(window,window.decorView)
        insets.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if(immersive)insets.hide(WindowInsetsCompat.Type.systemBars())else insets.show(WindowInsetsCompat.Type.systemBars())
        hud.targets=emptyList()
    }
    private fun cameraState(state: CameraStatus) {
        latestCamera=state
        if(::cameraMeta.isInitialized)cameraMeta.text=if(state.running)"${state.preview} · ${state.lens.uppercase(Locale.ROOT)}" else "ZADNÍ KAMERA"
        if(::zoomText.isInitialized)zoomText.text="%.1f×".format(Locale.ROOT,state.zoom)
        zoomBar?.progress=(ZoomScale.progress(state.zoom.toDouble(),state.minZoom.toDouble(),state.maxZoom.toDouble())*100).roundToInt()
        torchControl?.let {control->
            control.setActive(state.torch)
            control.contentDescription=if(state.torch)"Vypnout přisvícení"else "Zapnout přisvícení"
        }
    }
    private fun switchTool(next: Tool) {
        if(tool==next)return
        epoch.incrementAndGet();feed.stop();ar?.stop();tool=next;visionMode=VisionMode.OBJECTS;paused=false;resetNatureTracking()
        diagnostics.clear();lastScheduled=0
        hud.bitmap=null;hud.targets=emptyList();invalidateCalibration();renderTool();startCamera()
    }
    private fun changeVisionMode(next: VisionMode) {
        if(tool!=Tool.VISION || visionMode==next)return
        epoch.incrementAndGet();feed.stop();ar?.stop();visionMode=next
        lastScheduled=0;hud.mapping=null;hud.targets=emptyList();hud.planeOutline=emptyList()
        renderTool();startCamera()
    }
    private fun renderTool() {
        navs.forEach {(item,v)->v.setActive(item==tool)}
        inspector.removeAllViews();controls.removeAllViews();hud.arMode=usingAr;zoomBar=null;torchControl=null;foodStatus=null;measurementHint=null;hud.measurementNote="";hud.measurementColor=purple
        calibrationQuality=null;calibrationApply=null;calibrationUndo=null;settingsControl.visibility=if(calibrating)View.GONE else View.VISIBLE
        hud.analysisGuide=null;hud.paused=paused;hud.pointMode=measuring && !flying && (moving || calibrating)
        hud.hint=if(tool==Tool.VISION)when(visionMode){VisionMode.OBJECTS->"ZAMIŘ NA OBJEKT NEBO TEXT";VisionMode.MOTION->"UPEVNI TELEFON · ZAMIŘ NA DETAIL";VisionMode.SPATIAL->"ZAMIŘ NA POVRCH · POMALU POHNI TELEFONEM";VisionMode.MATERIAL->"VYPLŇ STŘED OBRAZU MATERIÁLEM"}else if(tool==Tool.SCAN)"VÍCE ŠTÍTKŮ · JEDEN ZÁBĚR"else if(flying)"PTÁCI V LETU · TELEFON NECH UPEVNĚNÝ"else if(moving)"ZAMIŘ NA ZEM · POMALU POHNI TELEFONEM"else "ZAMIŘ NA PROVOZ"
        gl.visibility=if(usingAr)View.VISIBLE else View.INVISIBLE
        previewView.visibility=if(usingAr)View.INVISIBLE else View.VISIBLE
        cameraTitle.text=when(tool){Tool.SCAN->"MULTISKENER / CELÝ ZÁBĚR";Tool.SPEED->if(moving)"PROVOZ / AUTOMATICKÁ KALIBRACE AR" else "PROVOZ / RUČNÍ KALIBRACE";Tool.NATURE->if(flying)"PŘÍRODA / LET · PEVNÁ KAMERA"else "PŘÍRODA / POHYB PO ZEMI";Tool.VISION->"VISION LAB / OPTICKÁ ANALÝZA";Tool.VEHICLE->"VOZIDLO / DATOVÉ ZDROJE"}
        val summary=LinearLayout(this).apply {tag="results-heading";gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false}
        summary.addView(text(when(tool){Tool.SCAN->"Skladový přehled";Tool.SPEED->if(calibrating)"Kontrola plochy"else "Dopravní přehled";Tool.NATURE->if(flying)"Ptáci v letu"else "Zvířata na zemi";Tool.VISION->"Optická analýza";Tool.VEHICLE->"Prověření vozidla"},18f,ink,true).apply {maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END},LinearLayout.LayoutParams(0,-2,1f).apply {marginEnd=dp(12)})
        metric=mono(if(tool==Tool.SCAN)"${scans.size}" else "—",26f,purple)
        subtitle=text(if(tool==Tool.SCAN)"unikátních kódů v evidenci" else if(tool==Tool.NATURE)"detekovaných zvířat · informace po klepnutí"else if(tool==Tool.VISION)"čekám na optickou analýzu"else "detekovaných osob a vozidel",11f,muted)
        if(tool!=Tool.VEHICLE)summary.addView(metric)
        inspector.addView(summary);addGap(inspector,4)
        if(tool!=Tool.VEHICLE)inspector.addView(subtitle)
        addGap(inspector,12)
        rows=stack()
        when(tool) {
            Tool.SCAN -> {
                inspector.addView(CheckBox(this).apply {
                    text="Rozpoznávat potraviny online po skenu";setTextColor(ink);minHeight=dp(48);isChecked=autoFood
                    setOnCheckedChangeListener {_,on->
                        autoFood=on;foodConsentEpoch.incrementAndGet();foodAttempts.clear()
                        foodStatus?.text=if(on)"Zapnuto. Katalogu se posílá pouze EAN/UPC." else "Vypnuto. EAN můžeš dohledat ručně."
                        getSharedPreferences("catalog_options",MODE_PRIVATE).edit().putBoolean("auto_food",on).apply()
                    }
                })
                foodStatus=text(if(autoFood)"Open Food Facts · posílá se jen EAN/UPC." else
                    "Volitelné. Pro složení a makra se do Open Food Facts posílá pouze EAN/UPC, ne snímek.",11f,muted)
                inspector.addView(foodStatus);addGap(inspector,12)
                section(inspector,"Poslední skeny · klepni pro detail");inspector.addView(rows);renderScanRows()
                addGap(inspector,14)
                inspector.addView(button("Evidence tiskáren") { printerForm() });addGap(inspector,8)
                inspector.addView(button("Vyprázdnit evidenci") { confirmClearScans() })
                inspector.addView(text("Počet kódů není počet fyzických kusů se stejným EAN.",10f,muted).apply {setPadding(0,dp(12),0,0)})
            }
            Tool.SPEED,Tool.NATURE -> {
                if(tool==Tool.NATURE)renderNatureModes()
                if(flying)renderAirPanel() else if(calibrating)renderCalibrationEditor() else {
                measurementHint=text("",12f,purple,true).apply {
                    contentDescription="Stav měření";setPadding(dp(4),dp(10),dp(4),dp(10))
                }
                inspector.addView(measurementHint);addGap(inspector,10)
                section(inspector,if(tool==Tool.NATURE)"Aktivní zvířata · klepni pro informace"else "Aktivní stopy");inspector.addView(rows);addGap(inspector,8)
                inspector.addView(button(if(moving)"Znovu automaticky zaměřit"else "Nastavit měřenou plochu",if(moving)!metricReady else calibration==null){if(moving)resetAutomaticCalibration()else calibrationDialog()});addGap(inspector,12)
                section(inspector,"Kalibrace a měřítko")
                val modes=LinearLayout(this).apply {isBaselineAligned=false;gravity=Gravity.CENTER_VERTICAL}
                modes.addView(modeButton("Automaticky",moving) { changeMotion(true) },LinearLayout.LayoutParams(0,-2,1f).apply {rightMargin=dp(6)})
                modes.addView(modeButton("Ruční",!moving) { changeMotion(false) },LinearLayout.LayoutParams(0,-2,1f))
                inspector.addView(modes);addGap(inspector,12)
                val groundGuide=if(moving)"AR samo určí metry a vyhledá stabilní vodorovnou plochu pod kamerou. Zamiř na zem a krátce telefonem pomalu pohybuj. Ověř fialově vyznačenou plochu; jinou zem můžeš vybrat klepnutím. Funguje i z pevného telefonu po počátečním zaměření. Vyžaduje připravené Služby Google Play pro AR." else "Záložní režim bez AR: upevni telefon, zadej změřené rozměry a vyber 4 rohy rovné plochy. Před použitím můžeš rohy přetáhnout a zkontrolovat mřížku."
                inspector.addView(button("Podmínky měření"){AlertDialog.Builder(this).setTitle("Měření po zemi").setMessage(groundGuide).setPositiveButton("Zavřít",null).show()})
                addGap(inspector,12);inspector.addView(button("Diagnostika měření"){diagnosticsDialog()})
                inspector.addView(text("Orientační měření · metrologicky neověřeno",10f,muted).apply {setPadding(0,dp(12),0,0)})
                if(tool==Tool.NATURE) {
                    addGap(inspector,12)
                    inspector.addView(CheckBox(this).apply {
                        text="Ptáci v tomto záběru jsou na zemi";setTextColor(ink);textSize=12f;isChecked=birdsOnGround;minHeight=dp(48)
                        setOnCheckedChangeListener {_,on->birdsOnGround=on;epoch.incrementAndGet();tracker.reset();hud.targets=emptyList();clearSpeedReadout();updateMeasurementHint()}
                    })
                    inspector.addView(text("Měřítko země platí jen při kontaktu se zemí. Pro let přepni režim nahoře; aplikace polohu ptáka vůči zemi sama nepotvrzuje.",11f,muted))
                    addGap(inspector,8);inspector.addView(button("Offline atlas · 10 kategorií"){animalCatalog()})
                }
                updateMeasurementHint()
                }
            }
            Tool.VISION -> {
                section(inspector,"Živá analýza · offline")
                val modes=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL}
                listOf(VisionMode.OBJECTS to "Objekty",VisionMode.MOTION to "MicroMotion").forEach {(mode,label)->
                    modes.addView(modeButton(label,visionMode==mode){changeVisionMode(mode)},LinearLayout.LayoutParams(0,-2,1f))
                }
                inspector.addView(modes)
                val extraModes=LinearLayout(this).apply {gravity=Gravity.CENTER_VERTICAL}
                listOf(VisionMode.SPATIAL to "Prostor",VisionMode.MATERIAL to "Materiály").forEach {(mode,label)->
                    extraModes.addView(modeButton(label,visionMode==mode){changeVisionMode(mode)},LinearLayout.LayoutParams(0,-2,1f))
                }
                inspector.addView(extraModes)
                addGap(inspector,8)
                inspector.addView(text(when(visionMode){
                    VisionMode.OBJECTS->"Offline OCR, objekty a optické vlastnosti povrchu. Barva a kontrast závisí na osvětlení; nejde o identifikaci materiálu."
                    VisionMode.MOTION->"Posun středového detailu mezi snímky v pixelech. Upevni telefon. Není to metrické měření vibrací."
                    VisionMode.SPATIAL->"AR vzdálenost středu a úsečka mezi dvěma paprsky na stejné rovině. Nejde o rozměr celého objektu."
                    VisionMode.MATERIAL->"Vizuální kandidáti ze středu obrazu, offline ML Kit. Skóre modelu není chemická analýza ani ověřená pravděpodobnost. Neznámé materiály se nemusí rozpoznat."
                },12f,muted))
                addGap(inspector,8);inspector.addView(rows)
            }
            Tool.VEHICLE -> renderVehiclePanel()
        }
        if(tool!=Tool.VEHICLE) {
            fun control(v: View,width: Int=48) {
                if(v is TextView){v.minWidth=dp(width);v.minHeight=dp(48);v.setSingleLine(true);v.setHorizontallyScrolling(false);v.ellipsize=null;v.setLineSpacing(0f,1f)}
                val params=if(v is TextView)LinearLayout.LayoutParams(-2,-2)else LinearLayout.LayoutParams(dp(width),dp(48))
                controls.addView(v,params.apply {rightMargin=dp(4)})
            }
            if(calibrating) {
                calibrationUndo=button("Zpět"){calibrationDraft?.undo();calibrationNotice=null;refreshCalibrationEditor()}.also {control(it,64)}
                control(button("Zrušit"){invalidateCalibration();renderTool()},72)
                calibrationApply=button("Použít",true){finishCalibration()}.also {control(it,104)}
                refreshCalibrationEditor()
            } else {
            if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)control(button("Povolit kameru",true){permissionRequested=false;startCamera()},136)
            if(usingAr && measuring)control(button("Ruční"){changeMotion(false);calibrationDialog()}.apply {contentDescription="Ruční nastavení"},64)
            control(iconButton(if(paused)"play"else "pause",if(paused)"Pokračovat v analýze"else "Pozastavit analýzu",paused){paused=!paused;epoch.incrementAndGet();tracker.reset();airMotion.reset();latestAir=emptyMap();hud.targets=emptyList();clearSpeedReadout();lastScheduled=0;renderTool()})
            if(measuring && !flying)control(button(if(moving)"Zaměřit AR"else "Kalibrace",if(moving)!metricReady else calibration==null){calibrationDialog()},96)
            if(flying)control(button("1× / let"){invalidateCalibration();epoch.incrementAndGet();feed.zoomRatio(1f)},88)
            if(tool!=Tool.VISION)control(iconButton("export","Exportovat CSV"){exportCsv()})
            if(!usingAr) {
                control(button("1×"){invalidateCalibration();epoch.incrementAndGet();feed.zoomRatio(1f)}.apply {contentDescription="Obnovit výchozí přiblížení"},52)
                control(iconButton("minus","Oddálit na minimum"){changeZoom(0f)})
                zoomText=mono("%.1f×".format(Locale.ROOT,latestCamera.zoom),12f,ink).apply {gravity=Gravity.CENTER;contentDescription="Aktuální přiblížení"}
                control(zoomText,47)
                zoomBar=SeekBar(this).apply {
                    max=100;progress=(ZoomScale.progress(latestCamera.zoom.toDouble(),latestCamera.minZoom.toDouble(),latestCamera.maxZoom.toDouble())*100).roundToInt()
                    contentDescription="Přiblížení zadní kamery";thumbTintList=android.content.res.ColorStateList.valueOf(purple);progressTintList=android.content.res.ColorStateList.valueOf(Studio.accent)
                    setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(view: SeekBar?,value: Int,fromUser: Boolean){if(fromUser)changeZoom(value/100f)}
                        override fun onStartTrackingTouch(view: SeekBar?)=Unit
                        override fun onStopTrackingTouch(view: SeekBar?)=Unit
                    })
                }
                control(zoomBar!!,90)
                control(iconButton("lens","Přepnout zadní objektiv"){invalidateCalibration();epoch.incrementAndGet();feed.nextLens()})
                if(tool==Tool.SCAN)control(iconButton("torch","Přisvícení",latestCamera.torch){feed.toggleTorch()}.also {torchControl=it})
            }
            }
        }
        updateWorkspaceLayout()
    }
    private fun getAr(): MovingCamera {
        if(ar==null)ar=MovingCamera(this,gl,{frame->diagnostics.capture();diagnostics.deliver(frame.mapping!=null);runOnUiThread {if(usingAr)accept(frame)else frame.close()}},{message->runOnUiThread {if(usingAr){arStatus=message;if(tool==Tool.VISION){setStatus(message);if(message.startsWith("AR nesleduje") || message.startsWith("AR kamera přerušena")){rows.removeAllViews();metric.text="—";subtitle.text="AR měřítko nyní není dostupné"}}else if(!metricReady)updateMeasurementHint()else setStatus(message)}}},{
            epoch.incrementAndGet();tracker.reset();runOnUiThread {if(usingAr){arHasScale=false;metricReady=false;hud.targets=emptyList();hud.planeOutline=emptyList();clearSpeedReadout();updateMeasurementHint();hud.invalidate()}}
        }).also {it.shouldAnalyze={active && !paused && !calibrating && !inferenceBusy.get()}}
        ar!!.spatialMode=tool==Tool.VISION && visionMode==VisionMode.SPATIAL
        return ar!!
    }
    private fun cameraSettings() {
        val moving=usingAr
        val form=detailForm()
        section(form,"OBRAZ / NASTAVENÍ")
        infoRow(form,"NÁHLED",if(moving)"ARCore · nativní GPU náhled"else latestCamera.preview)
        infoRow(form,"ANALÝZA",if(moving)"Metrické AR sledování"else latestCamera.analysis)
        infoRow(form,"OBJEKTIV",if(moving)"ARCore zadní kamera"else latestCamera.lens)
        if(!moving) {
            addGap(form,16)
            section(form,"Profil analýzy")
            val group=RadioGroup(this)
            for(quality in CameraQuality.entries) {
                val label=when(quality) {
                    CameraQuality.DETAIL -> "Detail štítků · až 1920 × 1080"
                    CameraQuality.BALANCED -> "Vyvážená · až 1280 × 720"
                }
                val choice=RadioButton(this).apply {
                    text=label
                    setTextColor(ink)
                    textSize=13f
                    isChecked=feed.quality==quality
                    minHeight=dp(48)
                    setOnClickListener {
                        if(feed.quality!=quality) {
                            invalidateCalibration()
                            epoch.incrementAndGet()
                            feed.setQuality(quality)
                            getSharedPreferences("camera",MODE_PRIVATE).edit().putString("quality",quality.name).apply()
                        }
                    }
                }
                group.addView(choice)
            }
            form.addView(group)
            infoRow(form,"EXPOZICE",if(latestCamera.minExposure==latestCamera.maxExposure)"Tento objektiv kompenzaci nepodporuje."else "Jas obrazu uprav podle světla; automatické ostření zůstává aktivní.")
            if(latestCamera.minExposure!=latestCamera.maxExposure) {
                val value=mono("%.1f EV".format(Locale.ROOT,latestCamera.exposureIndex*latestCamera.exposureStep),13f,purple);form.addView(value)
                form.addView(SeekBar(this).apply {
                    max=latestCamera.maxExposure-latestCamera.minExposure;progress=latestCamera.exposureIndex-latestCamera.minExposure;contentDescription="Kompenzace expozice"
                    setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar: SeekBar?,index: Int,fromUser: Boolean) {if(fromUser){val ev=index+latestCamera.minExposure;value.text="%.1f EV".format(Locale.ROOT,ev*latestCamera.exposureStep);feed.setExposure(ev)}}
                        override fun onStartTrackingTouch(bar: SeekBar?)=Unit
                        override fun onStopTrackingTouch(bar: SeekBar?)=Unit
                    })
                },LinearLayout.LayoutParams(-1,dp(48)))
                form.addView(button("Obnovit automatický jas"){feed.setExposure(0);value.text="0.0 EV"})
            }
        }
        addGap(form,16);section(form,"Pomůcky v náhledu")
        listOf("Kompoziční mřížka" to hud.grid,"Popisky zaměřovačů" to hud.labels).forEachIndexed {index,(label,checked)->
            form.addView(CheckBox(this).apply {text=label;setTextColor(ink);textSize=13f;isChecked=checked;minHeight=dp(48);setOnCheckedChangeListener {_,on->if(index==0)hud.grid=on else hud.labels=on;hud.invalidate()}})
        }
        infoRow(form,"OVLÁDÁNÍ","Klepnutí: ostření a měření světla. Dva prsty: přiblížení. Oddálení končí na skutečném minimu dostupného objektivu.")
        AlertDialog.Builder(this).setTitle("Kamera").setView(ScrollView(this).apply {addView(form)}).setPositiveButton("Hotovo",null).show()
    }
    private fun changeMotion(value: Boolean) {
        if(moving==value)return
        epoch.incrementAndGet();feed.stop();ar?.stop();moving=value;resetNatureTracking();hud.targets=emptyList();hud.bitmap=null;hud.mapping=null;arStatus="Zamiř na zem a chvíli telefonem pomalu pohybuj.";invalidateCalibration();renderTool();startCamera()
        diagnostics.clear();lastScheduled=0
    }
    private fun startCamera() {
        if(!active || tool==Tool.VEHICLE)return
        if(ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED) {if(!permissionRequested){permissionRequested=true;permissions.launch(Manifest.permission.CAMERA)};return}
        if(usingAr) {
            val engine=getAr()
            if(!engine.start() && !engine.awaitingInstall) {
                if(tool==Tool.VISION){changeVisionMode(VisionMode.OBJECTS)}else changeMotion(false)
                setStatus("AR není dostupné · detekce pokračuje bez metrického měřítka.")
            }
        } else {feed.barcodeMode=tool==Tool.SCAN;feed.airMode=flying;feed.start()}
    }
    private fun changeZoom(fraction: Float) {invalidateCalibration();epoch.incrementAndGet();feed.zoom(fraction);setStatus(if(measuring && !flying)"Změna přiblížení · kalibraci vozovky proveď znovu"else "Přiblížení zadní kamery upraveno")}
    private fun accept(frame: CameraFrame) {
        if(!active || tool==Tool.VEHICLE){frame.close();return}
        val hadMapping=hud.mapping!=null
        hud.mapping=frame.mapping;hud.viewport=frame.viewport
        hud.analysisGuide=if(tool!=Tool.VISION)null else when(visionMode){
            VisionMode.MATERIAL->Box(.25,.25,.75,.75)
            VisionMode.SPATIAL->Box(.4,.48,.6,.52)
            VisionMode.MOTION->if(frame.bitmap.width>=OpticalAnalysis.SIDE && frame.bitmap.height>=OpticalAnalysis.SIDE){
                val x=OpticalAnalysis.SIDE/(2.0*frame.bitmap.width);val y=OpticalAnalysis.SIDE/(2.0*frame.bitmap.height)
                Box(.5-x,.5-y,.5+x,.5+y)
            }else null
            VisionMode.OBJECTS->null
        }
        hud.planeOutline=if(usingAr && measuring)frame.planeOutline else calibration?.corners.orEmpty()
        hud.postInvalidateOnAnimation()
        if(calibrating){val oldWidth=hud.calibrationImageWidth;val oldHeight=hud.calibrationImageHeight;hud.updateCalibrationImage(frame.bitmap);if(oldWidth!=hud.calibrationImageWidth || oldHeight!=hud.calibrationImageHeight || hadMapping!=(frame.mapping!=null))refreshCalibrationEditor()}
        if(measuring && !flying && !calibrating) {
            val wasReady=metricReady
            arHasScale=usingAr && frame.projector!=null
            val camera=groundCameraPhase()
            metricReady=camera.canProject
            if(wasReady && !metricReady) {
                epoch.incrementAndGet()
                hud.targets=emptyList()
                clearSpeedReadout()
            }
            if(wasReady!=metricReady || (!metricReady && camera!=groundPhase && !detectorFault))updateMeasurementHint()
        }
        val bitmap=frame.bitmap;val time=frame.time;val projector=frame.projector
        val now=SystemClock.elapsedRealtime()
        if(paused || calibrating || now-lastScheduled<80 || !inferenceBusy.compareAndSet(false,true)){frame.close();return}
        lastScheduled=now;val version=epoch.get();val currentTool=tool;val mode=visionMode;val isMoving=usingAr;val isAir=flying;val groundBirds=birdsOnGround;val distances=airRanges.toMap()
        val groundMapping=if(isAir || !metricReady)null else if(isMoving)projector else calibration?.let { c -> { p: V2 -> c.project(p) } }
        inference.execute {
            try {
                if(currentTool==Tool.SCAN) {
                    val codes=vision.codes(bitmap)
                    runOnUiThread { if(version==epoch.get() && active)applyCodes(codes) }
                } else if(currentTool==Tool.VISION) {
                    val objects=if(mode==VisionMode.OBJECTS)vision.vehicles(bitmap,universal=true)else emptyList()
                    val blocks=if(mode==VisionMode.OBJECTS)vision.text(bitmap)else emptyList()
                    val materials=if(mode==VisionMode.MATERIAL)vision.materials(bitmap)else emptyList()
                    val side=OpticalAnalysis.SIDE
                    val optical=if(bitmap.width>=side && bitmap.height>=side) {
                        val sample=IntArray(side*side)
                        bitmap.getPixels(sample,0,side,(bitmap.width-side)/2,(bitmap.height-side)/2,side,side)
                        for(i in sample.indices){val c=sample[i];sample[i]=(77*((c shr 16) and 255)+150*((c shr 8) and 255)+29*(c and 255))/256}
                        val dimensions=bitmap.width.toLong()*100000+bitmap.height
                        val prior=opticalPrevious.takeIf {opticalEpoch==version && opticalSize==dimensions && mode==VisionMode.MOTION}
                        val reading=OpticalAnalysis.analyze(sample,prior,time-opticalTime)
                        opticalPrevious=sample;opticalTime=time;opticalEpoch=version;opticalSize=dimensions
                        reading
                    }else null
                    val color=bitmap.getPixel(bitmap.width/2,bitmap.height/2)
                    val hex=String.format(Locale.ROOT,"#%06X",color and 0xFFFFFF)
                    val targets=objects.mapIndexed {i,obj->HudTarget(obj.box,obj.label,"%.0f %%".format(Locale.ROOT,obj.confidence*100),key="object:$i")} +
                        blocks.mapIndexed {i,block->HudTarget(block.box,block.value.orEmpty().replace('\n',' ').take(80),"OCR",key="text:$i")}
                    runOnUiThread {
                        if(version==epoch.get() && active && tool==Tool.VISION){
                            hud.targets=targets
                            metric.text=when(mode){
                                VisionMode.OBJECTS->objects.size.toString()
                                VisionMode.MOTION->optical?.motionPixels?.let {"%.1f px".format(Locale.ROOT,it)} ?: "—"
                                VisionMode.SPATIAL->frame.spatial?.let {"%.2f m".format(Locale.ROOT,it.rangeMetres)} ?: "—"
                                VisionMode.MATERIAL->materials.firstOrNull()?.first ?: "—"
                            }
                            subtitle.text=when(mode){
                                VisionMode.OBJECTS->"objekty · ${blocks.size} textových bloků"
                                VisionMode.MOTION->"posun obrazu mezi snímky"
                                VisionMode.SPATIAL->frame.spatial?.source ?: "čekám na platný AR zásah"
                                VisionMode.MATERIAL->"vizuální klasifikace · model ML Kit"
                            }
                            rows.removeAllViews()
                            if(mode==VisionMode.SPATIAL) {
                                rows.addView(text(frame.spatial?.horizontalSpanMetres?.let {"Úsečka mezi 40–60 % šířky obrazu: %.2f m".format(Locale.ROOT,it)} ?: "Úsečka nedostupná · oba body musí ležet na stejné sledované rovině.",14f,ink,true))
                            }else{
                                rows.addView(text("Barva středu: $hex",14f,ink,true))
                                if(mode==VisionMode.MATERIAL){
                                    if(materials.isEmpty())rows.addView(text("Žádný podporovaný kandidát nad prahem modelu.",13f,muted))
                                    else materials.forEach {(label,score)->rows.addView(text("$label · skóre %.0f %%".format(Locale.ROOT,score*100),13f,ink,true))}
                                }
                                optical?.let {reading->
                                    rows.addView(text("Jas: %.0f / 255 · kontrast: %.1f".format(Locale.ROOT,reading.brightness,reading.contrast),12f,muted))
                                    if(mode==VisionMode.MOTION)rows.addView(text(if(reading.motionPixels!=null && reading.elapsed!=null)"Posun obrazu: %.1f px/s".format(Locale.ROOT,reading.motionPixels!!/reading.elapsed!!)else "Posun nedostupný · čekám na dostatečně výrazný a stabilní detail.",13f,ink))
                                }
                            }
                            blocks.take(12).forEach {block->rows.addView(text(block.value.orEmpty().take(500),13f,ink).apply {setTextIsSelectable(true)})}
                            if(mode!=VisionMode.SPATIAL)setStatus("VISION LAB · lokální analýza")
                        }
                    }
                } else {
                    val detections=vision.vehicles(bitmap,animals=currentTool==Tool.NATURE)
                    if(version!=epoch.get())return@execute
                    val vehicles=detections.map { it.copy(ground=if(MotionClasses.groundEligible(it.label,groundBirds))groundMapping?.invoke(it.box.foot)else null) }
                    val tracked=tracker.update(vehicles,time,scaleReady=groundMapping!=null)
                    if(version!=epoch.get()){tracker.reset();airMotion.reset();return@execute}
                    val air=if(isAir)airMotion.update(tracked,time,frame.bearing,distances,stationaryGate.ready(SystemClock.elapsedRealtime()/1000.0))else emptyMap()
                    if(currentTool==Tool.SPEED)pendingPlate.getAndSet(null)?.let { request ->
                        val target=tracked.firstOrNull {it.id==request.second && MotionClasses.normalized(it.vehicle.label) in setOf("car","truck","bus","motorcycle")}
                        if(request.first==version && target!=null && plateBusy.compareAndSet(false,true)) {
                            try {plateReaderDelegate.value.read(bitmap,target.vehicle.box) { result ->
                                plateBusy.set(false)
                                runOnUiThread {
                                    if(active && tool==Tool.SPEED && epoch.get()==version && target.id in trafficIds) {
                                        val value=result.getOrNull()
                                        plateRead=value?.let {Triple(version,target.id,it)}
                                        Toast.makeText(this,when {result.isFailure->"OCR selhalo";value==null->"SPZ není čitelná; přibliž vozidlo";else->"Kandidát SPZ: $value · ověř klepnutím na řádek"},Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }} catch(_:Exception){plateBusy.set(false)}
                        } else runOnUiThread {if(active && epoch.get()==version)Toast.makeText(this,"Stopa již není dostupná nebo OCR pracuje",Toast.LENGTH_SHORT).show()}
                    }
                    diagnostics.result(detections.size,SystemClock.elapsedRealtime()-now)
                    runOnUiThread { if(version==epoch.get() && active){if(currentTool==Tool.NATURE){val safeAir=if(isAir && !stationaryGate.ready(SystemClock.elapsedRealtime()/1000.0))tracked.filter {it.vehicle.label=="bird"}.associate {it.id to AirResult(state=AirState.FIX_PHONE)}else air;applyAnimals(tracked,safeAir,time)}else applyVehicles(tracked,time)} }
                }
            } catch(e: Exception) {visionFailure(e,version,currentTool)}
            catch(e: LinkageError) {visionFailure(e,version,currentTool)}
            finally {frame.close();inferenceBusy.set(false)}
        }
    }
    private fun visionFailure(error: Throwable,version: Int,currentTool: Tool) {
        if(version!=epoch.get())return
        diagnostics.failure("${error.javaClass.simpleName}: ${error.message.orEmpty()}")
        Log.e("VeloScopeVision","Analýza selhala",error)
        runOnUiThread {
            if(version!=epoch.get() || !active)return@runOnUiThread
            hud.targets=emptyList()
            if(currentTool==Tool.SPEED || currentTool==Tool.NATURE){detectorFault=true;clearSpeedReadout();updateMeasurementHint("Chyba detektoru","Otevři Diagnostiku měření pro konkrétní příčinu.")}
            else if(currentTool==Tool.VISION){rows.removeAllViews();metric.text="—";subtitle.text="Analýza selhala";setStatus("Vision Lab · analýza selhala, další snímek zkusím automaticky.")}
            else setStatus("Čtení štítků selhalo. Zkus lepší světlo nebo aplikaci obnovit.")
        }
    }
    private fun key(raw: String,format: String)="$format\u0000$raw"
    private fun applyCodes(codes: List<CodeHit>) {
        var changed=false
        val newRecords=mutableListOf<SavedScan>()
        hud.targets=codes.mapIndexed {index,code->
            val raw=code.value?.takeIf { it.isNotBlank() && it.length<=4096 }
            if(raw!=null && key(raw,code.format) !in scans && scans.size<5000) {
                val scan=SavedScan(raw,code.format,Instant.now().toString());scans[key(raw,code.format)]=scan;newRecords.add(scan);changed=true
            }
            val gtin=raw?.let {foodRetailCode(it,code.format)}
            HudTarget(code.box,gtin?.let {foodNames[it]} ?: if(raw==null)"${code.format} · ?"else "${code.format} · ${raw.takeLast(10)}",raw?.replace('\u001d','|')?.take(36) ?: "Přibliž štítek nebo uprav světlo",key="label:$index:$raw")
        }
        hud.targetTime=SystemClock.elapsedRealtime();hud.invalidate()
        metric.text="${scans.size}";subtitle.text="unikátních kódů · ${codes.count { it.value!=null }} v záběru"
        if(changed) { persistence.execute {try {store.saveScans(newRecords)} catch(_:Exception){setStatus("Skeny jsou v paměti, ale nejdou uložit. Exportuj CSV a zkontroluj volné místo.")}};renderScanRows();hud.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
        maybeLookupFood(codes)
        setStatus(if(scans.size>=5000)"Evidence je plná (5 000). Exportuj ji a založ novou." else "Celý záběr · ${codes.size} označených štítků · offline čtení")
    }
    private fun foodRetailCode(raw: String,format: String): String? {
        val expected=when(format) {"EAN-8","UPC-E"->8;"EAN-13"->13;"UPC-A"->12;else->return null}
        return if(raw.length==expected)Labels.gtinFromScan(raw,format)else null
    }

    private fun maybeLookupFood(codes: List<CodeHit>) {
        if(!autoFood) {
            val preferences=getSharedPreferences("catalog_options",MODE_PRIVATE)
            if(!preferences.contains("auto_food") && !foodConsentPromptOpen && active &&
                codes.any {hit->hit.value?.let {foodRetailCode(it,hit.format)}!=null}) {
                foodConsentPromptOpen=true
                fun saveChoice(enabled: Boolean) {
                    preferences.edit().putBoolean("auto_food",enabled).apply()
                    autoFood=enabled;foodConsentEpoch.incrementAndGet();foodAttempts.clear()
                    if(active && tool==Tool.SCAN && !isDestroyed){renderTool();if(enabled)maybeLookupFood(codes)}
                }
                AlertDialog.Builder(this).setTitle("Informace o zboží automaticky")
                    .setMessage("Pro dohledání složení a výživových údajů se veřejnému katalogu Open Food Facts odesílá pouze EAN/UPC, nikoli fotografie. Offline skenování funguje i bez tohoto souhlasu.")
                    .setPositiveButton("Povolit"){_,_->saveChoice(true)}
                    .setNegativeButton("Pouze offline"){_,_->saveChoice(false)}
                    .setOnCancelListener {saveChoice(false)}
                    .setOnDismissListener {foodConsentPromptOpen=false}
                    .show()
            }
            return
        }
        if(autoFoodBusy || lookupBusy)return
        val now=SystemClock.elapsedRealtime()
        if(now<nextFoodLookup)return
        val gtin=codes.asSequence().mapNotNull {hit->hit.value?.let {foodRetailCode(it,hit.format)}}
            .firstOrNull {(foodAttempts[it] ?: Long.MIN_VALUE)<now} ?: return
        if(foodAttempts.size>=300)foodAttempts.remove(foodAttempts.keys.first())
        foodAttempts[gtin]=now+300_000
        nextFoodLookup=now+2000
        val consent=foodConsentEpoch.get()
        autoFoodBusy=true;foodStatus?.text="Hledám potravinu podle EAN ${gtin}…"
        network.execute {
            val result=runCatching {
                val cached=store.get("product",gtin)
                if(consent!=foodConsentEpoch.get() || !active || tool!=Tool.SCAN)return@runCatching cached
                if(FoodProduct.hasFreshLookup(cached)) {
                    cached
                } else {
                    val current=RemoteData.product(gtin)
                    if(current!=null && consent==foodConsentEpoch.get()){
                        current.put("food_lookup_completed",true);store.put("product",gtin,current)
                    }
                    current
                }
            }
            runOnUiThread {
                autoFoodBusy=false
                if(isDestroyed || tool!=Tool.SCAN || !autoFood || consent!=foodConsentEpoch.get())return@runOnUiThread
                val product=result.getOrNull()
                product?.optString("name")?.takeIf {it.isNotBlank()}?.let {foodNames[gtin]=it}
                foodStatus?.text=when {
                    result.isFailure -> "Katalog není dostupný. Uložené údaje zůstávají."
                    product==null -> "EAN ${gtin} se nepodařilo dohledat; uložené údaje zůstávají."
                    foodNames[gtin]!=null -> "Nalezeno: ${foodNames[gtin]}. Klepni na výsledek pro údaje."
                    else -> "EAN nalezen, ale katalog nemá potvrzený název."
                }
                if(product!=null)renderScanRows()
            }
        }
    }

    private fun renderScanRows() {
        rows.removeAllViews()
        if(scans.isEmpty())rows.addView(text("Zamiř na několik štítků.\nVýsledky se uloží do telefonu.",12f,muted))
        scans.values.toList().takeLast(10).reversed().forEach { scan ->
            val row=stack().apply {setPadding(dp(12),dp(12),dp(12),dp(12));background=Studio.row(this@MainActivity);isClickable=true;isFocusable=true;setOnClickListener {showLabel(scan)}}
            val gtin=foodRetailCode(scan.raw,scan.format)
            val named=gtin?.let {code->
                foodNames[code] ?: store.get("product",code)?.optString("name")?.takeIf {it.isNotBlank()}
            }
            if(named!=null) {
                foodNames[gtin]=named
                row.addView(text(named,15f,ink,true))
                row.setOnClickListener {productCard(gtin,scan,verifiedGtin=true)}
                addGap(row,5)
            }
            row.addView(text(scan.format,9f,purple,true));addGap(row,5);row.addView(mono(scan.raw.replace('\u001d','|').take(50),12f))
            rows.addView(row,LinearLayout.LayoutParams(-1,-2))
        }
    }
    private fun applyVehicles(vehicles: List<TrackedVehicle>,time: Double) {
        detectorFault=false
        diagnostics.measurements(vehicles,time,metricReady)
        trafficIds=if(tool==Tool.SPEED)vehicles.map {it.id}.toSet() else emptySet()
        if(plateRead?.let {it.first!=epoch.get() || it.second !in trafficIds}==true)plateRead=null
        fun plate(t: TrackedVehicle)=plateRead?.takeIf {it.second==t.id}?.third
        fun readout(t: TrackedVehicle)=if(tool==Tool.NATURE && !MotionClasses.groundEligible(t.vehicle.label,birdsOnGround))"ZVOL LET / ZEMĚ"else t.speedKmh?.let {"≈ %.1f km/h".format(Locale.ROOT,it)} ?: t.state.short
        hud.targets=vehicles.map { t -> HudTarget(t.vehicle.box,"${if(tool==Tool.NATURE)MotionClasses.name(t.vehicle.label)+" "else ""}#${t.id} ${readout(t)}","${plate(t)?.let {"SPZ? $it · "} ?: ""}${MotionClasses.name(t.vehicle.label)} · ${(t.vehicle.confidence*100).roundToInt()} % detekce",key="motion-${t.id}",groundAvailable=if(metricReady && MotionClasses.groundEligible(t.vehicle.label,birdsOnGround))t.vehicle.ground!=null else null) }
        hud.targetTime=SystemClock.elapsedRealtime();hud.invalidate();metric.text="${vehicles.size}"
        subtitle.text="${vehicles.count { it.speedKmh!=null }} s odhadem rychlosti"
        bindTrackRows(vehicles,if(tool==Tool.NATURE)"Zatím bez zvířete. Zkus větší objekt v dobrém světle; drobného vzdáleného ptáka model nemusí zachytit."else "Zatím bez detekce. Zkus osobu nebo auto blíž, celé v záběru a za dobrého světla.") {row,t->
            rowText(row,0,"#${t.id}  ${readout(t)}")
            rowText(row,1,"${MotionClasses.name(t.vehicle.label)} · ${t.samples}/${t.requiredSamples} poloh · %.1f s${if(t.lowFps)" · nízké FPS"else ""}".format(Locale.ROOT,t.spanSeconds))
            rowText(row,2,if(t.speedKmh!=null)""else if(tool==Tool.NATURE && !MotionClasses.groundEligible(t.vehicle.label,birdsOnGround))"Pro ptáka v letu zvol Let. Měření na zemi vyžaduje potvrzení níže."else t.state.explanation)
            if(tool==Tool.NATURE){row.isFocusable=true;row.contentDescription="Informace: ${MotionClasses.name(t.vehicle.label)} #${t.id}";row.setOnClickListener {showAnimal(t.vehicle.label,t.vehicle.confidence,t.id,readout(t))}}
            else if(MotionClasses.normalized(t.vehicle.label) in setOf("car","truck","bus","motorcycle")) {
                val detail=(row.getChildAt(2) as TextView).text.toString()
                rowText(row,2,listOf(detail,plate(t)?.let {"SPZ? $it · ověř klepnutím"} ?: "Klepni pro čtení SPZ").filter {it.isNotBlank()}.joinToString("\n"))
                row.isFocusable=true;row.contentDescription="Čtení SPZ vozidla #${t.id}";row.setOnClickListener {showPlate(t.id)}
            } else {row.setOnClickListener(null);row.isClickable=false;row.isFocusable=false;row.contentDescription=null}
        }
        vehicles.forEach {t->
            if(tool==Tool.SPEED && t.speedKmh!=null && time-(lastSpeedSaved[t.id] ?: Double.NEGATIVE_INFINITY)>=1 && speedRows.size<5000) {
                lastSpeedSaved[t.id]=time
                speedRows.add(arrayOf(Instant.now().toString(),t.id.toString(),t.vehicle.label,"%.2f".format(Locale.ROOT,t.speedKmh),if(moving)"ar_automaticky_experimentalni" else "pevna_kamera",t.samples.toString()))
            }
        }
        if(tool==Tool.NATURE && vehicles.isNotEmpty() && vehicles.all {!MotionClasses.groundEligible(it.vehicle.label,birdsOnGround)}) {
            updateMeasurementHint("Pták · vyber způsob měření","Pro let zvol Let. Jen při skutečném kontaktu se zemí potvrď možnost Ptáci na zemi.")
            return
        }
        if(!metricReady || hud.mapping==null) {
            updateMeasurementHint()
            return
        }
        val eligible=vehicles.filter {MotionClasses.groundEligible(it.vehicle.label,birdsOnGround)}
        val phase=GroundPhase.tracks(eligible.map {it.state})
        val detail=when(phase) {
            GroundPhase.READY -> "Zamiř na objekt s viditelným bodem dotyku se zemí uvnitř fialové plochy."
            GroundPhase.MEASURED -> "${eligible.count {it.speedKmh!=null}} z ${eligible.size} stop s orientačním odhadem."
            GroundPhase.OUTSIDE -> "Oranžový bod je mimo fialovou plochu. Uprav záběr nebo zaměř zem v trase."
            GroundPhase.AMBIGUOUS -> SpeedState.AMBIGUOUS.explanation
            GroundPhase.UNSTABLE -> SpeedState.UNSTABLE.explanation
            else -> {
                val track=eligible.filter {it.state==SpeedState.COLLECTING}.maxByOrNull {
                    it.samples.toDouble()/it.requiredSamples.coerceAtLeast(1)
                }
                track?.let {"#${it.id} · ${it.samples}/${it.requiredSamples} poloh${if(it.lowFps)" · nízké FPS" else ""}."}
                    ?: SpeedState.COLLECTING.explanation
            }
        }
        updateMeasurementHint(phase.caption,detail,phase)
    }
    private fun showPlate(id: Int) {
        if(id !in trafficIds || !active || tool!=Tool.SPEED)return
        val version=epoch.get()
        val candidate=plateRead?.takeIf {it.first==version && it.second==id}?.third
        if(candidate==null) {
            if(plateBusy.get()){Toast.makeText(this,"OCR právě pracuje",Toast.LENGTH_SHORT).show();return}
            pendingPlate.set(version to id)
            Toast.makeText(this,"Zamiř na čitelnou SPZ vybraného vozidla",Toast.LENGTH_SHORT).show()
            return
        }
        val form=detailForm()
        form.addView(text("OCR může zaměnit znaky. Ověř celý údaj podle skutečného vozidla. Do webu se nepřenáší obraz; značku vložíš sám.",12f,muted))
        val field=input("Registrační značka",candidate);form.addView(field)
        fun open(url: String){
            val plate=PlateFormat.candidate(listOf(field.text.toString()))
            if(plate==null){field.error="Ověř běžnou českou sedmimístnou SPZ";return}
            try {
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(url)))
                getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("SPZ",plate))
                Toast.makeText(this,"SPZ zkopírována; vlož ji do vyhledávání",Toast.LENGTH_SHORT).show()
            } catch(_:android.content.ActivityNotFoundException){field.error="Chybí webový prohlížeč"}
        }
        form.addView(button("Policie ČR · pátrání"){open("https://policie.gov.cz/patrani-vozidla")})
        form.addView(button("RZ Info · veřejné údaje"){open("https://rzinfo.cz/")})
        AlertDialog.Builder(this).setTitle("Ověření SPZ").setView(ScrollView(this).apply {addView(form)})
            .setNeutralButton("Číst znovu"){_,_->plateRead=null;if(!plateBusy.get())pendingPlate.set(version to id)}
            .setPositiveButton("Zavřít",null).show()
    }
    private fun rowText(row: LinearLayout,index: Int,value: String) {
        val view=row.getChildAt(index) as TextView
        if(view.text.toString()!=value)view.text=value
        view.visibility=if(value.isBlank())View.GONE else View.VISIBLE
    }
    private fun bindTrackRows(items: List<TrackedVehicle>,empty: String,bind: (LinearLayout,TrackedVehicle)->Unit) {
        val ordered=items.sortedBy {it.id};val keys=ordered.map {"track-row-${it.id}"}.toSet()
        for(i in rows.childCount-1 downTo 0)if(rows.getChildAt(i).tag !in keys)rows.removeViewAt(i)
        if(ordered.isEmpty()) {
            if(rows.childCount==0)rows.addView(text(empty,12f,muted).apply {tag="empty-tracks"})
            return
        }
        ordered.forEachIndexed {index,item->
            val key="track-row-${item.id}"
            val row=rows.findViewWithTag<LinearLayout>(key) ?: stack().apply {
                tag=key;minimumHeight=dp(64);setPadding(dp(4),dp(12),dp(4),dp(12));background=Studio.row(this@MainActivity)
                addView(mono("",14f));addView(text("",11f,muted).apply {setPadding(0,dp(4),0,0)});addView(text("",11f,muted).apply {setPadding(0,dp(4),0,0)})
                rows.addView(this,LinearLayout.LayoutParams(-1,-2))
            }
            if(rows.indexOfChild(row)!=index){rows.removeView(row);rows.addView(row,index)}
            bind(row,item)
        }
    }
    private fun resetNatureTracking() {
        airMotion.reset();airRanges.clear();latestAnimals=emptyList();latestAir=emptyMap();stationaryGate.reset()
    }
    private fun changeAnimalMode(air: Boolean) {
        if(animalAir==air)return
        epoch.incrementAndGet();feed.stop();ar?.stop();animalAir=air;paused=false;resetNatureTracking();invalidateCalibration()
        diagnostics.clear();lastScheduled=0;hud.mapping=null;hud.bitmap=null;renderTool();startCamera()
    }
    private fun renderNatureModes() {
        val modes=LinearLayout(this).apply {isBaselineAligned=false;gravity=Gravity.CENTER_VERTICAL}
        modes.addView(modeButton("Země",!animalAir){changeAnimalMode(false)},LinearLayout.LayoutParams(0,-2,1f).apply {rightMargin=dp(6)})
        modes.addView(modeButton("Let",animalAir){changeAnimalMode(true)},LinearLayout.LayoutParams(0,-2,1f))
        inspector.addView(modes);addGap(inspector,10)
    }
    private fun renderAirPanel() {
        measurementHint=text("",12f,purple,true).apply {contentDescription="Stav měření";setPadding(dp(12),dp(10),dp(12),dp(10));background=Studio.row(this@MainActivity)}
        inspector.addView(measurementHint);addGap(inspector,10)
        section(inspector,"Ptáci · klepni pro vzdálenost a informace");inspector.addView(rows);addGap(inspector,10)
        inspector.addView(button("Podmínky měření letu"){AlertDialog.Builder(this).setTitle("Let · pevný telefon").setMessage("Telefon musí stát na pevné opoře, při letu s ním neotáčej. Každý pták má vlastní vzdálenost, kterou zadáš v jeho kartě. Bez ní ukážu jen °/s. Odhad km/h je pouze příčná složka; pohyb k tobě nebo od tebe z něj nezjistíš. Vzdálenost průběžně ověřuj. Optika je odhadnutá z údajů kamery, jen při 1×; chybná vzdálenost přímo zkreslí km/h. IMU nezachytí každý posun telefonu.").setPositiveButton("Zavřít",null).show()})
        addGap(inspector,10);inspector.addView(button("Offline atlas · 10 kategorií"){animalCatalog()})
        addGap(inspector,8);inspector.addView(button("Diagnostika měření"){diagnosticsDialog()})
        updateAirHint()
    }
    private fun updateAirHint(title: String?=null,detail: String?=null) {
        if(!flying)return
        val stable=stationaryGate.ready(SystemClock.elapsedRealtime()/1000.0)
        val headline=title ?: when {
            paused->"Analýza pozastavena"
            !stable->"Upevni telefon · čekám na klid senzorů"
            latestAir.values.any {it.transverseKmh!=null}->"Let · odhad příčné rychlosti"
            latestAir.values.any {it.angularDegrees!=null}->"Let · úhlový pohyb °/s"
            latestAir.values.any {it.state==AirState.NEEDS_OPTICS}->"Pro odhad letu potřebuji optiku při 1×"
            latestAir.isNotEmpty()->"Sleduji ptáky · sbírám stopu"
            else->"Let · čekám na ptáka"
        }
        val explanation=detail ?: when {
            paused->"Pokračuj tlačítkem přehrávání."
            !stable->"Pevná opora, neotáčej za ptákem. Potřebuji gyroskop i lineární akcelerometr; rozpoznávání na nich nezávisí."
            latestAir.values.any {it.transverseKmh!=null}->AirState.ESTIMATE.detail
            latestAir.values.any {it.state==AirState.NEEDS_OPTICS}->AirState.NEEDS_OPTICS.detail
            else->"V kartě ptáka zadej skutečnou vzdálenost. Malé a vzdálené ptáky nemusí model rozpoznat; konkrétní druh neurčuje."
        }
        measurementHint?.text="$headline\n$explanation";hud.measurementNote=headline;hud.postInvalidate();setStatus(explanation)
    }
    private fun applyAnimals(animals: List<TrackedVehicle>,air: Map<Int,AirResult>,time: Double) {
        latestAnimals=animals;latestAir=air
        airRanges.keys.retainAll(animals.map {it.id}.toSet())
        if(!flying)applyVehicles(animals,time)else {
            fun value(t: TrackedVehicle): String {
                val a=air[t.id] ?: return "ZVOL ZEMĚ"
                return a.transverseKmh?.let {"≈ %.1f km/h příčně".format(Locale.ROOT,it)}
                    ?: a.angularDegrees?.let {"%.1f °/s · bez km/h".format(Locale.ROOT,it)} ?: a.state.short
            }
            hud.targets=animals.map {t->HudTarget(t.vehicle.box,"${MotionClasses.name(t.vehicle.label)} #${t.id} ${value(t)}","Druh / plemeno neurčeno",key="animal-${t.id}")}
            hud.targetTime=SystemClock.elapsedRealtime();hud.invalidate();metric.text="${animals.size}"
            subtitle.text="${air.values.count {it.transverseKmh!=null}} s odhadem příčné rychlosti · klepni pro detail"
            bindTrackRows(animals,"Zatím bez zvířete. Model potřebuje dostatečně velký a ostrý objekt v obrazu.") {row,t->
                val a=air[t.id]
                row.contentDescription="Informace: ${MotionClasses.name(t.vehicle.label)} #${t.id}";row.isFocusable=true
                row.setOnClickListener {showAnimal(t.vehicle.label,t.vehicle.confidence,t.id,value(t))}
                rowText(row,0,"${MotionClasses.name(t.vehicle.label)} #${t.id} · ${value(t)}")
                rowText(row,1,if(a==null)"Pozemní zvíře měř v režimu Země."else "${a.samples} poloh · %.1f s · ${airRanges[t.id]?.let {"zadáno $it m"} ?: "vzdálenost nezadána"}".format(Locale.ROOT,a.spanSeconds))
                rowText(row,2,if(a!=null && a.transverseKmh==null)a.state.detail else "")
            }
            updateAirHint()
        }
        animals.forEach {t->
            val a=air[t.id]
            if((t.speedKmh!=null || a?.angularDegrees!=null) && time-(lastSpeedSaved[t.id] ?: Double.NEGATIVE_INFINITY)>=1 && animalRows.size<5000) {
                lastSpeedSaved[t.id]=time
                fun number(n: Double?)=n?.let {"%.3f".format(Locale.ROOT,it)}.orEmpty()
                animalRows.add(arrayOf(Instant.now().toString(),t.id.toString(),t.vehicle.label,number(t.speedKmh),number(a?.transverseKmh),number(a?.angularDegrees),number(a?.rangeMetres),if(flying)"let_pricna_experimentalni_1x"else if(moving)"zem_ar"else "zem_rucni",(a?.samples ?: t.samples).toString()))
            }
        }
    }
    private fun animalCatalog() {
        AlertDialog.Builder(this).setTitle("Offline atlas · kategorie modelu").setItems(Animals.entries.map {it.name}.toTypedArray()) {_,index->showAnimal(Animals.entries[index].label)}.setNegativeButton("Zavřít",null).show()
    }
    private fun showAnimal(label: String,confidence: Double?=null,trackId: Int?=null,motion: String?=null) {
        val animal=Animals.find(label) ?: return
        val form=detailForm()
        section(form,"Odhad kategorie · offline")
        infoRow(form,"KATEGORIE",animal.name)
        confidence?.let {infoRow(form,"SKÓRE MODELU","${(it*100).roundToInt()} % · skóre kategorie, nikoli jistota konkrétního druhu")}
        infoRow(form,"URČENÍ",animal.identification)
        motion?.let {infoRow(form,"POHYB PŘI OTEVŘENÍ / STOPA #$trackId",it)}
        if(flying && label=="bird" && trackId!=null) {
            infoRow(form,"ZADANÁ VZDÁLENOST",airRanges[trackId]?.let {"$it m · zadaná ručně, nikoli změřená telefonem"} ?: "Nezadána · km/h nelze určit")
            form.addView(button("Vzdálenost ptáka #$trackId"){birdRangeDialog(trackId)})
        }
        addGap(form,12);section(form,"Obecné informace o kategorii")
        infoRow(form,"SKUPINA",animal.group);infoRow(form,"POTRAVA",animal.diet);infoRow(form,"POPIS",animal.description)
        infoRow(form,"ZDROJ OBECNÉ KARTY",animal.source)
        infoRow(form,"OMEZENÍ","Model může zaměnit objekt nebo ho minout. Neurčuje zdraví, majitele, hmotnost ani nejvyšší rychlost konkrétního jedince. Informace jsou uložené v APK.")
        AlertDialog.Builder(this).setTitle(animal.name.replaceFirstChar {it.titlecase(Locale.ROOT)}).setView(ScrollView(this).apply {addView(form)}).setPositiveButton("Zavřít",null).show()
    }
    private fun birdRangeDialog(id: Int) {
        val form=detailForm()
        form.addView(text("Skutečná přibližná vzdálenost od telefonu k ptákovi #$id v metrech. Platí jen pro tuto stopu, při přiblížení / vzdálení ji oprav. Bez ní zůstane pouze °/s. Nezadávej výšku nad zemí. Stejná vzdálenost se nepřenáší na jiné ptáky.",12f,muted))
        val distance=input("Vzdálenost 1–2 000 m",airRanges[id]?.toString().orEmpty(),true).apply {contentDescription="Vzdálenost ptáka v metrech"};form.addView(distance)
        val dialog=AlertDialog.Builder(this).setTitle("Pták #$id · vzdálenost").setView(ScrollView(this).apply {addView(form)}).setNegativeButton("Zrušit",null).setNeutralButton("Jen °/s"){_,_->airRanges.remove(id);epoch.incrementAndGet();airMotion.reset();latestAir=emptyMap();hud.targets=emptyList();clearSpeedReadout();updateAirHint()}.setPositiveButton("Použít",null).create()
        dialog.setOnShowListener {dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val metres=distance.text.toString().trim().replace(',','.').toDoubleOrNull()
            when {
                !flying || latestAnimals.none {it.id==id && it.vehicle.label=="bird"}->distance.error="Tato stopa už není v záběru. Vyber aktuálního ptáka."
                metres==null || !metres.isFinite() || metres !in 1.0..2000.0->distance.error="Zadej skutečnou vzdálenost 1–2 000 m."
                else->{airRanges[id]=metres;epoch.incrementAndGet();airMotion.reset();latestAir=emptyMap();hud.targets=emptyList();clearSpeedReadout();updateAirHint("Vzdálenost uložena · sbírám novou stopu","Pták #$id · zadáno $metres m. Výsledek bude odhad příčné rychlosti.");dialog.dismiss()}
            }
        }};dialog.show()
    }
    private fun groundCameraPhase()=GroundPhase.camera(
        paused,usingAr,if(usingAr)arHasScale else calibration!=null,hud.mapping!=null,
        if(usingAr)hud.planeOutline.size>=3 else calibration!=null
    )
    private fun updateMeasurementHint(title: String?=null,detail: String?=null,phase: GroundPhase?=null) {
        if(!measuring)return
        if(flying){updateAirHint(title,detail);return}
        if(calibrating){refreshCalibrationEditor();return}
        val state=phase ?: groundCameraPhase()
        groundPhase=state
        val headline=title ?: state.caption
        val explanation=detail ?: when(state) {
            GroundPhase.PAUSED -> "Pokračuj tlačítkem přehrávání."
            GroundPhase.AUTO_SEARCH -> arStatus
            GroundPhase.MANUAL_REQUIRED -> "Pro km/h zadej skutečné metry a vyber čtyři rohy."
            GroundPhase.ALIGNING -> "Čekám na propojení obrazu s analýzou. Rychlost teď neukazuju."
            GroundPhase.OUT_OF_FRAME -> "Namiř zpět na zaměřenou zem nebo vyber jinou plochu."
            else -> "Sleduj fialově vyznačenou plochu. Odhad se objeví po sběru platných poloh."
        }
        val color=when {
            detectorFault || state==GroundPhase.OUTSIDE || state==GroundPhase.OUT_OF_FRAME ||
                state==GroundPhase.UNSTABLE || state==GroundPhase.AMBIGUOUS -> 0xFFEAC696.toInt()
            state==GroundPhase.MEASURED || state==GroundPhase.READY -> Studio.green
            state==GroundPhase.PAUSED -> muted
            else -> purple
        }
        val combined="$headline\n$explanation"
        measurementHint?.let {if(it.text.toString()!=headline)it.text=headline;it.setTextColor(color)}
        hud.measurementNote=headline;hud.measurementColor=color
        hud.postInvalidate()
        setStatus(combined)
    }
    private fun diagnosticsDialog() {
        val report="VeloScope ${BuildConfig.VERSION_NAME} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\nAndroid ${android.os.Build.VERSION.RELEASE} / API ${android.os.Build.VERSION.SDK_INT}\nRežim: ${if(flying)"let / pevná kamera / odhad příčně"else if(usingAr)"automatická kalibrace / AR"else "pevná kamera"}\nStav AR: ${if(usingAr)arStatus else "nepoužívá se"}\nAR plochy: ${if(usingAr)ar?.diagnosticsText ?: "čekám" else "nepoužívá se"}\nKamera: ${if(latestCamera.running && !usingAr)"běží"else if(usingAr)"viz stav AR pod obrazem"else "čeká / není otevřená"}\nNáhled: ${latestCamera.preview}\nAnalýza: ${latestCamera.analysis}\nZarovnání nyní: ${if(hud.mapping!=null)"ano"else "ne"}\nMetrická plocha: ${if(!flying && (if(usingAr)metricReady else calibration!=null))"nastavena"else "chybí"}\n\n${diagnostics.snapshot().text()}\n\nPodporované objekty: ${if(tool==Tool.NATURE)Animals.entries.joinToString {it.name}else "osoba, jízdní kolo, auto, motocykl, autobus, nákladní auto"}. Když přibývají analýzy bez detekcí, zkus větší a lépe osvětlený objekt. Při chybě opiš její text."
        val view=text(report,13f).apply {setPadding(dp(22),dp(12),dp(22),dp(18));setTextIsSelectable(true)}
        AlertDialog.Builder(this).setTitle("Diagnostika měření").setView(ScrollView(this).apply {addView(view)}).setPositiveButton("Zavřít",null)
            .setNeutralButton("Kopírovat"){_,_->getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Diagnostika VeloScope",report));setStatus("Diagnostika zkopírována; neobsahuje snímky ani čárové kódy.")}.show()
    }
    private fun clearSpeedReadout() {if(measuring && ::rows.isInitialized){rows.removeAllViews();metric.text="—";subtitle.text="čekám na nové platné měření"}}
    private fun invalidateCalibration() {
        calibration=null;arHasScale=false;metricReady=false;groundPhase=null;detectorFault=false;calibrating=false;calibrationDraft=null;calibrationNotice=null
        pendingPlate.set(null);plateRead=null;trafficIds=emptySet()
        tracker.reset();airMotion.reset();airRanges.clear();latestAnimals=emptyList();latestAir=emptyMap();lastSpeedSaved.clear();clearSpeedReadout()
        if(::hud.isInitialized){hud.removeCallbacks(calibrationStabilityRefresh);hud.calibrationEditing=false;hud.corners=emptyList();hud.calibrationGrid=emptyList();hud.planeOutline=emptyList();hud.targets=emptyList();hud.pointMode=usingAr;updateMeasurementHint();hud.postInvalidate()}
    }
    private fun resetAutomaticCalibration() {
        if(!moving)return
        epoch.incrementAndGet();tracker.reset();arHasScale=false;metricReady=false;detectorFault=false;hud.targets=emptyList();hud.planeOutline=emptyList();clearSpeedReadout()
        arStatus="Zaměřuji znovu · zamiř na zem a pomalu telefonem pohybuj.";updateMeasurementHint();getAr().recalibrate();startCamera()
    }
    private fun calibrationDialog() {
        if(moving){AlertDialog.Builder(this).setTitle("Automatická kalibrace AR").setMessage("1. Zamiř na rovnou zem s viditelnou strukturou.\n2. Krátce a pomalu telefonem pohybuj.\n3. AR vyhledá stabilní rovinu a určí měřítko v metrech.\n\nOvěř fialově vyznačenou zem. Pokud je vybraná jiná plocha, klepni na správnou. Bez nalezené plochy se km/h nezobrazí. Pro offline AR musí být předem připravené Služby Google Play pro AR včetně profilu telefonu; první příprava může potřebovat internet.")
            .setPositiveButton("Zaměřit"){_,_->resetAutomaticCalibration()}.setNeutralButton("Ruční"){_,_->changeMotion(false);calibrationDialog()}.setNegativeButton("Zavřít",null).show();return}
        val form=stack().apply {setPadding(dp(22),dp(8),dp(22),0)}
        form.addView(text("Záložní kalibrace bez AR. Telefon upevni. Zadej skutečně změřenou šířku a délku obdélníku na rovné zemi. Potom tě provedu 4 rohy; body půjde přetáhnout s lupou. Poslední rozměry případně nahraď rozměry této plochy.",13f,muted))
        form.addView(text("ŠÍŘKA · metry",10f,purple,true))
        val width=input("Např. 2,5",if(calibrationWidth>0)calibrationWidth.toString()else "",true).apply {contentDescription="Šířka plochy"};form.addView(width)
        form.addView(text("DÉLKA · metry",10f,purple,true))
        val length=input("Např. 5",if(calibrationLength>0)calibrationLength.toString()else "",true).apply {contentDescription="Délka plochy"};form.addView(length)
        val dialog=AlertDialog.Builder(this).setTitle("Ruční kalibrace plochy").setView(ScrollView(this).apply {addView(form)}).setNegativeButton("Zrušit",null).setPositiveButton("Vybrat plochu",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val w=CalibrationDraft.parseDimension(width.text.toString());val l=CalibrationDraft.parseDimension(length.text.toString())
            if(w==null || w !in .5..100.0){width.error="Zadej skutečnou šířku 0,5–100 m.";return@setOnClickListener}
            if(l==null || l !in 1.0..200.0){length.error="Zadej skutečnou délku 1–200 m.";return@setOnClickListener}
            if(hud.mapping==null){width.error="Nejdřív povol kameru a počkej na zarovnání obrazu.";return@setOnClickListener}
            invalidateCalibration();epoch.incrementAndGet();calibrationWidth=w;calibrationLength=l;calibrationDraft=CalibrationDraft(w,l);calibrating=true;paused=false
            calibrationMotionAt=SystemClock.elapsedRealtime();hud.calibrationEditing=true;hud.pointMode=true;hud.selectedCorner=-1;renderTool();dialog.dismiss()
            hud.postDelayed(calibrationStabilityRefresh,850)
        } };dialog.show()
    }
    private fun renderCalibrationEditor() {
        calibrationQuality=text("",12f,purple,true).apply {contentDescription="Kontrola kalibrace";setPadding(dp(12),dp(10),dp(12),dp(10));background=Studio.row(this@MainActivity)}
        inspector.addView(calibrationQuality);addGap(inspector,8)
        inspector.addView(text("1 bližší levý → 2 bližší pravý → 3 vzdálenější pravý → 4 vzdálenější levý.\nPodrž prst pro lupu. Očíslované body přetáhni pro opravu; změny se použijí až tlačítkem Použít.",11f,muted));addGap(inspector,10)
        inspector.addView(button("Začít body znovu"){calibrationDraft?.clear();calibrationNotice=null;hud.selectedCorner=-1;refreshCalibrationEditor()})
    }
    private fun refreshCalibrationEditor() {
        val draft=calibrationDraft ?: return
        val assessment=draft.assess(hud.calibrationImageWidth,hud.calibrationImageHeight)
        val stable=SystemClock.elapsedRealtime()-calibrationMotionAt>=800
        val ready=assessment.usable && hud.mapping!=null && stable
        hud.corners=draft.points;hud.calibrationGrid=assessment.grid()
        val title=when{!stable->"Upevni telefon · čekám na klid";hud.mapping==null->"Čekám na zarovnání kamery";else->assessment.title}
        metric.text="${draft.points.size}/4";subtitle.text="Šířka ${draft.width} m · délka ${draft.length} m"
        val sensitivity=assessment.metresPerPixel?.let {"\nCitlivost obrazu: až %.1f cm / px analýzy (není údaj přesnosti km/h).".format(Locale.ROOT,it*100)}.orEmpty()
        calibrationQuality?.text=(calibrationNotice?.let {"$it\n"}.orEmpty())+title+"\n"+assessment.detail+sensitivity
        calibrationApply?.let {it.isEnabled=ready;it.alpha=if(ready)1f else .4f}
        calibrationUndo?.let {it.isEnabled=draft.points.isNotEmpty();it.alpha=if(it.isEnabled)1f else .4f}
        hud.measurementNote=if(draft.points.size<4)"${draft.points.size+1}/4 · ${CalibrationDraft.cornerNames[draft.points.size]}"else "Zkontroluj mřížku · potom Použít"
        hud.hint="PODRŽ PRST PRO LUPU · TÁHNI ZA OČÍSLOVANÉ ROHY";hud.invalidate();setStatus(title)
    }
    private fun finishCalibration() {
        val draft=calibrationDraft ?: return
        val assessment=draft.assess(hud.calibrationImageWidth,hud.calibrationImageHeight)
        if(!assessment.usable || hud.mapping==null || SystemClock.elapsedRealtime()-calibrationMotionAt<800){refreshCalibrationEditor();return}
        calibration=assessment.model;metricReady=true;calibrating=false;calibrationDraft=null;hud.calibrationEditing=false;hud.pointMode=false;hud.selectedCorner=-1;tracker.reset();epoch.incrementAndGet()
        getSharedPreferences("calibration",MODE_PRIVATE).edit().putString("width",draft.width.toString()).putString("length",draft.length.toString()).apply()
        hud.corners=emptyList();hud.calibrationGrid=emptyList();hud.planeOutline=calibration?.corners.orEmpty()
        renderTool();updateMeasurementHint("Kalibrace použita · telefon upevni","Měřím uvnitř vyznačené plochy. Změna zoomu nebo polohy vyžaduje novou kalibraci.")
    }
    override fun onSensorChanged(event: SensorEvent) {
        val magnitude=sqrt(event.values.take(3).sumOf { it.toDouble()*it })
        if(event.sensor.type==Sensor.TYPE_GYROSCOPE || event.sensor.type==Sensor.TYPE_LINEAR_ACCELERATION)
            stationaryGate.observe(event.sensor.type==Sensor.TYPE_GYROSCOPE,magnitude,SystemClock.elapsedRealtime()/1000.0)
        if(flying) {
            if((event.sensor.type==Sensor.TYPE_GYROSCOPE && magnitude>.025) || (event.sensor.type==Sensor.TYPE_LINEAR_ACCELERATION && magnitude>.35)) {
                airMotion.reset();if(latestAir.values.any {it.angularDegrees!=null}){hud.targets=emptyList();clearSpeedReadout()};latestAir=emptyMap();updateAirHint("Telefon se pohnul · rychlost pozastavena",AirState.FIX_PHONE.detail)
            }
            return
        }
        if(!measuring || moving || (calibration==null && !calibrating))return
        if((event.sensor.type==Sensor.TYPE_GYROSCOPE && magnitude>.12) || (event.sensor.type==Sensor.TYPE_LINEAR_ACCELERATION && magnitude>1.2)) {
            if(calibrating){calibrationMotionAt=SystemClock.elapsedRealtime();calibrationDraft?.clear();hud.selectedCorner=-1;calibrationNotice="Telefon se pohnul. Rozměry zůstaly, body vyber znovu.";refreshCalibrationEditor();hud.removeCallbacks(calibrationStabilityRefresh);hud.postDelayed(calibrationStabilityRefresh,850)}
            else {epoch.incrementAndGet();invalidateCalibration();updateMeasurementHint("Telefon se pohnul","Upevni ho v nové poloze a kalibruj plochu znovu.")}
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?,accuracy: Int)=Unit
    private fun setStatus(message: String) {
        runOnUiThread {
            if(::status.isInitialized && status.text.toString()!=message) {
                status.text=message
                status.contentDescription="Podrobný stav kamery: " + message.replace('\n',' ')
            }
        }
    }
    private fun input(hint: String,value: String="",decimal: Boolean=false)=EditText(this).apply {
        this.hint=hint;setText(value);textSize=14f;setTextColor(ink);setHintTextColor(muted);setSingleLine()
        setPadding(dp(12),dp(16),dp(12),dp(16));background=Studio.row(this@MainActivity)
        layoutParams=LinearLayout.LayoutParams(-1,-2).apply {bottomMargin=dp(8)}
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
        pendingCsv=if(tool==Tool.NATURE)buildString {
            appendLine(Labels.csv("cas_utc","stopa_id","kategorie","zem_odhad_kmh","let_pricna_odhad_kmh","uhlova_stupne_s","zadana_vzdalenost_m","rezim","pocet_vzorku"));animalRows.forEach {appendLine(Labels.csv(*it))}
        }else if(tool==Tool.SCAN)buildString {
            appendLine(Labels.csv("format","hodnota","prvni_sken_utc"));scans.values.forEach {appendLine(Labels.csv(it.format,it.raw,it.firstSeen))}
        } else buildString {appendLine(Labels.csv("cas_utc","stopa_id","trida","odhad_kmh","rezim","pocet_vzorku"));speedRows.forEach {appendLine(Labels.csv(*it))}}
        export.launch("VeloScope-${if(tool==Tool.SCAN)"skeny"else if(tool==Tool.NATURE)"zvirata"else "rychlost"}-${System.currentTimeMillis()}.csv")
    }
    private fun infoRow(parent: LinearLayout,label: String,value: String?) {
        val content=value?.takeIf {it.isNotBlank() && it!="null"}
        parent.addView(text(label,9f,muted,true).apply {letterSpacing=.07f;setPadding(0,dp(14),0,dp(6))})
        parent.addView(text(content ?: "Nezjištěno",14f,if(content==null)muted else ink).apply {setTextIsSelectable(true);setLineSpacing(dp(4).toFloat(),1f);setPadding(0,0,0,dp(13))})
        parent.addView(View(this).apply {setBackgroundColor(line)},LinearLayout.LayoutParams(-1,dp(1)))
    }
    private fun detailForm()=stack().apply {setPadding(dp(22),dp(10),dp(22),dp(20))}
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
        form.addView(button("Detail zboží",true) {productCard(catalogKey,verifiedGtin=gtin!=null)})
        if(Labels.normalizeVin(scan.raw)!=null) {addGap(form,8);form.addView(button("Prověřit VIN") {switchTool(Tool.VEHICLE);vehicleIdentifier?.setText(scan.raw)})}
        AlertDialog.Builder(this).setTitle("Detail etikety").setView(ScrollView(this).apply {addView(form)}).setPositiveButton("Zavřít",null).show()
    }
    private fun productCard(code: String,scan: SavedScan?=null,verifiedGtin: Boolean=false) {
        val form=detailForm();val local=store.get("catalog",code);val public=store.get("product",code);val prices=store.get("prices",code)
        var dialog: AlertDialog?=null
        if(scan!=null)form.addView(button("Původní etiketa"){showLabel(scan)})
        infoRow(form,"KÓD ZBOŽÍ",code)
        listOf("name" to "NÁZEV","brand" to "ZNAČKA","manufacturer" to "VÝROBCE","supplier" to "DODAVATEL","distribution" to "DISTRIBUCE").forEach { (key,title)->
            infoRow(form,title,local?.optString(key)?.takeIf { it.isNotBlank() } ?: public?.optString(key))
        }
        infoRow(form,"VELIKOST BALENÍ",public?.optString("quantity"))
        val language=public?.optString("ingredients_language").orEmpty()
        infoRow(form,if(language.isNotBlank() && language!="cs")"SLOŽENÍ · ${language.uppercase(Locale.ROOT)}" else "SLOŽENÍ",
            public?.optString("ingredients"))
        val nutrition=public?.optJSONObject("nutrition")
        val modifiers=public?.optJSONObject("nutrition_modifiers")
        val basis=public?.optString("nutrition_basis")?.takeIf {it.isNotBlank()} ?: "100 g / 100 ml"
        val fmt=java.text.NumberFormat.getNumberInstance(Locale.forLanguageTag("cs-CZ")).apply {maximumFractionDigits=4}
        fun amount(key: String,unit: String): String? =
            (nutrition?.opt(key) as? Number)?.toDouble()?.takeIf {it.isFinite() && it>=0}?.let {"${modifiers?.optString(key).orEmpty()}${fmt.format(it)} $unit"}
        val labels=listOf(
            "Tuky" to "fat_g","z toho nasycené" to "saturated_fat_g","Sacharidy" to "carbohydrates_g",
            "z toho cukry" to "sugars_g","Bílkoviny" to "protein_g","Vláknina" to "fiber_g","Sůl" to "salt_g"
        )
        val energy=listOfNotNull(amount("energy_kj","kJ"),amount("energy_kcal","kcal")).joinToString(" / ").ifBlank {"Neuvedeno"}
        val facts=if(nutrition==null || nutrition.length()==0)null else (listOf("Energie: $energy")+
            labels.map {(label,key)->"$label: ${amount(key,"g") ?: "Neuvedeno"}"}).joinToString("\n")
        infoRow(form,"VÝŽIVOVÉ ÚDAJE · NA $basis",facts)
        if(public!=null)infoRow(form,"OVĚŘ NA OBALU","Open Food Facts je komunitní katalog. Receptura se může změnit; při alergii se řiď obalem výrobce.")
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
        fun validLookup(): Boolean {
            if(lookupBusy || autoFoodBusy){note.text="Jiný dotaz právě běží.";return false}
            if(!verifiedGtin || !FoodProduct.validCode(code)){
                note.text="Online lze dohledat jen ověřený kód zboží GTIN/EAN. Tento štítek zůstává místní.";return false
            }
            return true
        }
        fun refreshCard(message: String) {
            lookupBusy=false
            if(isDestroyed || dialog?.isShowing!=true)return
            note.text=message
            if(message.isEmpty()){dialog?.dismiss();productCard(code,scan,verifiedGtin)}
        }
        form.addView(button("Dohledat složení a makra",true) {
            if(!validLookup())return@button
            lookupBusy=true;note.text="Hledám přesný EAN v Open Food Facts…"
            network.execute {
                val result=runCatching {
                    RemoteData.product(code)?.also {p->p.put("food_lookup_completed",true);store.put("product",code,p)}
                }
                runOnUiThread {
                    result.getOrNull()?.optString("name")?.takeIf {it.isNotBlank()}?.let {foodNames[code]=it}
                    if(!isDestroyed && active && tool==Tool.SCAN && result.getOrNull()!=null)renderScanRows()
                    refreshCard(when {
                        result.isFailure -> "Katalog nelze načíst. Uložené údaje zůstaly zachovány."
                        result.getOrNull()==null -> "Tento EAN v katalogu není. Údaje zůstávají neznámé."
                        else -> ""
                    })
                }
            }
        })
        addGap(form,6)
        form.addView(button("Načíst cenová hlášení") {
            if(!validLookup())return@button
            lookupBusy=true;note.text="Načítám jednotlivá cenová hlášení…"
            network.execute {
                val result=runCatching {store.put("prices",code,RemoteData.prices(code))}
                runOnUiThread {refreshCard(if(result.isSuccess)"" else "Cenový zdroj není dostupný. Uložené ceny zůstaly zachovány.")}
            }
        })
        addGap(form,8);form.addView(note)
        infoRow(form,"DATA A LICENCE","Open Food Facts / Open Prices · ODbL · komunitní data")
        dialog=AlertDialog.Builder(this).setTitle("Detail zboží").setView(ScrollView(this).apply {addView(form)}).setPositiveButton("Zavřít",null).show()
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
        vehicleResult=text("Zadej VIN nebo SPZ výše.\n\nTechnické údaje  ·  STK  ·  nájezd  ·  historie\n\nKonektor čeká na připojení datového zdroje. Uložené výpisy lze číst i bez internetu.",14f,muted).also {it.setTextIsSelectable(true);vehicleMain.addView(it)}
        addGap(inspector,18);inspector.addView(vehicleMain)
        status.text="Vozidlo: údaje z připojeného systému / uložené výpisy"
        hud.bitmap=null
        addGap(inspector,12);inspector.addView(button("O konektoru") {AlertDialog.Builder(this).setTitle("Vozidla").setMessage("Konektor přijímá VIN nebo SPZ. Výpis může obsahovat technické údaje, STK, nájezd, události a vlastnictví podle dostupnosti zdroje. Přístup k Cebia ani státním registrům není součástí APK.").setPositiveButton("Rozumím",null).show()})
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
