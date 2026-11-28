package io.github.xeno_hf.rex

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import rx.defs.BuiltinDefs
import rx.defs.ChannelRegistry
import rx.defs.Loga
import rx.session.DecodedLayout
import io.github.xeno_hf.rex.ui.DerivedChannels

import rx.protocol.Frame

import rx.session.LogReplayTransport
import rx.session.LogaValueSource
import rx.session.Presets
import rx.session.Recorder
import rx.protocol.DashFn
import rx.session.Session
import rx.session.SessionListener
import rx.session.SessionState
import rx.session.UplinkLink
import rx.session.WallClock
import io.github.xeno_hf.rex.Fs.nameWithoutExtension
import io.github.xeno_hf.rex.res.R
import io.github.xeno_hf.rex.ui.Strings
import io.github.xeno_hf.rex.ui.ThemeChoice

/** ä¸€è¼ªå³æ™‚è³‡æ–™ã€‚ */
class Live(val layout: DecodedLayout, val raw: LongArray, val tNanos: Long, val seq: Long) {
    fun v(absid: Int): Double? = layout.physical(absid, raw)
}

/** ç’°å½¢ç·©è¡ï¼šç¤ºæ³¢å™¨ç”¨ï¼ˆæœ€è¿‘ [capacity] è¼ªï¼‰ã€‚ */
class History(val capacity: Int = 1200) {
    private val lock = SynchronizedObject()
    private val t = LongArray(capacity)
    private val rows = arrayOfNulls<LongArray>(capacity)
    private var head = 0
    var size = 0; private set

    fun add(tn: Long, raw: LongArray) = synchronized(lock) {
        t[head] = tn; rows[head] = raw; head = (head + 1) % capacity
        if (size < capacity) size++
    }

    fun clear() = synchronized(lock) { size = 0; head = 0 }

    /** ç”±èˆŠåˆ°æ–°å›žå‚³ (t, raw)ã€‚ */
    fun snapshot(): List<Pair<Long, LongArray>> = tail(size)

    /** æœ€è¿‘ [n] è¼ªï¼Œç”±èˆŠåˆ°æ–°ã€‚ */
    fun tail(n: Int): List<Pair<Long, LongArray>> = synchronized(lock) {
        val m = minOf(n, size)
        (0 until m).map { k -> val i = (head - m + k + capacity) % capacity; t[i] to rows[i]!! }
    }
}

sealed interface Target {
    data class Ecu(val host: String) : Target
    /** é«”é©—æ¨¡å¼ï¼šé›¢ç·šé‡æ’­ä½¿ç”¨è€…æä¾›çš„é¨Žä¹˜ç´€éŒ„ã€‚ */
    data class Demo(val log: Path? = null) : Target
}

/** æª”æ¡ˆä½ç½®ï¼ˆControlFile å¿«å–ï¼‰ã€‚ */
private val Platform.controlDir get() = Path(filesDir, "controlfile")
internal val Platform.xmlCache get() = Path(controlDir, "ControlFile_S3.xml")
/** è§£æžå¾Œçš„ç²¾ç°¡ç‰ˆï¼ˆ[ChannelRegistry.toCompact]ï¼‰ï¼Œå•Ÿå‹•æ™‚å„ªå…ˆè®€ã€‚ */
private val Platform.compactCache get() = Path(controlDir, "channels.rxdef")

/** é€£ç·šç¶ç¶²è·¯ï¼ˆAndroid å°ˆç”¨ï¼›iOS ä¸é¡¯ç¤ºï¼‰ã€‚ */
enum class BindMode { AUTO, WIFI, NONE }

/** å…¨ App å–®ä¾‹ç‹€æ…‹ï¼ˆAndroidï¼šApplication æŒæœ‰ï¼›iOSï¼šApp å•Ÿå‹•æ™‚å»ºç«‹ï¼‰ã€‚ */
/** aRacer ECU å‡ºå» é è¨­å¯†ç¢¼ï¼ˆXTune æ²’å­˜éŽå¯†ç¢¼æ™‚ç”¨çš„å€¼ï¼‰ã€‚ */
const val DEFAULT_ECU_PASSWORD = 888888

class Repo(val platform: Platform) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = platform.kv
    val secrets get() = platform.secrets

    val registry = MutableStateFlow<ChannelRegistry?>(null)
    /** ç”¨å…§å»ºå®šç¾©æ™‚ï¼å¹³å°ä»£è™Ÿï¼ˆS3ã€X2â€¦ï¼‰ï¼›ç”¨ä½¿ç”¨è€…åŒ¯å…¥çš„ XML æ™‚ç‚º nullã€‚ */
    val builtinKey = MutableStateFlow<String?>(null)
    val registryError = MutableStateFlow<String?>(null)
    /** å•Ÿå‹•æ™‚æ­£åœ¨è®€å¿«å–çš„å®šç¾©æª”ï¼ˆ7 MB XML è¦å¹¾ç§’ï¼‰ï¼›è®€å®Œå‰ä¸èƒ½é¡¯ç¤ºåŒ¯å…¥é ï¼Œå¦å‰‡åƒæ˜¯ã€Œé‡è£å¾Œè¦é‡åŒ¯ã€ã€‚ */
    val registryLoading = MutableStateFlow(false)
    val state = MutableStateFlow<SessionState>(SessionState.Idle)
    val live = MutableStateFlow<Live?>(null)
    val target = MutableStateFlow<Target?>(null)
    val recording = MutableStateFlow<Recorder?>(null)
    /** æ­£åœ¨éŒ„çš„é‚£ç­†åˆ°ç›®å‰ç‚ºæ­¢çš„æ¨™è¨˜ï¼ˆæ”¶æª”å¾Œå¾ž events.jsonl è®€ï¼‰ã€‚ */
    val liveMarks = MutableStateFlow<List<Recorder.Mark>>(emptyList())
    val events = MutableStateFlow<List<String>>(emptyList())
    /** æœ¬æ¬¡é€£ç·šå‡ºç¾éŽçš„æ•…éšœç¢¼ï¼šåç¨± â†’ é¦–æ¬¡å‡ºç¾æ™‚é–“ã€‚ */
    val malfSeen = MutableStateFlow<Map<String, Long>>(emptyMap())
    val history = History()
    /** æœ€è¿‘å¹€ï¼ˆè¨ºæ–·é ï¼‰ï¼Œåªå­˜ç‰©ä»¶ï¼Œé¡¯ç¤ºæ™‚æ‰æ ¼å¼åŒ–ã€‚ */
    private val recentFrames = ArrayDeque<Triple<Long, Int, Frame>>()
    private val framesLock = SynchronizedObject()
    val tick = MutableStateFlow(0L) // è¨ºæ–·é åˆ·æ–°ç”¨

    /** åˆ†äº«ç”¨å‰¯æœ¬çš„ä½ç½®ï¼›[Platform.cacheDir] åº•ä¸‹ï¼ŒAndroid çš„ FileProvider åªé–‹æ”¾é€™è£¡ã€‚ */
    val shareDir: Path get() = Path(platform.cacheDir, "share")

    var appLang: String get() = prefs.getString("appLang", "en")!!; set(v) { prefs.putString("appLang", v); Strings.selectLang(if (v == "vi") Strings.Lang.VI else Strings.Lang.EN) }; init { Strings.selectLang(if (prefs.getString("appLang", "en") == "vi") Strings.Lang.VI else Strings.Lang.EN); 
        // ä¸Šæ¬¡åˆ†äº«ç•™ä¸‹çš„å‰¯æœ¬ï¼ˆå«èˆŠç‰ˆæ”¾åœ¨ filesDir/share çš„ï¼‰åœ¨å•Ÿå‹•æ™‚æ¸…æŽ‰ï¼›åˆ†äº«ç•¶ä¸‹ä¸æ¸…ï¼ŒæŽ¥æ”¶ç«¯å¯èƒ½é‚„åœ¨è®€
        scope.launch { runCatching { Fs.delete(shareDir); Fs.delete(Path(platform.filesDir, "share")) } }
    }

    var session: Session? = null; private set
    private var stateJob: Job? = null
    private var idleJob: Job? = null
    private var seq = 0L

    /** é ç•™çš„é«”é©—ç´€éŒ„ä¾†æºï¼›æœ¬ç‰ˆä¸é™„ç¯„ä¾‹ç´€éŒ„ã€‚ */
    val hasBuiltinDemo: Boolean by lazy { runCatching { platform.builtinDemoLoga() != null }.getOrDefault(false) }

    /** ä½¿ç”¨è€…åŒ¯å…¥çš„é¨Žä¹˜ç´€éŒ„ï¼ˆå¾ž XTune åˆ†äº«æˆ–é¸æª”ï¼‰ï¼Œé«”é©—æ¨¡å¼ç”¨ã€‚ */
    val demoLogsDir: Path get() = Fs.mkdirs(Path(platform.filesDir, "demo_logs"))
    val demoLogs = MutableStateFlow(listDemoLogs())
    private fun listDemoLogs(): List<Path> = Fs.list(demoLogsDir).filter { it.name.endsWith(".loga") }.sortedByDescending { it.name }

    /** ReX è‡ªå·±éŒ„çš„ç´€éŒ„ï¼ˆsessions/<è³‡æ–™å¤¾>/decoded.logaï¼‰ï¼Œé«”é©—æ¨¡å¼å¯ä»¥ç›´æŽ¥é‡æ’­ã€‚ */
    fun readLoga(p: Path): Loga = Loga.parse(Fs.readBytes(p))
    fun ownRecordings(): List<Path> = Fs.list(sessionsRoot).mapNotNull { d -> Path(d, "decoded.loga").takeIf { Fs.size(it) > 0 && !d.name.startsWith("DEMO") } }
        .sortedByDescending { it.parent!!.name }

    /** åŒ¯å…¥ä¸€ä»½ logaï¼šå¯ä»¥æ˜¯ XTune åˆ†äº«çš„ zipï¼ˆå…§å«ä¸€å€‹ .logaï¼‰ï¼Œä¹Ÿå¯ä»¥æ˜¯ .loga æœ¬èº«ã€‚ */
    fun importDemoLog(fileName: String?, bytes: ByteArray, done: (String) -> Unit) = scope.launch(Dispatchers.Default) {
        val msg = runCatching {
            val (name, data) = if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
                platform.unzipFirst(bytes) { it.endsWith(".loga", true) }?.let { (n, d) -> n.substringAfterLast('/') to d }
                    ?: error(Strings.get(R.string.err_zip_no_loga))
            } else {
                (fileName ?: "ride_${WallClock.nowMs()}.loga") to bytes
            }
            require(data.decodeToString(0, minOf(data.size, 64)).contains("aRacer")) { Strings.get(R.string.err_not_loga) }
            Loga.parse(data) // è§£æžå¾—äº†æ‰æ”¶
            val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").let { if (it.endsWith(".loga", true)) it else "$it.loga" }
            Fs.writeBytes(Path(demoLogsDir, safe), data)
            demoLogs.value = listDemoLogs()
            Strings.get(R.string.demo_added, safe)
        }.getOrElse { Strings.get(R.string.demo_import_failed, it.message ?: "") }
        log(msg)
        done(msg)
    }

    fun deleteDemoLog(f: Path) { Fs.delete(f); demoLogs.value = listDemoLogs() }

    val sessionsRoot: Path get() = Fs.mkdirs(platform.sessionsRoot)

    // ---------------- è¨­å®š ----------------
    var host: String
        get() = prefs.getString("host", "192.168.88.88")!!
        set(v) = prefs.putString("host", v)
    var presetId: String
        get() = prefs.getString("preset", Presets.ALL_CHANNELS.id)!!
        set(v) = prefs.putString("preset", v)
    /** ECU ç†±é»žã€‚æœ‰å¡«å°±ç”¨ local-only å‰¯é€£ç·šåŠ å…¥ï¼Œä¸» WiFi ä¿ç•™ä¸Šç¶²ï¼‹åŒæ­¥ã€‚ */
    var ecuSsid: String
        get() = prefs.getString("ecuSsid", "")!!
        set(v) = prefs.putString("ecuSsid", v.trim())
    var ecuWifiPw: String
        get() = prefs.getString("ecuWifiPw", "")!!
        set(v) = prefs.putString("ecuWifiPw", v)
    var bind: BindMode
        get() = runCatching { BindMode.valueOf(prefs.getString("bind", "AUTO")!!) }.getOrDefault(BindMode.AUTO)
        set(v) = prefs.putString("bind", v.name)
    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keepScreenOn", true)
        set(v) = prefs.putBoolean("keepScreenOn", v)
    /** å¾žæœ€è¿‘ä½¿ç”¨çš„ App æ¸…å–®æ»‘æŽ‰ ReX å¾Œï¼Œæ˜¯å¦ç¹¼çºŒåœ¨èƒŒæ™¯é€£ç·šã€‚é è¨­ä¸ç¹¼çºŒï¼ˆé—œæŽ‰å°±æ˜¯é—œæŽ‰ï¼‰ã€‚ */
    var runAfterClose: Boolean
        get() = prefs.getBoolean("runAfterClose", false)
        set(v) = prefs.putBoolean("runAfterClose", v)
    /** æ”¶ä¸åˆ°è³‡æ–™å¤šä¹…è‡ªå‹•æ–·ç·šï¼ˆåˆ†é˜ï¼Œ0ï¼ä¸è‡ªå‹•æ–·ï¼‰ã€‚ */
    var idleStopMinutes: Int
        get() = prefs.getInt("idleStopMin", 10)
        set(v) = prefs.putInt("idleStopMin", v)

    // ---------------- å„€è¡¨é¸é …ï¼ˆåŒ XTune è¨­å®šé ï¼‰ ----------------
    /** é€²éšŽå„€è¡¨è½‰é€Ÿä¸Šé™ï¼š10ã€12ã€16ï¼ˆÃ—1000 rpmï¼ŒXTune GaugeRpmMax 1ï¼2ï¼3ï¼‰ã€‚ */
    val rpmMax = MutableStateFlow(prefs.getInt("rpmMax", 10).takeIf { it in RPM_MAXES } ?: 10)
    fun setRpmMax(v: Int) { rpmMax.value = v; prefs.putInt("rpmMax", v) }
    /** é€²éšŽå„€è¡¨é¡¯ç¤ºæª”ä½ï¼ˆXTune ShowGearNumï¼Œé è¨­é–‹ï¼‰ã€‚ */
    val showGear = MutableStateFlow(prefs.getBoolean("showGear", true))
    fun setShowGear(v: Boolean) { showGear.value = v; prefs.putBoolean("showGear", v) }
    /** é€£ç·šå°±è‡ªå‹•éŒ„è£½ï¼ˆé è¨­é—œï¼‰ã€‚ */
    val autoRecord = MutableStateFlow(prefs.getBoolean("autoRecord", AUTO_RECORD_DEFAULT))
    fun setAutoRecord(v: Boolean) { autoRecord.value = v; prefs.putBoolean("autoRecord", v) }
    /** æ‰‹æ©Ÿ GPSï¼ˆXTuneã€ŒPhone GPSã€ï¼‰ï¼šé–‹äº†æ‰å®šä½ï¼ŒéŒ„è£½æ™‚ loga å¤šå››æ¬„ Phone_GPS_*ã€‚ */
    val gps get() = platform.gps
    val gpsEnabled = MutableStateFlow(prefs.getBoolean("gps", true))
    fun setGpsEnabled(v: Boolean) {
        gpsEnabled.value = v; prefs.putBoolean("gps", v)
        if (session != null) platform.onSessionActive(true)
        if (v && session != null) gps.start() else if (!v) gps.stop()
    }
    /** å„€è¡¨æ™‚é€Ÿæ”¹ç”¨æ‰‹æ©Ÿ GPSï¼ˆXTune é»žæ™‚é€Ÿåˆ‡æ›ï¼›ECU è»Šé€Ÿæ²’æŽ¥æˆ–ä¸æº–æ™‚ç”¨ï¼‰ã€‚ */
    val speedFromGps = MutableStateFlow(prefs.getBoolean("speedFromGps", true))
    fun setSpeedFromGps(v: Boolean) { speedFromGps.value = v; prefs.putBoolean("speedFromGps", v) }
    /** åŒæ­¥åˆ°é›»è…¦ï¼šé€£ç·šæ™‚æŠŠè³‡æ–™å³æ™‚è½‰é€åˆ° [uplinkAddr]ï¼ˆhost:portï¼‰ã€‚ */
    var uplinkEnabled: Boolean
        get() = prefs.getBoolean("uplink", false)
        set(v) {
            // é€£ç·šä¸­åˆ‡æ›è¦é¦¬ä¸Šç”Ÿæ•ˆï¼šé–‹å°±é–‹å§‹é€ã€é—œå°±åœ
            synchronized(uplinkLock) {
                if (v == uplinkEnabled) return
                prefs.putBoolean("uplink", v)
                replaceUplinkLocked(session)
            }
        }
    var uplinkAddr: String
        get() = prefs.getString("uplinkAddr", "")!!
        set(v) = prefs.putString("uplinkAddr", v.trim())
    var scopeChannels: List<Int>
        get() = prefs.getString("scope", "26,34,55,33,-9002")!!.split(',').mapNotNull { it.toIntOrNull() }
        set(v) = prefs.putString("scope", v.joinToString(","))

    // ---------------- å¤–è§€ï¼å„€è¡¨ ----------------
    val theme = MutableStateFlow(
        ThemeChoice.parse(prefs.getString("theme", null))
    )
    fun setTheme(t: ThemeChoice) { theme.value = t; prefs.putString("theme", t.name) }

    var dashPage: Int
        get() = prefs.getInt("dashPage", 0)
        set(v) = prefs.putInt("dashPage", v)

    /** ç›£æŽ§å„€è¡¨çš„é è¨­é€šé“æ ¼ã€‚ */
    val monitorTiles = MutableStateFlow(intList("monitor", DEFAULT_MONITOR).let { if (it.take(4) != DEFAULT_MONITOR.take(4)) DEFAULT_MONITOR else it }.take(25))
    fun setMonitorTiles(v: List<Int>) { val capped = v.take(25); monitorTiles.value = capped; prefs.putString("monitor", capped.joinToString(",")) }

    /** å„€è¡¨ä¸Šå¯è‡ªé¸çš„æ ¼ï¼škey â†’ absidã€‚ */
    val slots = MutableStateFlow(DEFAULT_SLOTS.mapValues { (k, d) -> prefs.getInt("slot.$k", d).let { if (it == 124) PhoneGps.SPEED_ID else it } })
    fun setSlot(key: String, absid: Int) { slots.value = slots.value + (key to absid); prefs.putInt("slot.$key", absid) }

    /** é€²éšŽç›´å‘ï¼ˆraceï¼Œæœ€å¤š 4 æ¢ï¼‰ï¼å·¡èˆªï¼ˆcruiseï¼Œæœ€å¤š 6 æ ¼ï¼‰é¡¯ç¤ºå¹¾æ ¼ï¼›é è¨­æ”¾æ»¿ã€‚ */
    val slotCount = MutableStateFlow(SLOT_MAX.mapValues { (g, _) -> prefs.getInt("slots.$g", SLOT_MAX[g]!!).coerceIn(1, SLOT_MAX[g]!!) })
    fun addSlot(group: String) {
        val n = slotCount.value[group]!!
        if (n >= SLOT_MAX[group]!!) return
        slotCount.value = slotCount.value + (group to n + 1); prefs.putInt("slots.$group", n + 1)
    }
    /** ç§»é™¤ç¬¬ [index] æ ¼ï¼ˆ1 èµ·ç®—ï¼‰ï¼Œå¾Œé¢çš„å¾€å‰è£œã€‚ */
    fun removeSlot(group: String, index: Int) {
        val n = slotCount.value[group]!!
        if (n <= 1) return
        for (i in index until n) setSlot("$group$i", slots.value["$group${i + 1}"]!!)
        slotCount.value = slotCount.value + (group to n - 1); prefs.putInt("slots.$group", n - 1)
    }

    /** å…©é¡†å¤šåŠŸèƒ½éˆ•çš„åŠŸèƒ½ IDï¼ˆXTune åå¥½éµ MFButton_Aï¼_Bï¼Œé è¨­ 241 ATã€244 TCï¼‰ï¼Œé€²éšŽèˆ‡å·¡èˆªå…±ç”¨ã€‚ */
    val funButtons = MutableStateFlow(listOf(prefs.getInt("mfb.A", 241), prefs.getInt("mfb.B", 244)))
    fun setFunButton(i: Int, id: Int) {
        funButtons.value = funButtons.value.toMutableList().also { it[i] = id }
        prefs.putInt("mfb.${"AB"[i]}", id)
    }

    // ---- å„€è¡¨é‹è¡ŒæœŸæŽ§åˆ¶ ----
    // å°±ç®—æœ‰å¯†ç¢¼ï¼ŒReX ä¹Ÿåªèƒ½æ”¹å„€è¡¨ä¸Šçš„åŠŸèƒ½ï¼ˆMAPï¼ATï¼Pitï¼LCï¼TCï¼EBï¼‰ï¼›
    // æ²’ç™»å…¥æ™‚ MAPï¼Pitï¼LC èƒ½åˆ‡ï¼Œå…¶ä»–é¡¯ç¤ºã€ŒåŠŸèƒ½é™åˆ¶ã€ï¼›AT è¦å†ç¢ºèªä¸€æ¬¡æ‰é–‹ã€‚
    private val NO_LOGIN_FUNS = setOf(DashFn.PIT, DashFn.LC)

    /** æŽ§åˆ¶çµæžœã€‚UI ä¾ [outcome] æŒ‘åœ¨åœ°åŒ–å­—ä¸²ï¼Œ[label] æ˜¯åŠŸèƒ½åï¼ˆATã€MAP 2â€¦ï¼‰ã€‚ */
    data class ControlMsg(val label: String, val outcome: Outcome, val detail: String? = null, val serial: Long = 0) {
        enum class Outcome { ON, OFF, MAP_OK, NEEDS_LOGIN, NOT_LICENSED, REFUSED, ERROR, NOT_CONNECTED, DEMO, UNVERIFIED }
    }
    private var controlSerial = 0L
    /** æœ€è¿‘ä¸€æ¬¡æŽ§åˆ¶å¯«å…¥çµæžœï¼Œçµ¦ UI é¡¯ç¤º toastï¼ˆnullï¼æ²’æœ‰ï¼‰ã€‚ */
    val lastControl = MutableStateFlow<ControlMsg?>(null)
    /** æŽ§åˆ¶å¯«å…¥é€²è¡Œä¸­æ——æ¨™ï¼Œé¿å…é€£é»žé‡å…¥ã€‚ */
    val controlBusy = MutableStateFlow(false)
    /** é€™æ¬¡é€£ç·šæœ‰æ²’æœ‰ç™»å…¥æˆåŠŸï¼ˆå„€è¡¨éˆ•é™¤ MAP å¤–éƒ½è¦ï¼‰ã€‚ */
    val ecuLoggedIn = MutableStateFlow(false)
    private var loginJob: Job? = null
    /** å„€è¡¨éˆ•åœ¨ ECU ä¸Šçš„é–‹é—œï¼ˆ[Session.dashSwitch]ï¼‰ï¼›æ²’è®€åˆ°çš„ä¸åœ¨è¡¨è£¡ï¼ŒæŒ‰éˆ•é€€å›žçœ‹å³æ™‚é€šé“ã€‚ */
    val dashSwitch = MutableStateFlow<Map<DashFn, Boolean>>(emptyMap())
    private var switchJob: Job? = null

    private fun emit(label: String, o: ControlMsg.Outcome, detail: String? = null) {
        lastControl.value = ControlMsg(label, o, detail, ++controlSerial)
        log("Control $label -> $o${detail?.let { " ($it)" } ?: ""}")
    }

    private fun runControl(label: String, needsLogin: Boolean, onOk: (Session) -> suspend () -> ControlMsg.Outcome, op: suspend (Session) -> Session.WriteResult) {
        val s = session ?: return emit(label, ControlMsg.Outcome.NOT_CONNECTED)
        if (target.value is Target.Demo) return emit(label, ControlMsg.Outcome.DEMO)
        if (needsLogin && !ecuLoggedIn.value) return emit(label, ControlMsg.Outcome.NEEDS_LOGIN)
        if (controlBusy.value) return
        controlBusy.value = true
        scope.launch {
            try {
                when (val r = runCatching { op(s) }.getOrElse { Session.WriteResult.Error(it.message ?: "exception") }) {
                    Session.WriteResult.Ack -> emit(label, onOk(s)())
                    is Session.WriteResult.Aborted -> when (r.abort.code) {
                        0x06010001L, 0x06010003L -> emit(label, ControlMsg.Outcome.NEEDS_LOGIN)
                        0x06010004L -> emit(label, ControlMsg.Outcome.NOT_LICENSED)
                        else -> emit(label, ControlMsg.Outcome.REFUSED, r.abort.toString())
                    }
                    is Session.WriteResult.Error -> emit(label, ControlMsg.Outcome.ERROR, r.reason)
                    is Session.WriteResult.Unverified -> emit(label, ControlMsg.Outcome.UNVERIFIED, r.platform)
                }
            } finally { controlBusy.value = false }
        }
    }

    /** åˆ‡ MAP æª”ä½ï¼ˆ1-3ï¼‰ã€‚å…ç™»å…¥ã€‚ */
    fun setMap(mapNo: Int) = runControl("MAP $mapNo", needsLogin = false, onOk = { { ControlMsg.Outcome.MAP_OK } }) { it.setMap(mapNo) }

    /** æŒ‰å„€è¡¨å¤šåŠŸèƒ½éˆ•ï¼š[on]=null ä¾ ECU ç¾å€¼åè½‰ã€‚çµæžœè®€å›ž ECU å†å ±ã€Œå·²é–‹å•Ÿï¼å·²é—œé–‰ã€ã€‚ */
    fun pressFun(fn: DashFn, label: String, on: Boolean? = null) = runControl(label, needsLogin = fn !in NO_LOGIN_FUNS,
        onOk = { s -> { when (s.readDash(fn)) { true -> ControlMsg.Outcome.ON; false -> ControlMsg.Outcome.OFF; null -> ControlMsg.Outcome.ERROR } } },
    ) { s -> if (fn in ECU_SWITCH_FUNS) xb.calui.Interlock.exclusive { s.setDash(fn, on) } else s.setDash(fn, on) }

    private fun intList(key: String, def: List<Int>): List<Int> =
        prefs.getString(key, null)?.split(',')?.mapNotNull { it.toIntOrNull() } ?: def

    // ---------------- ControlFile ----------------
    fun loadRegistry() {
        val f = platform.xmlCache
        val c = platform.compactCache
        if (!Fs.exists(f) && !Fs.exists(c)) { useBuiltin(lastPlatformKey); return }
        registryLoading.value = true
        scope.launch(Dispatchers.Default) {
            try {
                runCatching {
                    runCatching { ChannelRegistry.fromCompact(Fs.readText(c)) }.getOrNull()
                        ?: ChannelRegistry.parse(Fs.readText(f)).also { saveCompact(it) }
                }
                    .onSuccess { registry.value = it; builtinKey.value = null; registryError.value = null }
                    .onFailure { useBuiltin(lastPlatformKey); registryError.value = Strings.get(R.string.err_registry) }
            } finally { registryLoading.value = false }
        }
    }

    /** ä¸Šæ¬¡é€£åˆ°çš„ ECU å¹³å°çš„å®šç¾©ä»£è™Ÿï¼›ä¸‹æ¬¡å•Ÿå‹•ç›´æŽ¥ç”¨å®ƒçš„å…§å»ºå®šç¾©ã€‚ */
    private var lastPlatformKey: String
        get() = prefs.getString("builtinDefs", "S3")!!.takeIf(BuiltinDefs::has) ?: "S3"
        set(v) = prefs.putString("builtinDefs", v)

    /** æ”¹ç”¨ ReX å…§å»ºçš„ç›£æŽ§å®šç¾©ï¼ˆä¸éœ€è¦åŒ¯å…¥ä»»ä½•æª”æ¡ˆï¼‰ã€‚ */
    fun useBuiltin(key: String) {
        val k = if (BuiltinDefs.has(key)) key else "S3"
        registry.value = BuiltinDefs.forKey(k)
        builtinKey.value = k
        lastPlatformKey = k
    }

    /**
     * é€£ç·šåˆ¤åˆ¥å¹³å°å¾Œæ±ºå®šé »é“è¡¨ã€‚ç”¨å…§å»ºå®šç¾©æ™‚ä¾ ECU å¹³å°æ›åéŒ„ï¼›åŒ¯å…¥çš„ XML ä¸€å¾‹æ²¿ç”¨ã€‚
     * åéŒ„æ›äº†å°±é‡å»ºæ¬„ä½ã€æ¸…æ­·å²ï¼ŒéŒ„è£½å’ŒåŒæ­¥ä¹Ÿé‡é–‹ï¼Œé¿å…èˆŠæ¬„ä½å°åˆ°æ–°è³‡æ–™ã€‚
     */
    private fun tableForPlatform(s: () -> Session?, t: Target, preset: Presets.Preset, p: rx.protocol.EcuPlatform?, current: rx.protocol.ChannelTable): rx.protocol.ChannelTable {
        val key = builtinKey.value ?: return current
        val want = p?.controlFile?.takeIf(BuiltinDefs::has) ?: key
        if (want == key) return current
        if (recording.value != null) stopRecording()
        useBuiltin(want)
        val reg = registry.value!!
        val table = tableFor(preset, reg)
        currentLayout = DecodedLayout(reg, table)
        history.clear(); malfSeen.value = emptyMap(); live.value = null
        log("Using built-in definitions for ${p?.label ?: want}: ${reg.channels.size} channels")
        s()?.let { synchronized(uplinkLock) { if (uplink.value != null) replaceUplinkLocked(it, t, table) } }
        return table
    }

    private fun saveCompact(reg: ChannelRegistry) {
        runCatching { Fs.writeText(platform.compactCache, reg.toCompact()) }
    }

    /** [block] å›žå‚³è»Šè¼›è³‡æ–™ XMLï¼›è§£æžæˆåŠŸå°±å­˜å¿«å–ã€‚ */
    suspend fun importFrom(block: suspend () -> String) {
        runCatching {
            val xml = block()
            require(xml.contains("<Variables>")) { Strings.get(R.string.err_not_controlfile) }
            withContext(Dispatchers.Default) { ChannelRegistry.parse(xml).also { Fs.writeText(platform.xmlCache, xml); saveCompact(it) } }
        }
            .onSuccess { registry.value = it; builtinKey.value = null; registryError.value = null; log("Vehicle data imported: ${it.channels.size} channels") }
            .onFailure { registryError.value = it.message ?: it::class.simpleName }
    }

    /** ä½¿ç”¨è€…é¸çš„æª”æ¡ˆï¼ˆControlFile XMLï¼‰ã€‚ */
    suspend fun importControlFile(bytes: ByteArray) = importFrom { platform.controlFileFromBytes(bytes) }

    /** åˆªæŽ‰åŒ¯å…¥çš„å®šç¾©æª”ï¼Œæ”¹å›žå…§å»ºå®šç¾©ã€‚ */
    val hasCustomRegistry: Boolean get() = Fs.exists(platform.xmlCache) && Fs.size(platform.xmlCache) > 0

    fun apkStatusText(): String {
        return if (hasCustomRegistry) {
            val chCount = registry.value?.channels?.size ?: 0
            if (Strings.lang == Strings.Lang.VI) "Đã nạp sẵn bộ định nghĩa xe ($chCount kênh thông số)"
            else "Built-in definitions loaded ($chCount channels)"
        } else {
            if (Strings.lang == Strings.Lang.VI) "Đã nạp sẵn APK aRacer (Phiên bản v3.7.2)"
            else "Built-in aRacer APK loaded (v3.7.2)"
        }
    }

    fun clearRegistry() {
        Fs.delete(platform.xmlCache); Fs.delete(platform.compactCache)
        registryError.value = null
        useBuiltin(lastPlatformKey)
    }

    // ---------------- é »é“çµ„ ----------------
    /** ä½¿ç”¨è€…è‡ªè¨‚çš„é »é“çµ„ï¼ˆå…§å»ºåªæœ‰ã€Œå…¨éƒ¨ã€ï¼‰ã€‚å­˜æˆä¸€è¡Œä¸€çµ„ï¼šid|åç¨±|absid,absidâ€¦ */
    val customPresets = MutableStateFlow(loadPresets())

    private fun loadPresets(): List<Presets.Preset> =
        prefs.getString("customPresets", "")!!.lines().mapNotNull { l ->
            val p = l.split('|')
            if (p.size < 3) null else Presets.Preset(p[0], p[1], "", p[2].split(',').mapNotNull { it.toIntOrNull() })
        }

    private fun savePresets(v: List<Presets.Preset>) {
        customPresets.value = v
        prefs.putString("customPresets", v.joinToString("\n") { "${it.id}|${it.title.replace('|', ' ').replace('\n', ' ')}|${it.absids.joinToString(",")}" })
    }

    fun upsertPreset(p: Presets.Preset) {
        val l = customPresets.value
        savePresets(if (l.any { it.id == p.id }) l.map { if (it.id == p.id) p else it } else l + p)
    }

    fun deletePreset(id: String) {
        savePresets(customPresets.value.filter { it.id != id })
        if (presetId == id) presetId = Presets.ALL_CHANNELS.id
    }

    val allPresets: List<Presets.Preset> get() = listOf(Presets.ALL_CHANNELS) + customPresets.value
    fun currentPreset(): Presets.Preset = allPresets.firstOrNull { it.id == presetId } ?: Presets.ALL_CHANNELS

    // ---------------- 運行期監控 (Throttled UI Telemetry) ----------------
    private var lastLiveUiEmitMs = 0L

    private val listener = object : SessionListener {
        override fun onFrame(tNanos: Long, dir: Int, frame: Frame) {
            synchronized(framesLock) {
                recentFrames.addLast(Triple(tNanos, dir, frame))
                while (recentFrames.size > 60) recentFrames.removeFirst()
            }
        }

        override fun onRound(tNanos: Long, raw: LongArray) {
            val layout = currentLayout ?: return
            history.add(tNanos, raw)
            val nowMs = WallClock.nowMs()
            // Throttle UI live state flow updates to ~30 FPS (33ms interval) to eliminate Compose UI recomposition lag at 306 Hz
            if (nowMs - lastLiveUiEmitMs >= 33L) {
                lastLiveUiEmitMs = nowMs
                live.value = Live(layout, raw, tNanos, ++seq)
            } else {
                ++seq
            }
            val active = layout.activeMalfunctions(raw)
            if (active.isNotEmpty()) {
                val m = malfSeen.value
                val add = active.filter { it.name !in m }
                if (add.isNotEmpty()) malfSeen.value = m + add.associate { it.name to WallClock.nowMs() }
            }
            if (seq % 8 == 0L) tick.value = seq
        }

        override fun onEvent(tNanos: Long, text: String) = log(text)

        override fun onTableChanged(table: rx.protocol.ChannelTable) {
            if (session?.table !== table) return
            val reg = registry.value ?: return
            currentLayout = DecodedLayout(reg, table)
            history.clear(); live.value = null; lastLiveUiEmitMs = 0L
            synchronized(uplinkLock) { if (uplink.value != null) replaceUplinkLocked(session, table = table) }
        }
    }

    // ---------------- åŠŸèƒ½å°ˆé çš„å³æ™‚è®Šæ•¸ ----------------
    /** é€™æ¬¡é€£ç·šç‚ºåŠŸèƒ½å°ˆé åŠ é€²é »é“è¡¨çš„è®Šæ•¸ï¼ˆåªåŠ ä¸æ¸›ï¼›æŒ‰ä¸­æ–·é€£ç·šå†é€£å°±å›žåˆ°ä½¿ç”¨è€…çš„é »é“çµ„ï¼‰ã€‚ */
    /** ç‚ºäº†æ›é »é“è¡¨åœæŽ‰çš„éŒ„è£½ï¼šä¸²æµæ¢å¾©å¾ŒæŽ¥è‘—éŒ„ï¼ˆæ–°çš„ä¸€ä»½ï¼‰ã€‚ */
    private var resumeRecording = false

    /**
     * åŠŸèƒ½å°ˆé è¦çœ‹ [vars]ï¼ˆabsidï¼‰ã€‚ç›®å‰é »é“è¡¨æ²’æœ‰çš„ã€åéŒ„è£¡æœ‰çš„å°±åŠ é€²åŽ»ï¼Œä¸²æµä¸­æ›è¡¨ï¼ˆECU é‡å¯«é »é“è¡¨ç´„ 1 ç§’ï¼‰ã€‚
     * æ›è¡¨æœƒè®“éŒ„è£½åˆ†æˆå…©ä»½ï¼ˆæ¬„ä½ä¸åŒä¸èƒ½æŽ¥åœ¨åŒä¸€ä»½ï¼‰ã€‚é é¢é—œæŽ‰ä¸ç§»é™¤ï¼Œå…å¾—æ¯é–‹ä¸€é å°±é‡å¯«ä¸€æ¬¡ã€‚
     */
    fun calWatch(vars: List<Int>) {
        val s = session ?: return
        val reg = registry.value ?: return
        if (target.value !is Target.Ecu) return
        // è·Ÿã€ŒæŽ¥ä¸‹ä¾†è¦ç”¨çš„é »é“è¡¨ã€æ¯”ï¼ˆé‚„æ²’ç”Ÿæ•ˆçš„è«‹æ±‚ä¹Ÿç®—ï¼‰ï¼Œé‡é€£å¾Œè¡¨è¢«é‡è¨­ä¹Ÿæœƒå†åŠ å›žä¾†
        val have = s.requestedTable.entries.map { it.absid }.toSet()
        val add = vars.filter { it !in have && reg.values[it] != null }.distinct()
        if (add.isEmpty()) return
        if (s.requestedTable.entries.size >= rx.protocol.ChannelTable.MAX_ENTRIES) { log("Feature page: no room in the channel table for ${add.joinToString()}"); return }
        if (recording.value != null) { resumeRecording = true; stopRecording() }
        val took = s.requestMoreChannels(add.map { rx.protocol.ChannelTable.Entry(it, reg.values[it]!!.cellSize) }).map { it.absid }
        if (took.size < add.size) log("Feature page: no room in the channel table for ${(add - took.toSet()).joinToString()}")
        if (took.isNotEmpty()) log("Feature page: adding ${took.size} channels (${took.joinToString()})")
    }

    var currentLayout: DecodedLayout? = null; private set

    fun recentFrames(): List<Triple<Long, Int, Frame>> = synchronized(framesLock) { recentFrames.toList() }

    fun log(text: String) {
        val ts = WallClock.format(WallClock.nowMs(), "HH:mm:ss")
        events.value = (events.value + "$ts  $text").takeLast(300)
    }

    fun connect(t: Target) {
        val reg = registry.value ?: return
        scope.launch { lifecycle.withLock {
            disconnectInternal()
            val preset = currentPreset()
            val table = tableFor(preset, reg)
            val layout = DecodedLayout(reg, table)
            currentLayout = layout
            history.clear(); malfSeen.value = emptyMap(); live.value = null
            val connector: suspend () -> rx.session.Transport = when (t) {
                is Target.Ecu -> ({ platform.connectEcu(t.host) })
                is Target.Demo -> {
                    val loga = withContext(Dispatchers.Default) {
                        Loga.parse(t.log?.let(Fs::readBytes) ?: platform.builtinDemoLoga() ?: error("no demo log"))
                    }
                    val src = LogaValueSource(loga, reg)
                    ({ LogReplayTransport(scope, src) })
                }
            }
            // å¯†ç¢¼ç•™ç©ºï¼ç”¨ aRacer å‡ºå» é è¨­ 888888
            val pw = if (t is Target.Demo) DEFAULT_ECU_PASSWORD else secrets.get()?.trim()?.toIntOrNull() ?: DEFAULT_ECU_PASSWORD
            var created: Session? = null
            val s = Session(connector, table, pw, scope, nanoTime = platform::elapsedNanos,
                tableFor = if (t is Target.Ecu) ({ p -> tableForPlatform({ created }, t, preset, p, created?.table ?: table) }) else null,
                dashSwitches = if (t is Target.Ecu) ECU_SWITCH_FUNS else emptySet())
            created = s
            s.addListener(listener)
            synchronized(uplinkLock) {
                session = s
                target.value = t
                if (uplinkEnabled) startUplink(s, t, table)
            }
            loginJob = scope.launch { s.loggedIn.collect { ecuLoggedIn.value = it } }
            switchJob = scope.launch { s.dashSwitch.collect { dashSwitch.value = it } }
            stateJob = scope.launch {
                s.state.collectLatest {
                    state.value = it
                    // é€£ä¸Šè»Šï¼ˆä¸å«é«”é©—æ¨¡å¼ï¼‰å°±è‡ªå‹•é–‹å§‹éŒ„ï¼›é‡é€£æ™‚æ²¿ç”¨åŒä¸€ä»½éŒ„è£½
                    if (it == SessionState.Streaming && (autoRecord.value || resumeRecording) && t !is Target.Demo && recording.value == null) {
                        resumeRecording = false
                        startRecording()
                    } else if (it != SessionState.Streaming && recording.value != null && t !is Target.Demo) {
                        resumeRecording = true
                        stopRecording()
                    }
                }
            }
            idleJob = scope.launch { autoStopWhenIdle(s) }
            log("Connect ${if (t is Target.Ecu) t.host else "demo"}; group ${preset.title}: ${table.entries.size} ch")
            s.start()
            if (gpsEnabled.value) gps.start()
            platform.onSessionActive(true)
        } }
    }

    fun disconnect() = scope.launch { lifecycle.withLock { disconnectInternal(); platform.onSessionActive(false) } }

    /** é€£ç·šèˆ‡æ–·ç·šæ•´æ®µä¸€æ¬¡ä¸€å€‹ï¼šèˆŠçš„æ‹†å®Œï¼ˆå«ç­‰åŒæ­¥é—œæŽ‰ï¼‰æ‰è£æ–°çš„ï¼Œæ‹†åˆ°ä¸€åŠä¸æœƒåŽ»æ¸…åˆ°æ–°é€£ç·šçš„ç‹€æ…‹ã€‚ */
    private val lifecycle = kotlinx.coroutines.sync.Mutex()

    /** æ”¶ä¸åˆ°è³‡æ–™ï¼ˆç†„ç«ã€é›¢è»Šï¼‰è¶…éŽ [idleStopMinutes] åˆ†é˜å°±è‡ªå·±æ–·ç·šï¼Œä¸åœ¨èƒŒæ™¯ä¸€ç›´é‡é€£ã€‚ */
    private suspend fun autoStopWhenIdle(s: Session) {
        var lastData = platform.elapsedNanos() / 1_000_000
        while (true) {
            kotlinx.coroutines.delay(5_000)
            if (session !== s) return
            val now = platform.elapsedNanos() / 1_000_000
            if (state.value == SessionState.Streaming) lastData = now
            val limit = idleStopMinutes
            if (limit > 0 && now - lastData > limit * 60_000L) {
                log("No data for $limit min, disconnecting")
                disconnect()
                return
            }
        }
    }

    private suspend fun disconnectInternal() {
        idleJob?.cancel(); idleJob = null
        resumeRecording = false
        stopRecording()
        platform.releaseEcuAp()
        // å…ˆåœ¨éŽ–å…§æŠŠé€£ç·šå’ŒåŒæ­¥æ•´å€‹æ‹†ä¸‹ä¾†ï¼Œä¹‹å¾Œçš„é–‹é—œï¼æ›è¡¨å°±çœ‹ä¸åˆ°é€™å€‹é€£ç·šã€ä¸æœƒå†é–‹æ–°çš„åŒæ­¥
        val (s, u) = synchronized(uplinkLock) {
            val pair = session to uplink.value
            pair.second?.let { pair.first?.removeListener(it) }
            uplink.value = null
            session = null
            pair
        }
        u?.close()
        s?.let { it.stop(); it.removeListener(listener) }
        gps.stop()
        stateJob?.cancel(); stateJob = null
        loginJob?.cancel(); loginJob = null; ecuLoggedIn.value = false
        switchJob?.cancel(); switchJob = null; dashSwitch.value = emptyMap()
        state.value = SessionState.Idle
        target.value = null
    }

    /** ç›®å‰ç”¨çš„è»Šä¸Šç†±é»žï¼ˆé¡¯ç¤ºç”¨ï¼‰ã€‚ */
    val ecuAp get() = platform.ecuAp

    // ---------------- åˆ†èº«é¡å°„ ----------------
    val uplink = MutableStateFlow<UplinkLink?>(null)

    /** é–‹é—œã€é€£ç·šã€æ–·ç·šã€æ›è¡¨éƒ½åœ¨é€™æŠŠéŽ–ä¸‹æ”¹ sessionï¼uplinkï¼Œé¿å…äº’ç›¸è“‹æŽ‰ï¼ˆä¾‹å¦‚é—œæŽ‰åŒæ­¥æ™‚å‰›å¥½é€£ä¸Šï¼Œåˆé–‹äº†æ–°çš„ï¼‰ã€‚ */
    private val uplinkLock = SynchronizedObject()

    /** æ‹¿æŽ‰ä¸¦é—œæŽ‰ç›®å‰çš„åŒæ­¥ï¼›åŒæ­¥é–‹è‘—ã€è€Œä¸” [s] ä»æ˜¯ç›®å‰çš„é€£ç·šæ‰é–‹æ–°çš„ã€‚å‘¼å«è€…è¦æŒæœ‰ [uplinkLock]ã€‚ */
    private fun replaceUplinkLocked(s: Session?, t: Target? = target.value, table: rx.protocol.ChannelTable? = s?.table) {
        if (s == null || s !== session) return
        uplink.value?.let { u -> s.removeListener(u); uplink.value = null; scope.launch { u.close() } }
        if (uplinkEnabled && t != null && table != null) startUplink(s, t, table)
    }

    private fun startUplink(s: Session, t: Target, table: rx.protocol.ChannelTable) {
        // åªèµ°é…å°éŽçš„åŠ å¯†é€£ç·šï¼›æ²’é…å°ï¼ˆæˆ–è®€ä¸åˆ°é…å°è³‡æ–™ï¼‰å°±ä¸é€ï¼Œä¸é€€å›žèˆŠçš„æ˜Žæ–‡ä¸²æµ
        val pc = syncComputer.value ?: run { log("Live sync off: pair with XenoBrex first"); return }
        val host = uplinkAddr.substringBeforeLast(':')
        val port = uplinkAddr.substringAfterLast(':').toIntOrNull() ?: UPLINK_PORT
        val id = WallClock.format(WallClock.nowMs(), "yyyyMMdd_HHmmss") + "_" + platform.deviceName.replace(' ', '_')
        val info = mapOf(
            "ECU SN" to (if (t is Target.Demo) "REPLAY" else ""), "Table ID" to "", "Product ID" to "",
            "rx.version" to platform.appVersion, "rx.target" to t.toString(), "rx.preset" to presetId,
            "rx.device" to platform.deviceName, "rx.defs" to (builtinKey.value ?: ""),
            // åŒ¯å…¥çš„å®šç¾©æª”æ²’æœ‰å¹³å°ä»£è™Ÿï¼šçµ¦åºè™Ÿï¼ŒXB ç”¨å®ƒå°è‡ªå·±çš„å®šç¾©æª”
            "rx.defs_serial" to (registry.value?.serial ?: ""),
        )
        val u = platform.startUplink(host, port, { rx.session.uplinkHello(id, table, info) }, pc, syncMe) ?: return
        s.addListener(u)
        uplink.value = u
        log("Sync -> $host:$port (id $id, paired with ${pc.name})")
    }

    // ---------------- è·Ÿ XB åŒæ­¥ï¼ˆé…å°ã€ä¸Šå‚³éŒ„è£½ã€æ²¹åœ–å®šç¾©åŒ…ï¼‰ ----------------
    /** é€™æ”¯æ‰‹æ©Ÿçš„åŒæ­¥èº«åˆ†ï¼šid ç¬¬ä¸€æ¬¡ç”¨æ™‚äº‚æ•¸ç”¢ç”Ÿã€‚ */
    val syncMe: SyncMe
        get() {
            val id = prefs.getString("syncId", null) ?: kotlin.random.Random.nextBytes(12).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
                .also { prefs.putString("syncId", it) }
            return SyncMe(id, platform.deviceName)
        }

    /** é…å°éŽçš„ XBï¼›token å­˜åœ¨ [secrets] çš„ syncTokenã€‚ */
    val syncComputer = MutableStateFlow(loadComputer())

    private fun loadComputer(): SyncComputer? {
        val idName = prefs.getString("syncComputer", null) ?: return null
        val tok = secrets.get(SYNC_TOKEN_SLOT)?.takeIf { it.length == 64 } ?: return null
        return SyncComputer(idName.substringBefore('|'), idName.substringAfter('|'),
            ByteArray(32) { tok.substring(2 * it, 2 * it + 2).toInt(16).toByte() })
    }

    private fun syncHostPort(): Pair<String, Int> =
        uplinkAddr.substringBeforeLast(':').ifEmpty { uplinkAddr } to (uplinkAddr.substringAfterLast(':', "").toIntOrNull() ?: UPLINK_PORT)

    /** ç”¨ XB ç•«é¢ä¸Šçš„é…å°ç¢¼é…å°ã€‚æˆåŠŸå›ž nullï¼Œå¤±æ•—å›žåŽŸå› ï¼ˆçµ¦ç•«é¢é¡¯ç¤ºï¼‰ã€‚ */
    suspend fun pairWithComputer(code: String): String? {
        val (host, port) = syncHostPort()
        return try {
            val pc = platform.syncPair(host, port, syncMe, code)
            prefs.putString("syncComputer", "${pc.id}|${pc.name}")
            secrets.put(pc.token.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }, SYNC_TOKEN_SLOT)
            syncComputer.value = pc
            log("Paired with ${pc.name} ($host:$port)")
            restartUplink()
            null
        } catch (e: SyncRefusedException) {
            e.reason
        } catch (e: Exception) {
            e.message ?: e::class.simpleName ?: "error"
        }
    }

    fun unpairComputer() {
        prefs.putString("syncComputer", null); secrets.put(null, SYNC_TOKEN_SLOT)
        syncComputer.value = null
        restartUplink()
    }

    /** é€£ç·šä¸­çš„åŒæ­¥æ›æˆæ–°çš„è¨­å®šï¼ˆé…å°ã€å–æ¶ˆé…å°å¾Œï¼‰ã€‚ */
    private fun restartUplink() = synchronized(uplinkLock) { replaceUplinkLocked(session) }

    sealed interface SyncStatus {
        object Idle : SyncStatus
        class Running(val done: Int, val total: Int) : SyncStatus
        class Done(val outcome: SyncOutcome, val defsSaved: Boolean, val tunePackSaved: Boolean = false) : SyncStatus
        class Failed(val reason: String) : SyncStatus
    }
    val syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Idle)

    /** è·Ÿ XB åŒæ­¥ä¸€æ¬¡ï¼šä¸Šå‚³ XB é‚„æ²’æœ‰çš„éŒ„è£½ï¼ˆæ‰“åŒ…æˆ .xblï¼‰ï¼Œé †ä¾¿æ‹¿æ²¹åœ–å®šç¾©åŒ…ã€‚ */
    fun syncNow() {
        val pc = syncComputer.value ?: return
        if (syncStatus.value is SyncStatus.Running) return
        syncStatus.value = SyncStatus.Running(0, 0)
        scope.launch {
            val (host, port) = syncHostPort()
            val busy = recording.value?.dir?.name
            val rides = SessionDir.list(sessionsRoot).map { it.dir.name }.filter { it != busy && !it.startsWith("DEMO") }
            val work = Path(platform.cacheDir, "sync")
            syncStatus.value = try {
                val out = platform.syncNow(host, port, syncMe, pc, rides, { name ->
                    runCatching {
                        val f = Path(work, "$name.xbl")
                        rx.session.XblPack.pack(Path(sessionsRoot, name), f, Path(work, "stage_$name"), rx.session.ShareExport.Mode.DIAGNOSTIC, "ReX ${platform.appVersion}")
                        f
                    }.getOrNull()
                }, mapDefsRequest(), tunePackRequest()) { done, total -> syncStatus.value = SyncStatus.Running(done, total) }
                val saved = out.defs?.let { saveMapDefs(it.encodeToByteArray()) == null } == true
                val tpErr = out.tunePack?.let { tuning.savePack(it) }
                log("Synced with ${pc.name}: ${out.uploaded.size} uploaded, ${out.alreadyThere} already there, ${out.failed.size} failed" +
                    (out.defsError?.let { "; map definitions: $it" } ?: if (saved) "; map definitions updated" else "") +
                    (out.tunePackError?.let { "; tune pack: $it" } ?: tpErr?.let { "; tune pack not saved: $it" } ?: if (out.tunePack != null) "; tune pack updated" else ""))
                SyncStatus.Done(out, saved, out.tunePack != null && tpErr == null)
            } catch (e: SyncRefusedException) {
                SyncStatus.Failed(e.reason)
            } catch (e: Exception) {
                SyncStatus.Failed(e.message ?: e::class.simpleName ?: "error")
            } finally {
                runCatching { Fs.delete(work) }
            }
        }
    }

    /** è¦å“ªå€‹åž‹è™Ÿçš„å®šç¾©åŒ…ï¼šé€™æ¬¡ï¼ˆæˆ–ä¸Šæ¬¡ï¼‰é€£ç·šè®€åˆ°çš„ ECU åž‹è™Ÿï¼›éƒ½æ²’æœ‰å°±ç…§ç›®å‰ç”¨çš„å®šç¾©æª”å¹³å°ã€ä¸ç¯©ç‰ˆæœ¬ã€‚ */
    private fun mapDefsRequest(): Map<String, String> {
        val v = prefs.getString("lastVehicle", null)?.split('|')
        return if (v != null && v.size >= 3 && v[0].isNotEmpty()) mapOf("map_type" to v[0], "c" to v[1], "table_id" to v[2])
        else mapOf("platform" to (builtinKey.value ?: "S3"))
    }

    /** è¦å“ªå°è»Šçš„èª¿æ ¡åŒ…ï¼šé€™æ¬¡ï¼ˆæˆ–ä¸Šæ¬¡ï¼‰é€£ç·šè®€åˆ°çš„ ECU åž‹è™Ÿï¼›æ²’è®€éŽå°±ä¸è¦ã€‚ */
    private fun tunePackRequest(): Map<String, String>? {
        val v = prefs.getString("lastVehicle", null)?.split('|') ?: return null
        return if (v.size >= 3 && v[0].isNotEmpty() && v[2].isNotEmpty()) mapOf("map_type" to v[0], "c" to v[1], "table_id" to v[2]) else null
    }

    /** å³æ™‚èª¿æ ¡ï¼ˆ1.0ï¼‰ã€‚ */
    val tuning = Tuning(this, scope)

    // ---------------- æ²¹åœ–é ï¼ˆåªçœ‹ä¸æ”¹ï¼‰ ----------------
    private val mapDefsDir: Path get() = Path(platform.filesDir, "mapdefs")

    /** å­˜è‘—çš„æ²¹åœ–å®šç¾©åŒ…ï¼šå¹³å°ä»£è™Ÿï¼ˆS3ã€X2â€¦ï¼‰â†’ å®šç¾©ã€‚ */
    val mapDefs = MutableStateFlow<Map<String, rx.session.MapDefs>>(emptyMap())

    init {
        scope.launch {
            mapDefs.value = Fs.list(mapDefsDir).filter { it.name.endsWith(".json") }.mapNotNull { f ->
                runCatching { rx.session.MapDefs.parse(Fs.readText(f)) }.getOrNull()?.let { it.platform to it }
            }.toMap()
        }
    }

    /** æ”¶ä¸‹ä¸€ä»½å®šç¾©åŒ…ï¼ˆXB åŒæ­¥ä¾†çš„æˆ–ä½¿ç”¨è€…é¸çš„æª”ï¼‰ã€‚æˆåŠŸå›ž nullï¼Œå¦å‰‡å›žåŽŸå› ã€‚ */
    fun saveMapDefs(bytes: ByteArray): String? {
        val d = try { rx.session.MapDefs.parse(bytes.decodeToString()) } catch (e: Exception) { return e.message ?: "invalid" }
        if (d.platform.isBlank() || d.platform.any { !it.isLetterOrDigit() && it != '_' }) return "invalid platform"
        Fs.writeBytes(Path(mapDefsDir, "${d.platform}.json"), bytes)
        mapDefs.value = mapDefs.value + (d.platform to d)
        log("Map definitions: ${d.tables.size} tables for ${d.mapType.ifEmpty { d.platform }} C${d.c ?: "*"} (${d.app})")
        return null
    }

    /** ç›®å‰é€™å° ECUï¼ˆæ²’é€£å°±ç”¨ç›®å‰çš„å®šç¾©æª”å¹³å°ï¼‰ç”¨çš„æ²¹åœ–å®šç¾©ã€‚ */
    fun currentMapDefs(): rx.session.MapDefs? {
        val key = session?.platform?.value?.controlFile ?: builtinKey.value ?: return mapDefs.value.values.firstOrNull()
        return mapDefs.value[key]
    }

    /** å¾ž ECU è®€ä¸€å¼µè¡¨çš„æ¯ä¸€åˆ—ï¼ˆåŽŸå§‹å€¼ï¼‰ï¼›è®€ä¸åˆ°å›ž null å’ŒåŽŸå› ã€‚ */
    suspend fun readMapRows(id: Int, rows: Int, cols: Int, bytes: Int): Result<List<LongArray>> {
        val s = session ?: return Result.failure(IllegalStateException("not connected"))
        val out = ArrayList<LongArray>(rows)
        for (r in 0 until rows) {
            val d = s.readObject(0x3000 + id, r, block = cols * bytes > 4).getOrElse { return Result.failure(it) }.first
            out += rx.session.MapDefs.decodeRow(d, cols, bytes) ?: return Result.failure(IllegalStateException("row $r: ${d.size} bytes, expected ${cols * bytes}"))
        }
        return Result.success(out)
    }

    // ---------------- éŒ„è£½ ----------------
    /** é€™æ¬¡é€£ç·šè®€åˆ°çš„è»Šå­åž‹è™Ÿï¼ˆè»Šç¨®ä»£ç¢¼ã€Vï¼Cï¼Aï¼‰ï¼›æ›é€£ç·šå°±é‡è®€ã€‚ */
    private var vehicleInfo: Map<String, String>? = null
    private var vehicleInfoFor: Pair<Session, Long>? = null
    private var startingRecording = false

    /**
     * è®€ ECU çš„åž‹è™Ÿï¼š0x1018 sub 6ï¼8ï¼9ï¼Vï¼Cï¼Aï¼Œè¡¨ 1001ï¼è»Šç¨®ä»£ç¢¼ï¼ˆä¾‹ 05_18_10_01ï¼‰ã€‚å”¯è®€ï¼Œæ¯æ¬¡é€£ç·šåªè®€ä¸€æ¬¡ï¼Œ
     * å¸¶é€² loga è¡¨é ­çš„ Table ID èˆ‡ .xbl çš„è»Šå­åž‹è™Ÿã€‚è®€ä¸åˆ°å°±ç©ºè‘—ï¼Œä¸å½±éŸ¿éŒ„è£½ã€‚
     */
    /** èª¿æ ¡ç”¨ï¼šé€™æ¢é€£ç·šè®€åˆ°çš„åž‹è™Ÿï¼ˆåŒ [readVehicle]ï¼Œè®€éŽå°±ä¸å†è®€ï¼‰ã€‚ */
    /** é€™æ¢é€£ç·šä¸Š ECU çš„åž‹è™Ÿã€‚[fresh]ï¼ä¸ç”¨å¿«å–ã€ä¸€å®šé‡è®€ï¼ˆé–‹å§‹èª¿æ ¡æ™‚ï¼‰ã€‚ */
    internal suspend fun vehicleOf(s: Session, fresh: Boolean = false): Map<String, String> = readVehicle(s, fresh)

    private suspend fun readVehicle(s: Session, fresh: Boolean = false): Map<String, String> {
        // å¿«å–ç¶é€£ç·šä»£è™Ÿï¼šSession ç‰©ä»¶æœƒè·¨å¥½å¹¾æ¢ TCP é€£ç·šï¼Œé‡é€£å¾Œå¯èƒ½æ˜¯å¦ä¸€å° ECU
        if (!fresh && vehicleInfoFor?.let { it.first === s && it.second == s.generation } == true) vehicleInfo?.let { return it }
        val gen = s.generation
        val out = LinkedHashMap<String, String>()
        kotlinx.coroutines.withTimeoutOrNull(5_000) { s.loggedIn.first { it } }
        for ((sub, key) in listOf(6 to rx.session.XblPack.INFO_V, 8 to rx.session.XblPack.INFO_C, 9 to rx.session.XblPack.INFO_A)) {
            s.readObject(0x1018, sub, block = false).getOrNull()?.first?.takeIf { it.isNotEmpty() }?.let { d ->
                out[key] = ((d[0].toInt() and 0xFF) or (if (d.size > 1) (d[1].toInt() and 0xFF) shl 8 else 0)).toString()
            }
        }
        s.readObject(0x3000 + 1001, 0, block = false).getOrNull()?.first?.takeIf { it.size == 4 }?.let { d ->
            val v = (0 until 4).fold(0L) { a, i -> a or ((d[i].toLong() and 0xFF) shl (8 * i)) }
            out["Table ID"] = rx.session.XblPack.tableIdText(v)
        }
        log("ECU model: ${out["Table ID"] ?: "vehicle code not read"}, V${out[rx.session.XblPack.INFO_V] ?: "?"} C${out[rx.session.XblPack.INFO_C] ?: "?"}")
        vehicleInfo = out; vehicleInfoFor = s to gen
        // åŒæ­¥æ™‚è·Ÿ XB è¦é€™å€‹åž‹è™Ÿçš„æ²¹åœ–å®šç¾©åŒ…
        val mapType = s.platform.value?.let(rx.session.XblPack::mapType)
        if (mapType != null && out["Table ID"] != null) prefs.putString("lastVehicle", "$mapType|${out[rx.session.XblPack.INFO_C] ?: ""}|${out["Table ID"]}")
        return out
    }

    /** é–‹å§‹éŒ„è£½ã€‚å¯¦è»Šå…ˆè®€åž‹è™Ÿï¼ˆç´„ä¸€ç§’å…§ï¼‰å†é–‹æª”ï¼›é«”é©—æ¨¡å¼ä¸è®€ã€‚ */
    fun startRecording() {
        val s = session ?: return
        if (recording.value != null || startingRecording) return
        startingRecording = true
        scope.launch {
            try {
                val vehicle = if (target.value is Target.Demo) emptyMap() else readVehicle(s)
                if (session === s) startRecordingNow(s, vehicle)
            } finally { startingRecording = false }
        }
    }

    private fun startRecordingNow(s: Session, vehicle: Map<String, String>) {
        val layout = currentLayout ?: return
        if (recording.value != null) return
        val label = if (target.value is Target.Demo) "DEMO" else "ECU"
        val dir = Recorder.newSessionDir(sessionsRoot, label)
        val info = mapOf(
            "ECU SN" to (if (label == "DEMO") "REPLAY" else ""),
            "Table ID" to (vehicle["Table ID"] ?: ""), "Product ID" to "",
        ) + vehicle.filterKeys { it != "Table ID" } + mapOf(
            "rx.version" to platform.appVersion,
            "rx.target" to (target.value?.toString() ?: ""),
            "rx.preset" to presetId,
            "rx.device" to platform.deviceName,
            "rx.node" to s.node.toString(),
        )
        val rec = Recorder(dir, layout, info,
            extras = (if (gpsEnabled.value) gps.logColumns() else emptyList()) + powerColumns(layout),
            nanoTime = platform::elapsedNanos, clockDomain = "platform.elapsedNanos")
        rec.onEvent(platform.elapsedNanos(), "Recording started: ${layout.table.entries.size} ch, ${layout.columns.size} columns")
        s.addListener(rec)
        liveMarks.value = emptyList()
        recording.value = rec
        log("Recording -> ${dir.name}")
    }

    /**
     * ReX è‡ªå·±çš„æ¬„ä½ï¼šMGUï¼BMS é›»åŠŸçŽ‡ï¼ˆVÃ—Aï¼Œä¿ç•™ä¾†æºé›»æµæ­£è² è™Ÿï¼›BMS æ­£ï¼å……é›»ã€è² ï¼æ”¾é›»ï¼‰ã€‚æŽ¥åœ¨æœ€å¾Œã€VarID ç”¨ XTune æ²’ç”¨åˆ°çš„ -9100ï¼-9101ï¼Œ
     * å…¶ä»–æ¬„ä½é †åºä¸è®Šï¼ŒXTune å’Œå…¶ä»–å·¥å…·ç…§æ¨£è®€å‰é¢çš„å®˜æ–¹æ¬„ã€‚è»Šä¸Šæ²’ MGUï¼BMS å°±ä¸åŠ ã€‚
     */
    private fun powerColumns(layout: DecodedLayout): List<Recorder.ExtraColumn> = buildList {
        fun pair(v: Int, a: Int) = layout.indexOf(v) >= 0 && layout.indexOf(a) >= 0
        fun w(raw: LongArray, v: Int, a: Int) = DerivedChannels.product(layout.physical(v, raw), layout.physical(a, raw))
        if (pair(163, 164)) add(Recorder.ExtraColumn(DerivedChannels.MGU_POWER, "ReX", "MGU_Power", 0) { w(it, 163, 164) })
        if (pair(1432, 1433)) add(Recorder.ExtraColumn(DerivedChannels.BMS_POWER, "ReX", "BMS_Power", 0) { w(it, 1432, 1433) })
    }

    fun stopRecording() {
        val rec = recording.value ?: return
        session?.removeListener(rec)
        runCatching { rec.onEvent(platform.elapsedNanos(), "Recording stopped: ${rec.rounds} rounds") }
        try {
            rec.close()
        } catch (e: Exception) {
            // æ”¶ä¸å®Œï¼ˆä¾‹ï¼šå„²å­˜ç©ºé–“æ»¿äº†ï¼‰ï¼šé—œæª”æ”¾æ£„æ²’å¯«å‡ºåŽ»çš„éƒ¨åˆ†ï¼Œé€™ç­†éŒ„è£½çš„ meta çœ‹å¾—å‡ºæ²’æ”¶å®Œ
            rec.abandon()
            log("Recording did not finalize: ${e.message ?: e::class.simpleName}")
        }
        recording.value = null
        liveMarks.value = emptyList()
        log("Recording stopped: ${rec.rounds} rounds, ${rec.frames} frames")
    }

    /** éŒ„è£½ä¸­æ‰“ä¸€å€‹æ¨™è¨˜ï¼›[label] æ‹¿åˆ°é€™ç­†éŒ„è£½è£¡çš„ç·¨è™Ÿï¼ˆå¾ž 1 èµ·ï¼‰ã€‚æ²’åœ¨éŒ„å›ž nullã€‚ */
    fun mark(label: (Int) -> String): Recorder.Mark? {
        val rec = recording.value ?: return null
        val m = rec.mark(label) ?: return null
        liveMarks.value = rec.marks
        val text = "Mark: ${label(m.n)}"
        uplink.value?.onEvent(platform.elapsedNanos(), text)
        log(text)
        return m
    }

    companion object {
        val DEFAULT_MONITOR = listOf(26, 34, 55, 25, 35, 45, 33, 29, 130, 62, 20, 124, 24, 22, 30, 44, 46, 51, 52, 61, 66, 70, 72, 77, 78)
        /**
         * é€²éšŽç›´å‘å…©æ¢ `RaceDBVars_V`="25,34"ï¼ˆSAã€TPS%ï¼‰ã€é€²éšŽæ©«å‘æ–œæ¢ `RaceDBVars_H`="34"ã€
         * å·¡èˆªå…©æ ¼ `SimpleDBVars`="34,55"ï¼ˆTPS%ã€AFR_WBO2ï¼‰ã€‚
         */
        val DEFAULT_SLOTS = mapOf(
            // åªæ”¾æ¯å°è»Šéƒ½æœ‰çš„é€šé“ï¼ˆBMSï¼MGU æ²’è£å°±æ²’æœ‰ï¼‰ï¼šGPS è»Šé€Ÿã€TPSã€å¹³å‡æ²¹è€—ã€Fuel_CLã€é¦¬åŠ›ã€æ‰­åŠ›
            "race1" to PhoneGps.SPEED_ID, "race2" to 34, "race3" to 53, "race4" to 22, "raceH" to 34,
            "cruise1" to 34, "cruise2" to PhoneGps.SPEED_ID, "cruise3" to 22, "cruise4" to 53, "cruise5" to 1420, "cruise6" to 1427,
        )
        const val AUTO_RECORD_DEFAULT = false
        const val UPLINK_PORT = 6680
        const val SYNC_TOKEN_SLOT = "syncToken"
        val SLOT_MAX = mapOf("race" to 4, "cruise" to 6)

        /**
         * å„€è¡¨ç‡ˆè™Ÿï¼å¤šåŠŸèƒ½éˆ•è¦çš„ç‹€æ…‹é€šé“ï¼Œé è¨­çµ„æ²’æœ‰å°±é€£ç·šæ™‚è£œä¸Šï¼šFuel5 #4ï¼ˆATï¼‰ã€Mode1 #9ï¼ˆéŽç†±ï¼‰ã€Malf8 #16ï¼ˆå¼•æ“Žç‡ˆï¼‰ã€
         * TCStatus #125ï¼ˆTCï¼‰ã€MGU_Mode2ï¼4 #160ï¼162ï¼‹MGU_Energy_Percent #1398ï¼ˆEBï¼‰ã€IOModule_Indicator_Status #973ï¼ˆPitï¼LCï¼‰ã€‚
         */
        val DASH_CHANNELS = listOf(4, 9, 16, 125, 130, 160, 162, 973, 1398)
        /**
         * é–‹é—œç‹€æ…‹è¦ç›´æŽ¥è®€ ECU ç‰©ä»¶çš„å„€è¡¨éˆ•ï¼ˆXTune é€™ä¸‰é¡†è®€çš„ä¹Ÿæ˜¯æ ¡æ­£è¡¨é–‹é—œï¼‰ã€‚
         * TC çš„å³æ™‚é€šé“ TCStatus.TCEnable åœ¨é–‹é—œæ‰“é–‹ã€è»Šå­éœæ­¢æ™‚ä»æ˜¯ 0ï¼ˆå¯¦è»Šï¼‰ï¼Œé¨Žä¹˜ä¸­ä¾†å›žè·³ï¼›EB æ²’æœ‰å°æ‡‰çš„å³æ™‚é€šé“ã€‚
         * Pitï¼LC çš„å³æ™‚ä½å…ƒå°±æ˜¯åŽŸç‰ˆç”¨çš„ä¾†æºï¼Œä¸å¿…å¦è®€ã€‚
         */
        val ECU_SWITCH_FUNS = setOf(DashFn.AT, DashFn.TC, DashFn.EB)
        val RPM_MAXES = listOf(10, 12, 16)

        fun tableFor(p: Presets.Preset, reg: ChannelRegistry): rx.protocol.ChannelTable {
            val base = if (p.id == Presets.ALL_CHANNELS.id) Presets.allAbsids(reg) else p.absids
            return Presets.table(p.copy(absids = base + DASH_CHANNELS), reg)
        }
    }
}

/** å·²éŒ„è£½çš„ session å¤¾ã€‚ */
data class SessionDir(val dir: Path, val sizeBytes: Long, val rounds: Long?, val frames: Long?, val marks: List<Recorder.Mark> = emptyList()) {
    companion object {
        private val ROUNDS = Regex("\"rounds\": (\\d+)")
        private val FRAMES = Regex("\"frames\": (\\d+)")
        private const val MAX_EVENTS_FOR_MARKS = 2L shl 20
        fun list(root: Path): List<SessionDir> = Fs.list(root).filter { Fs.isDir(it) }
            .sortedByDescending { it.name.substringAfter('_') } // ä¾æ™‚é–“ï¼ˆECU_ï¼DEMO_ å‰ç¶´ä¸å½±éŸ¿ï¼‰ï¼Œæœ€æ–°åœ¨ä¸Š
            .map { d ->
                val metaFile = Path(d, "meta.json")
                val meta = if (Fs.exists(metaFile)) Fs.readText(metaFile) else ""
                // äº‹ä»¶æª”é€šå¸¸åªæœ‰å¹¾å KBï¼›ç•°å¸¸å¤§çš„ä¸ç‚ºäº†åˆ—æ¨™è¨˜æ•´æª”è®€é€²ä¾†
                val events = Path(d, "events.jsonl")
                val marks = if (Fs.size(events) in 1..MAX_EVENTS_FOR_MARKS) runCatching { Recorder.parseMarks(Fs.readText(events)) }.getOrDefault(emptyList()) else emptyList()
                SessionDir(d, Fs.walkFiles(d).sumOf { Fs.size(it) },
                    ROUNDS.find(meta)?.groupValues?.get(1)?.toLong(), FRAMES.find(meta)?.groupValues?.get(1)?.toLong(), marks)
            }
    }
}





