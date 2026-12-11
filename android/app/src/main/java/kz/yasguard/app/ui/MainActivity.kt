package kz.yasguard.app.ui

import android.Manifest
import android.app.AppOpsManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kz.yasguard.app.data.ApiClient
import kz.yasguard.app.data.ContextEvent
import kz.yasguard.app.data.LiveCallCoaching
import kz.yasguard.app.data.Prefs
import kz.yasguard.app.data.Risk
import kz.yasguard.app.data.Verdict
import kz.yasguard.app.guard.GuardForegroundService
import kz.yasguard.app.guard.LiveCallSpeechHelper
import kz.yasguard.app.guard.YasGuardNotificationListener
import kz.yasguard.app.ml.ContextFusionEngine

/**
 * Pause. — 10-screen Android UI faithfully implementing PAUSE1.2.fig.
 *
 * Receives Android Share Intents ("Share -> Pause.") from WhatsApp, Telegram, SMS, Chrome,
 * and Gallery for text, URLs, screenshots, and voice notes.
 */
class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var api: ApiClient
    private lateinit var speech: SpeechHelper

    private val sharedTextState = mutableStateOf<String?>(null)
    private val sharedMediaState = mutableStateOf<Pair<Uri, Boolean>?>(null)
    private val resumeTickState = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        api = ApiClient { prefs.backendUrl }
        speech = SpeechHelper(this)
        ContextFusionEngine.ensureLoaded(this)

        handleIncomingShare(intent)

        setContent {
            PauseTheme {
                PauseApp(
                    prefs = prefs,
                    api = api,
                    speech = speech,
                    sharedText = sharedTextState.value,
                    sharedMedia = sharedMediaState.value,
                    resumeTick = resumeTickState.value,
                    onConsumedShare = {
                        sharedTextState.value = null
                        sharedMediaState.value = null
                    },
                    onStartGuardService = { startGuardService() },
                    onOpenCallScreeningRole = { requestCallScreeningRole() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTickState.value++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShare(intent)
    }

    private fun handleIncomingShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mime = intent.type ?: return
        when {
            mime == "text/plain" -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedTextState.value = it }
            mime.startsWith("image/") -> extractSharedUri(intent)?.let { sharedMediaState.value = it to false }
            mime.startsWith("audio/") -> extractSharedUri(intent)?.let { sharedMediaState.value = it to true }
        }
    }

    private fun extractSharedUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    private fun startGuardService() {
        ContextCompat.startForegroundService(this, Intent(this, GuardForegroundService::class.java))
    }

    private fun requestCallScreeningRole() {
        val rm = getSystemService(Context.ROLE_SERVICE) as? RoleManager ?: return
        if (rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            @Suppress("DEPRECATION")
            startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), 2001)
        }
    }

    override fun onDestroy() {
        speech.shutdown()
        super.onDestroy()
    }
}

private enum class Screen(val depth: Int) {
    WELCOME(0), HOME(1), MESSAGE(2), CALL(2), HELP(2), OTHER(2), LIVE_LISTEN(3), GUARD(3), RESULT(3)
}

@Composable
private fun PauseApp(
    prefs: Prefs,
    api: ApiClient,
    speech: SpeechHelper,
    sharedText: String?,
    sharedMedia: Pair<Uri, Boolean>?,
    resumeTick: Int,
    onConsumedShare: () -> Unit,
    onStartGuardService: () -> Unit,
    onOpenCallScreeningRole: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var screen by remember { mutableStateOf(Screen.HOME) }
    var lang by remember { mutableStateOf(prefs.language) }
    var inputText by remember { mutableStateOf("") }
    var urlText by remember { mutableStateOf("") }
    var phoneText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var verdict by remember { mutableStateOf<Verdict?>(null) }
    var lastCheckedPreview by remember { mutableStateOf("") }
    var showAiDetails by remember { mutableStateOf(false) }

    // Opt-in Live Call Co-Pilot state
    var liveListening by remember { mutableStateOf(false) }
    var liveTranscript by remember { mutableStateOf("") }
    var liveInterim by remember { mutableStateOf("") }
    var liveCoaching by remember { mutableStateOf<LiveCallCoaching?>(null) }
    var liveError by remember { mutableStateOf<String?>(null) }
    var liveSpokenHigh by remember { mutableStateOf(false) }
    val liveSpeech = remember { LiveCallSpeechHelper(context) }

    DisposableEffect(Unit) {
        onDispose { liveSpeech.stop() }
    }

    fun analyzeLiveText(rawText: String) {
        val cleaned = rawText.trim()
        if (cleaned.length < 4) return
        scope.launch {
            val res = api.analyzeLiveCall(cleaned, lang, durationSec = 45)
            liveCoaching = res
            if (prefs.autoSpeak && res.risk == Risk.HIGH && !liveSpokenHigh) {
                liveSpokenHigh = true
                speech.speak("${res.headline(lang)}. ${res.reply(lang)}", lang)
            }
        }
    }

    fun beginLiveMic() {
        liveError = null
        liveListening = true
        liveSpokenHigh = false
        liveSpeech.start(
            lang = lang,
            onPartial = { partial ->
                liveInterim = partial
                analyzeLiveText("$liveTranscript $partial")
            },
            onFinal = { chunk ->
                liveTranscript = "$liveTranscript $chunk".trim()
                liveInterim = ""
                analyzeLiveText(liveTranscript)
            },
            onError = { msg ->
                liveError = msg
                liveListening = false
            },
        )
    }

    fun stopLiveMic() {
        liveListening = false
        liveInterim = ""
        liveSpeech.stop()
    }

    val requestAudioPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) beginLiveMic()
        else liveError = "Microphone permission is needed to listen on speakerphone."
    }

    fun presentVerdict(v: Verdict) {
        verdict = v
        errorMsg = null
        loading = false
        showAiDetails = false
        screen = Screen.RESULT
        if (prefs.autoSpeak) {
            speech.speak(v.explanation(lang), lang)
        }
    }

    fun runTextOrUrlCheck(raw: String, deep: Boolean = false) {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return
        lastCheckedPreview = cleaned
        loading = true
        errorMsg = null
        scope.launch {
            val isUrl = !cleaned.contains(" ") && cleaned.contains(".")
            val v = if (isUrl && !deep) api.analyzeUrl(cleaned) else api.analyzeText(cleaned, deep)
            presentVerdict(v)
        }
    }

    fun runPhoneCheck(raw: String) {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return
        lastCheckedPreview = cleaned
        loading = true
        errorMsg = null
        scope.launch {
            val v = api.analyzePhone(cleaned)
            presentVerdict(v)
        }
    }

    fun runMediaCheck(uri: Uri, isAudio: Boolean) {
        loading = true
        errorMsg = null
        scope.launch {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Cannot read file")
                val mime = context.contentResolver.getType(uri)
                    ?: if (isAudio) "audio/ogg" else "image/jpeg"
                lastCheckedPreview = if (isAudio) "[Voice note]" else "[Screenshot]"
                val res = api.analyzeMedia(bytes, if (isAudio) "voice.ogg" else "shot.jpg", mime, isAudio)
                res.onSuccess { presentVerdict(it) }
                    .onFailure {
                        loading = false
                        errorMsg = it.message ?: "Media analysis failed (check backend connection)"
                    }
            } catch (e: Exception) {
                loading = false
                errorMsg = e.message ?: "Cannot open file"
            }
        }
    }

    LaunchedEffect(sharedText, sharedMedia) {
        if (sharedText != null) {
            inputText = sharedText
            onConsumedShare()
            runTextOrUrlCheck(sharedText)
        } else if (sharedMedia != null) {
            val (uri, isAudio) = sharedMedia
            onConsumedShare()
            runMediaCheck(uri, isAudio)
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runMediaCheck(uri, isAudio = false)
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runMediaCheck(uri, isAudio = true)
    }
    val requestPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onStartGuardService()
    }

    fun triggerLiveCallDemo() {
        val demoVerdict = ContextFusionEngine.score(
            context,
            ContextEvent(
                unknownCaller = true,
                foreignOrVoip = true,
                callDurationSec = 250,
                bankAppOpenedDuringCall = true,
                otpSmsArrivedDuringCall = true,
                bankAppName = "Kaspi.kz",
            ),
        )
        ContextFusionEngine.launchIntervention(context, demoVerdict)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PauseColors.Bg),
    ) {
        // Directional animated page transitions between screens
        AnimatedContent(
            targetState = screen,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                val forward = targetState.depth >= initialState.depth
                val slideIn = slideInHorizontally(tween(260)) { full -> if (forward) full / 6 else -full / 6 }
                val slideOut = slideOutHorizontally(tween(180)) { full -> if (forward) -full / 10 else full / 10 }
                (slideIn + fadeIn(tween(240))) togetherWith (slideOut + fadeOut(tween(150)))
            },
            label = "pause_screen_transition",
        ) { target ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 16.dp),
            ) {
                when (target) {
                    Screen.WELCOME -> WelcomeScreen(
                        lang = lang,
                        onPickLang = { chosen ->
                            lang = chosen
                            prefs.language = chosen
                        },
                        onStart = { screen = Screen.HOME },
                    )

                    Screen.HOME -> HomeScreen(
                        lang = lang,
                        onBrandClick = { screen = Screen.WELCOME },
                        onGuardClick = { screen = Screen.GUARD },
                        onCheckMsg = { screen = Screen.MESSAGE },
                        onCheckCall = { screen = Screen.CALL },
                        onCheckOther = { screen = Screen.OTHER },
                        onGetHelp = { screen = Screen.HELP },
                    )

                    Screen.MESSAGE -> CheckMessageScreen(
                        lang = lang,
                        inputText = inputText,
                        onInputChange = { inputText = it },
                        loading = loading,
                        errorMsg = errorMsg,
                        onBack = { screen = Screen.HOME },
                        onCheck = { runTextOrUrlCheck(inputText, deep = false) },
                        onDeepCheck = { runTextOrUrlCheck(inputText, deep = true) },
                    )

                    Screen.RESULT -> ResultScreen(
                        lang = lang,
                        verdict = verdict,
                        showDetails = showAiDetails,
                        onToggleDetails = { showAiDetails = !showAiDetails },
                        onBack = { screen = Screen.MESSAGE },
                        onSpeak = { v -> speech.speak(v.explanation(lang), lang) },
                        onReportWrong = { v ->
                            scope.launch {
                                val ok = api.sendFeedback(lastCheckedPreview, v.risk, v.risk == Risk.LOW)
                                Toast.makeText(
                                    context,
                                    if (ok) "Feedback saved." else "Server offline — try again later.",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        onAlreadyResponded = { screen = Screen.HELP },
                        onCheckAnother = { screen = Screen.MESSAGE },
                    )

                    Screen.OTHER -> OtherChecksScreen(
                        lang = lang,
                        urlText = urlText,
                        onUrlChange = { urlText = it },
                        loading = loading,
                        errorMsg = errorMsg,
                        onBack = { screen = Screen.HOME },
                        onCheckUrl = { runTextOrUrlCheck(urlText, deep = false) },
                        onPickScreenshot = { pickImage.launch("image/*") },
                        onPickVoice = { pickAudio.launch("audio/*") },
                    )

                    Screen.CALL -> CheckCallScreen(
                        lang = lang,
                        phoneText = phoneText,
                        onPhoneChange = { phoneText = it },
                        loading = loading,
                        onBack = { screen = Screen.HOME },
                        onOpenLiveCoPilot = { screen = Screen.LIVE_LISTEN },
                        onCheckPhone = { runPhoneCheck(phoneText) },
                        onTestLiveCall = { triggerLiveCallDemo() },
                        onAlreadyShared = { screen = Screen.HELP },
                    )

                    Screen.LIVE_LISTEN -> LiveCallCoPilotScreen(
                        lang = lang,
                        listening = liveListening,
                        transcript = "$liveTranscript $liveInterim".trim(),
                        coaching = liveCoaching,
                        errorMsg = liveError,
                        familyName = prefs.familyName,
                        onBack = {
                            stopLiveMic()
                            screen = Screen.CALL
                        },
                        onTranscriptEdit = { edited ->
                            liveTranscript = edited
                            liveInterim = ""
                            analyzeLiveText(edited)
                        },
                        onToggleListen = {
                            if (liveListening) {
                                stopLiveMic()
                            } else {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) beginLiveMic()
                                else requestAudioPerm.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onSpeakCoach = {
                            liveCoaching?.let { c ->
                                speech.speak("${c.headline(lang)}. ${c.reply(lang)}", lang)
                            }
                        },
                        onDemoScamCall = {
                            stopLiveMic()
                            liveTranscript = ""
                            liveInterim = ""
                            liveCoaching = null
                            liveSpokenHigh = false
                            liveListening = true
                            scope.launch {
                                val lines = when (lang) {
                                    "ru" -> listOf(
                                        "Здравствуйте, я звоню из службы безопасности Kaspi банка.",
                                        "На ваше имя прямо сейчас пытаются оформить кредит, никому не говорите.",
                                        "Продиктуйте код из СМС и установите AnyDesk для защиты счёта.",
                                    )
                                    "kk" -> listOf(
                                        "Сәлеметсіз бе, мен Kaspi банктің қауіпсіздік қызметінен хабарласып тұрмын.",
                                        "Сіздің картаңыз бұғатталады, тез арада растау керек.",
                                        "Қазір келген SMS кодты айтыңызшы, ешкімге айтпаңыз.",
                                    )
                                    else -> listOf(
                                        "Hello, I am calling from Kaspi bank security department.",
                                        "Someone is trying to take a loan on your account right now.",
                                        "I need you to say me a code from SMS immediately to block the transfer.",
                                    )
                                }
                                for (line in lines) {
                                    liveTranscript = "$liveTranscript $line".trim()
                                    analyzeLiveText(liveTranscript)
                                    delay(1200)
                                }
                                liveListening = false
                            }
                        },
                        onClear = {
                            stopLiveMic()
                            liveTranscript = ""
                            liveInterim = ""
                            liveCoaching = null
                            liveError = null
                            liveSpokenHigh = false
                        },
                        onCallFamily = {
                            stopLiveMic()
                            val phone = prefs.familyPhone
                            val uri = if (phone.isNotBlank()) Uri.parse("tel:$phone") else Uri.parse("tel:")
                            context.startActivity(Intent(Intent.ACTION_DIAL, uri))
                        },
                    )

                    Screen.HELP -> GetHelpScreen(
                        lang = lang,
                        onBack = { screen = Screen.HOME },
                        onOpenGuard = { screen = Screen.GUARD },
                        onBackHome = { screen = Screen.HOME },
                    )

                    Screen.GUARD -> ProtectionScreen(
                        lang = lang,
                        prefs = prefs,
                        resumeTick = resumeTick,
                        onBack = { screen = Screen.HOME },
                        onChangeLang = { screen = Screen.WELCOME },
                        onStartGuard = {
                            val perms = buildList {
                                add(Manifest.permission.READ_PHONE_STATE)
                                add(Manifest.permission.READ_CONTACTS)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    add(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                            requestPerms.launch(perms.toTypedArray())
                        },
                        onOpenCallScreeningRole = onOpenCallScreeningRole,
                        onTestLiveCall = { triggerLiveCallDemo() },
                        onTestBackend = {
                            scope.launch {
                                val ok = api.isBackendOnline()
                                Toast.makeText(
                                    context,
                                    if (ok) "Pause. AI server connected." else "Offline (${prefs.backendUrl})",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                    )
                }
            }
        }

        // PAUSE 1.2 Solid Deep Indigo Bottom Tab Bar (hidden on 10 · Welcome)
        if (screen != Screen.WELCOME) {
            PauseBottomNav(
                lang = lang,
                active = when (screen) {
                    Screen.HOME -> "home"
                    Screen.HELP, Screen.GUARD -> "help"
                    else -> "check"
                },
                onSelect = { dest ->
                    if (liveListening) stopLiveMic()
                    screen = when (dest) {
                        "home" -> Screen.HOME
                        "help" -> Screen.HELP
                        else -> Screen.MESSAGE
                    }
                },
            )
        }
    }
}

/** PAUSE 1.2 inner header: white rounded Back pill (#FFFFFF + #D9D5EE border) + mono "Pause". */
@Composable
private fun InnerTopBar(backLabel: String, onBack: () -> Unit, onBrand: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val pillShape = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .clip(pillShape)
                .background(PauseColors.Surface)
                .border(1.dp, PauseColors.Border, pillShape)
                .clickable(onClick = onBack)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("←", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = PauseColors.Ink)
            Text(backLabel, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = PauseColors.Ink)
        }
        Text(
            text = "Pause",
            fontFamily = FontFamily.Monospace,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = PauseColors.Ink,
            modifier = Modifier.clickable(onClick = onBrand).padding(vertical = 6.dp),
        )
    }
}

/** PAUSE 1.2 Solid Deep Indigo (#211E5B) Bottom Tab Bar with Luminous Yellow (#F5F887) active pill. */
@Composable
private fun PauseBottomNav(lang: String, active: String, onSelect: (String) -> Unit) {
    val homeLbl = when (lang) { "kk" -> "Басты"; "ru" -> "Главная"; else -> "Home" }
    val checkLbl = when (lang) { "kk" -> "Тексеру"; "ru" -> "Проверка"; else -> "Check" }
    val helpLbl = when (lang) { "kk" -> "Көмек"; "ru" -> "Помощь"; else -> "Help" }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PauseColors.Navy)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavTabItem(homeLbl, "home", active == "home") { onSelect("home") }
        NavTabItem(checkLbl, "check", active == "check") { onSelect("check") }
        NavTabItem(helpLbl, "help", active == "help") { onSelect("help") }
    }
}

@Composable
private fun NavTabItem(label: String, iconKind: String, selected: Boolean, onClick: () -> Unit) {
    val pillBg by animateColorAsState(
        targetValue = if (selected) PauseColors.Yellow else Color.Transparent,
        animationSpec = tween(200),
        label = "tab_pill_bg",
    )
    val iconColor by animateColorAsState(
        targetValue = if (selected) PauseColors.Ink else Color.White,
        animationSpec = tween(200),
        label = "tab_icon_color",
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .width(50.dp)
                .height(27.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(pillBg),
            contentAlignment = Alignment.Center,
        ) {
            NavGlyphIcon(kind = iconKind, color = iconColor)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = Color.White,
        )
    }
}

@Composable
private fun NavGlyphIcon(kind: String, color: Color) {
    Canvas(modifier = Modifier.size(19.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            "home" -> {
                val p = Path().apply {
                    moveTo(w * 0.14f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.46f)
                    lineTo(w * 0.86f, h * 0.86f)
                    lineTo(w * 0.62f, h * 0.86f)
                    lineTo(w * 0.62f, h * 0.60f)
                    lineTo(w * 0.38f, h * 0.60f)
                    lineTo(w * 0.38f, h * 0.86f)
                    lineTo(w * 0.14f, h * 0.86f)
                    close()
                }
                drawPath(p, color = color, style = stroke)
            }
            "check" -> {
                drawCircle(
                    color = color,
                    radius = w * 0.30f,
                    center = Offset(w * 0.44f, h * 0.44f),
                    style = stroke,
                )
                drawLine(
                    color = color,
                    start = Offset(w * 0.66f, h * 0.66f),
                    end = Offset(w * 0.88f, h * 0.88f),
                    strokeWidth = 1.9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            else -> {
                drawCircle(
                    color = color,
                    radius = w * 0.38f,
                    center = Offset(w * 0.50f, h * 0.50f),
                    style = stroke,
                )
                val q = Path().apply {
                    moveTo(w * 0.39f, h * 0.39f)
                    cubicTo(w * 0.40f, h * 0.27f, w * 0.61f, h * 0.27f, w * 0.60f, h * 0.42f)
                    cubicTo(w * 0.59f, h * 0.50f, w * 0.50f, h * 0.51f, w * 0.50f, h * 0.59f)
                }
                drawPath(q, color = color, style = stroke)
                drawCircle(color = color, radius = 1.2.dp.toPx(), center = Offset(w * 0.50f, h * 0.72f))
            }
        }
    }
}

/* ---------------- 10 · WELCOME & LANGUAGE ---------------- */
@Composable
private fun WelcomeScreen(lang: String, onPickLang: (String) -> Unit, onStart: () -> Unit) {
    Spacer(Modifier.height(22.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PauseDotMark(size = 43.dp, cornerRadius = 15.dp)
        Spacer(Modifier.width(12.dp))
        Text("Pause.", fontFamily = FontFamily.Serif, fontSize = 42.sp, color = PauseColors.Ink)
    }
    Spacer(Modifier.height(26.dp))
    PauseHeroStage(engravingColor = PauseColors.EngravingViolet, engravingAlpha = 0.36f) {
        EyebrowText("SCAM SAFETY FOR KAZAKHSTAN")
        Spacer(Modifier.height(10.dp))
        Text(
            text = when (lang) {
                "kk" -> "Сәл тоқтаңыз.\nӘрекет алдында."
                "ru" -> "Сделайте паузу.\nПрежде чем действовать."
                else -> "Take a breath.\nBefore you act."
            },
            fontFamily = FontFamily.Serif,
            fontSize = 38.sp,
            lineHeight = 42.sp,
            color = PauseColors.Ink,
        )
    }
    Spacer(Modifier.height(28.dp))
    Text(
        text = when (lang) { "kk" -> "Тілді таңдаңыз"; "ru" -> "Выберите язык"; else -> "Choose your language" },
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = PauseColors.Ink,
    )
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = PauseColors.Border)
    PauseListRow("Қазақша", trailingText = if (lang == "kk") "✓" else "→", trailingColor = PauseColors.Ink) { onPickLang("kk") }
    PauseListRow("Русский", trailingText = if (lang == "ru") "✓" else "→", trailingColor = PauseColors.Ink) { onPickLang("ru") }
    PauseListRow("English", trailingText = if (lang == "en") "✓" else "→", trailingColor = PauseColors.Ink) { onPickLang("en") }
    Spacer(Modifier.height(28.dp))
    PausePrimaryButton(
        text = when (lang) { "kk" -> "Қорғанысты бастау"; "ru" -> "Включить защиту"; else -> "Start protection" },
        onClick = onStart,
    )
}

/* ---------------- 01 · HOME ---------------- */
@Composable
private fun HomeScreen(
    lang: String,
    onBrandClick: () -> Unit,
    onGuardClick: () -> Unit,
    onCheckMsg: () -> Unit,
    onCheckCall: () -> Unit,
    onCheckOther: () -> Unit,
    onGetHelp: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.clickable(onClick = onBrandClick),
        ) {
            PauseDotMark(size = 31.dp, cornerRadius = 12.dp)
            Text("Pause.", fontFamily = FontFamily.Serif, fontSize = 30.sp, color = PauseColors.Ink)
        }
        HeaderPillBadge(
            text = when (lang) { "kk" -> "ҚОРҒАНЫС"; "ru" -> "ЗАЩИТА"; else -> "SCAM SAFETY" },
            background = PauseColors.Lilac,
            onClick = onGuardClick,
        )
    }

    // Open editorial hero with Signal engraving + breathing yellow Pause seal
    PauseHeroStage(engravingColor = PauseColors.EngravingViolet, engravingAlpha = 0.23f) {
        EyebrowText(when (lang) { "kk" -> "ҚАДАМ АЛДЫНДА"; "ru" -> "ПАУЗА ПЕРЕД ШАГОМ"; else -> "THE MOMENT BEFORE" })
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = buildAnnotatedString {
                    when (lang) {
                        "kk" -> { append("Сәл\n"); withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("тоқтаңыз.") } }
                        "ru" -> { append("Сделайте\n"); withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("паузу.") } }
                        else -> { append("Take a\n"); withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("breath.") } }
                    }
                },
                fontFamily = FontFamily.Serif,
                fontSize = 46.sp,
                lineHeight = 47.sp,
                color = PauseColors.Ink,
            )
            PauseHeroSeal(116.dp)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = when (lang) { "kk" -> "Әрекет етпес бұрын тексеріңіз."; "ru" -> "Проверьте, прежде чем действовать."; else -> "Check before you act." },
            fontSize = 17.sp,
            color = PauseColors.Ink,
        )
    }

    Spacer(Modifier.height(18.dp))
    HorizontalDivider(color = PauseColors.Border)
    PauseListRow(
        title = when (lang) { "kk" -> "Хабарламаны тексеру"; "ru" -> "Проверить сообщение"; else -> "Check a message" },
        subtitle = when (lang) { "kk" -> "SMS, WhatsApp және Telegram"; "ru" -> "ИИ проверит SMS, WhatsApp и Telegram"; else -> "AI checks SMS, WhatsApp and Telegram." },
        leadingMedallion = "✉",
        onClick = onCheckMsg,
    )
    PauseListRow(
        title = when (lang) { "kk" -> "Қоңырауды тексеру"; "ru" -> "Проверить звонок"; else -> "Check a call" },
        subtitle = when (lang) { "kk" -> "Қоңырау кезіндегі қауіпті белгілер"; "ru" -> "Признаки обмана и защита при звонке"; else -> "Red flags and live call warning." },
        leadingMedallion = "☎",
        onClick = onCheckCall,
    )
    PauseListRow(
        title = when (lang) { "kk" -> "Сілтеме, скриншот немесе дауыс"; "ru" -> "Ссылка, скриншот или голос"; else -> "Check a link, photo or voice" },
        subtitle = when (lang) { "kk" -> "Жалған Kaspi/eGov сайты, сурет, аудио"; "ru" -> "Поддельные сайты, фото и голосовые"; else -> "Fake links, screenshots and recordings." },
        leadingMedallion = "⎋",
        onClick = onCheckOther,
    )

    Spacer(Modifier.height(24.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = when (lang) { "kk" -> "Деректерді беріп қойдыңыз ба?"; "ru" -> "Уже успели ответить?"; else -> "Already shared something?" },
            fontSize = 15.sp,
            color = PauseColors.Muted,
        )
        Text(
            text = when (lang) { "kk" -> "Көмек →"; "ru" -> "Помощь →"; else -> "Get help →" },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = PauseColors.Ink,
            modifier = Modifier.clickable(onClick = onGetHelp).padding(vertical = 4.dp),
        )
    }
}

/* ---------------- 02 · CHECK A MESSAGE ---------------- */
@Composable
private fun CheckMessageScreen(
    lang: String,
    inputText: String,
    onInputChange: (String) -> Unit,
    loading: Boolean,
    errorMsg: String?,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onDeepCheck: () -> Unit,
) {
    InnerTopBar(if (lang == "kk") "Басты" else if (lang == "ru") "Главная" else "Home", onBack, onBack)
    PauseHeroStage(engravingColor = PauseColors.EngravingIndigo, engravingAlpha = 0.40f) {
        EyebrowText(if (lang == "kk") "ХАБАРЛАМАНЫ ТЕКСЕРУ" else if (lang == "ru") "ПРОВЕРКА СООБЩЕНИЯ" else "AI MESSAGE CHECK")
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (lang) { "kk" -> "Хабарламаны\nтексеріңіз."; "ru" -> "Проверьте\nсообщение."; else -> "Check a\nmessage." },
            fontFamily = FontFamily.Serif,
            fontSize = 44.sp,
            lineHeight = 46.sp,
            color = PauseColors.Ink,
        )
    }
    Spacer(Modifier.height(18.dp))
    Text(
        text = when (lang) { "kk" -> "Мәтінді осында қойыңыз"; "ru" -> "Вставьте текст сообщения"; else -> "Paste a text or message" },
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        color = PauseColors.Ink,
    )
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = inputText,
        onValueChange = onInputChange,
        shape = RoundedCornerShape(18.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = PauseColors.Surface,
            unfocusedContainerColor = PauseColors.Surface,
            focusedBorderColor = PauseColors.Indigo,
            unfocusedBorderColor = PauseColors.InputBorder,
        ),
        placeholder = { Text("Paste SMS, WhatsApp or Telegram text…", color = PauseColors.Muted, fontSize = 15.sp) },
        modifier = Modifier.fillMaxWidth().height(155.dp),
    )
    Spacer(Modifier.height(12.dp))
    Text(
        text = when (lang) {
            "kk" -> "Карта нөмірі, ЖСН және SMS кодтар ЖИ-ге жіберілмес бұрын жасырылады."
            "ru" -> "Номера карт, ИИН и SMS-коды скрываются до отправки в ИИ."
            else -> "Personal details and SMS codes are hidden before AI analysis."
        },
        fontSize = 14.sp,
        color = PauseColors.Muted,
        lineHeight = 20.sp,
    )
    if (loading) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = PauseColors.Navy, strokeWidth = 2.dp)
            Text("Checking…", fontSize = 14.sp, color = PauseColors.Ink)
        }
    }
    if (errorMsg != null) {
        Spacer(Modifier.height(12.dp))
        Text(errorMsg, fontSize = 13.5.sp, color = PauseColors.Danger)
    }
    Spacer(Modifier.height(20.dp))
    PausePrimaryButton(
        text = when (lang) { "kk" -> "ЖИ арқылы тексеру"; "ru" -> "Проверить с ИИ"; else -> "Check with AI" },
        enabled = !loading && inputText.isNotBlank(),
        onClick = onCheck,
    )
    Spacer(Modifier.height(10.dp))
    PauseOutlineButton(
        text = when (lang) { "kk" -> "Терең ЖИ тексеруі"; "ru" -> "Глубокая проверка ИИ"; else -> "Deep AI check" },
        onClick = { if (inputText.isNotBlank()) onDeepCheck() },
    )
}

/* ---------------- 03 · POSSIBLE SCAM & 06 · SAFE RESULT ---------------- */
@Composable
private fun ResultScreen(
    lang: String,
    verdict: Verdict?,
    showDetails: Boolean,
    onToggleDetails: () -> Unit,
    onBack: () -> Unit,
    onSpeak: (Verdict) -> Unit,
    onReportWrong: (Verdict) -> Unit,
    onAlreadyResponded: () -> Unit,
    onCheckAnother: () -> Unit,
) {
    if (verdict == null) { onBack(); return }
    val isSafe = verdict.risk == Risk.LOW
    val pct = (verdict.score * 100).toInt().coerceIn(0, 100)

    InnerTopBar(if (lang == "kk") "Артқа" else if (lang == "ru") "Назад" else "Message", onBack, onBack)

    // Open PAUSE 1.2 editorial result hero (crimson #842E2C for scam, emerald #23604C for safe)
    PauseHeroStage(
        engravingColor = if (isSafe) PauseColors.EngravingSafe else PauseColors.EngravingDanger,
        engravingAlpha = 0.42f,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EyebrowText("AI RESULT · $pct%", color = if (isSafe) PauseColors.Safe else PauseColors.Danger)
            IconMedallion(
                symbol = if (isSafe) "✓" else "△",
                background = if (isSafe) PauseColors.Surface else PauseColors.Peach,
                bordered = isSafe,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (isSafe) {
                when (lang) { "kk" -> "Қауіпсіз\nкөрінеді."; "ru" -> "Выглядит\nбезопасно."; else -> "Looks safe." }
            } else {
                when (lang) { "kk" -> "Алаяқтық\nболуы мүмкін."; "ru" -> "Похоже на\nобман."; else -> "Possible\nscam." }
            },
            fontFamily = FontFamily.Serif,
            fontSize = 46.sp,
            lineHeight = 48.sp,
            color = if (isSafe) PauseColors.Safe else PauseColors.Danger,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (isSafe) {
                when (lang) { "kk" -> "Алаяқтық белгілері табылмады."; "ru" -> "Признаков мошенничества не найдено."; else -> "No scam signs found." }
            } else {
                when (lang) { "kk" -> "Баспаңыз және жауап бермеңіз."; "ru" -> "Не нажимайте и не отвечайте."; else -> "Don't click or reply." }
            },
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = PauseColors.Ink,
        )
    }

    Spacer(Modifier.height(20.dp))
    Text(
        text = if (isSafe) "What AI checked" else "What AI noticed",
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = PauseColors.Ink,
    )
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = PauseColors.Border)
    Spacer(Modifier.height(10.dp))
    if (verdict.evidence.isNotEmpty() && !isSafe) {
        verdict.evidence.take(4).forEach { ev ->
            Text("•  $ev", fontSize = 15.sp, color = PauseColors.Ink, modifier = Modifier.padding(bottom = 5.dp))
        }
    }
    Text(
        text = verdict.explanation(lang),
        fontSize = 15.5.sp,
        fontWeight = FontWeight.Medium,
        color = PauseColors.Ink,
        lineHeight = 22.sp,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = if (lang == "kk") verdict.explanationRu else verdict.explanationKk,
        fontSize = 14.sp,
        color = PauseColors.Muted,
        lineHeight = 20.sp,
    )
    Spacer(Modifier.height(10.dp))
    HorizontalDivider(color = PauseColors.Border)

    if (!isSafe) {
        Spacer(Modifier.height(10.dp))
        PauseInlineCallout(
            leadingSymbol = "☎",
            text = when (lang) {
                "kk" -> "Банкке немесе туысыңызға өзіңіз білетін ресми нөмірмен қоңырау шалыңыз."
                "ru" -> "Позвоните в банк или родным по номеру, которому доверяете."
                else -> "Call the company or a family member on a number you trust."
            },
        )
    }

    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = PauseColors.Border)
    PauseListRow(
        title = when (lang) { "kk" -> "Дауыстап оқу"; "ru" -> "Прочитать вслух"; else -> "Read result aloud" },
        onClick = { onSpeak(verdict) },
    )
    val tierStr = when {
        verdict.offlineFallback -> "Tier 0 · Offline on-device"
        verdict.tierUsed == 3 -> "Tier 3 · Local ML + Deep AI"
        verdict.tierUsed == 1 -> "Tier 1 · Offline ML + Rules"
        else -> "Tier 0 · Rules / URL"
    }
    val cachedTag = if (verdict.signals["cache_hit"] == 1.0) " · Cached" else ""
    PauseListRow(
        title = "AI details ($tierStr$cachedTag)",
        trailingText = if (showDetails) "−" else "+",
        onClick = onToggleDetails,
    )
    if (showDetails) {
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Scam type: ${verdict.scamType}", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = PauseColors.Muted)
            val sig = verdict.signals.entries.joinToString("  ") { "${it.key}=${it.value}" }
            if (sig.isNotBlank()) Text("Signals: $sig", fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = PauseColors.Muted)
            if (!verdict.extractedText.isNullOrBlank()) {
                Text("Extracted: ${verdict.extractedText}", fontSize = 12.sp, color = PauseColors.Muted)
            }
        }
        HorizontalDivider(color = PauseColors.Border)
    }
    PauseListRow(
        title = when (lang) { "kk" -> "Қате туралы хабарлау"; "ru" -> "Сообщить об ошибке"; else -> "Report wrong result" },
        trailingColor = PauseColors.Muted,
        onClick = { onReportWrong(verdict) },
    )

    Spacer(Modifier.height(18.dp))
    if (isSafe) {
        PausePrimaryButton(
            text = when (lang) { "kk" -> "Басқа хабарламаны тексеру"; "ru" -> "Проверить другое сообщение"; else -> "Check another message" },
            onClick = onCheckAnother,
        )
    } else {
        PausePrimaryButton(
            text = when (lang) { "kk" -> "Мен жауап беріп қойдым"; "ru" -> "Я уже ответил(а)"; else -> "I already responded" },
            onClick = onAlreadyResponded,
        )
    }
}

/* ---------------- 07 · CHECK LINK, SCREENSHOT OR VOICE ---------------- */
@Composable
private fun OtherChecksScreen(
    lang: String,
    urlText: String,
    onUrlChange: (String) -> Unit,
    loading: Boolean,
    errorMsg: String?,
    onBack: () -> Unit,
    onCheckUrl: () -> Unit,
    onPickScreenshot: () -> Unit,
    onPickVoice: () -> Unit,
) {
    InnerTopBar(if (lang == "kk") "Басты" else if (lang == "ru") "Главная" else "Home", onBack, onBack)
    PauseHeroStage(engravingColor = PauseColors.EngravingIndigo, engravingAlpha = 0.40f) {
        EyebrowText(if (lang == "kk") "БАСҚА ТЕКСЕРУЛЕР" else if (lang == "ru") "ДРУГИЕ ПРОВЕРКИ" else "OTHER CHECKS")
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (lang) { "kk" -> "Сілтеме, скриншот\nнемесе дауыс."; "ru" -> "Ссылка, скриншот\nили голосовое."; else -> "Check a link,\nscreenshot or voice." },
            fontFamily = FontFamily.Serif,
            fontSize = 40.sp,
            lineHeight = 43.sp,
            color = PauseColors.Ink,
        )
    }
    Spacer(Modifier.height(18.dp))
    OutlinedTextField(
        value = urlText,
        onValueChange = onUrlChange,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = PauseColors.Surface,
            unfocusedContainerColor = PauseColors.Surface,
            focusedBorderColor = PauseColors.Indigo,
            unfocusedBorderColor = PauseColors.InputBorder,
        ),
        placeholder = { Text("kaspi-verify.online/login", color = PauseColors.Muted, fontSize = 14.sp) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
    Spacer(Modifier.height(12.dp))
    PausePrimaryButton(
        text = when (lang) { "kk" -> "Сілтемені тексеру"; "ru" -> "Проверить ссылку"; else -> "Check website link" },
        enabled = !loading && urlText.isNotBlank(),
        onClick = onCheckUrl,
    )
    Spacer(Modifier.height(18.dp))
    HorizontalDivider(color = PauseColors.Border)
    PauseListRow(
        title = when (lang) { "kk" -> "Скриншотты тексеру"; "ru" -> "Проверить скриншот"; else -> "Check a screenshot" },
        subtitle = "Photos of WhatsApp, Telegram or SMS",
        leadingMedallion = "▣",
        onClick = onPickScreenshot,
    )
    PauseListRow(
        title = when (lang) { "kk" -> "Дауыстық хабарлама"; "ru" -> "Проверить голосовое"; else -> "Check a voice note" },
        subtitle = "Audio messages or call recordings",
        leadingMedallion = "♫",
        onClick = onPickVoice,
    )
    if (loading) {
        Spacer(Modifier.height(14.dp))
        Text("Analyzing media with Deep AI…", fontSize = 13.5.sp, color = PauseColors.Ink)
    }
    if (errorMsg != null) {
        Spacer(Modifier.height(12.dp))
        Text(errorMsg, fontSize = 13.5.sp, color = PauseColors.Danger)
    }
}

/* ---------------- 04 · CHECK A CALL ---------------- */
@Composable
private fun CheckCallScreen(
    lang: String,
    phoneText: String,
    onPhoneChange: (String) -> Unit,
    loading: Boolean,
    onBack: () -> Unit,
    onOpenLiveCoPilot: () -> Unit,
    onCheckPhone: () -> Unit,
    onTestLiveCall: () -> Unit,
    onAlreadyShared: () -> Unit,
) {
    InnerTopBar(if (lang == "kk") "Басты" else if (lang == "ru") "Главная" else "Home", onBack, onBack)
    PauseHeroStage(engravingColor = PauseColors.EngravingIndigo, engravingAlpha = 0.40f) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EyebrowText("CALL CHECK")
            IconMedallion(symbol = "☎", background = PauseColors.Surface, bordered = true)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = when (lang) { "kk" -> "Тұтқаны қойыңыз.\nҚайта шалыңыз."; "ru" -> "Положите трубку.\nПерезвоните."; else -> "Hang up.\nCall back." },
            fontFamily = FontFamily.Serif,
            fontSize = 44.sp,
            lineHeight = 46.sp,
            color = PauseColors.Ink,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = when (lang) {
                "kk" -> "Картаңыздың артындағы ресми нөмірге өзіңіз қоңырау шалыңыз."
                "ru" -> "Наберите номер сами — например, с обратной стороны вашей карты."
                else -> "Use a number you know is real, like the one on your bank card."
            },
            fontSize = 16.sp,
            color = PauseColors.Ink,
            lineHeight = 22.sp,
        )
    }
    Spacer(Modifier.height(16.dp))
    PausePrimaryButton(
        text = when (lang) {
            "kk" -> "Тікелей қоңырау тыңдау (Co-Pilot)"
            "ru" -> "Слушать звонок в реальном времени"
            else -> "Start Live Call Co-Pilot"
        },
        onClick = onOpenLiveCoPilot,
    )
    Spacer(Modifier.height(18.dp))
    Text("Red flags", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = PauseColors.Ink)
    Spacer(Modifier.height(6.dp))
    HorizontalDivider(color = PauseColors.Border)
    PauseListRow("\"Keep this call secret.\"", leadingTag = "△", trailingText = "")
    PauseListRow("\"Read me the SMS security code.\"", leadingTag = "△", trailingText = "")
    PauseListRow("\"Transfer savings to a safe account.\"", leadingTag = "△", trailingText = "")
    PauseListRow("\"Install AnyDesk or RustDesk.\"", leadingTag = "△", trailingText = "")

    Spacer(Modifier.height(18.dp))
    Text(
        text = when (lang) { "kk" -> "Нөмірді тексеру"; "ru" -> "Проверить номер телефона"; else -> "Check a phone number" },
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = PauseColors.Ink,
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = phoneText,
        onValueChange = onPhoneChange,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = PauseColors.Surface,
            unfocusedContainerColor = PauseColors.Surface,
            focusedBorderColor = PauseColors.Indigo,
            unfocusedBorderColor = PauseColors.InputBorder,
        ),
        placeholder = { Text("+7 708 555 12 34 · 9999 · +44...", color = PauseColors.Muted, fontSize = 14.sp) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
    )
    Spacer(Modifier.height(10.dp))
    PauseOutlineButton(
        text = when (lang) { "kk" -> "Нөмірді тексеру"; "ru" -> "Проверить номер"; else -> "Check phone number" },
        onClick = { if (!loading && phoneText.isNotBlank()) onCheckPhone() },
    )

    Spacer(Modifier.height(12.dp))
    PauseOutlineButton("Test live call warning", onClick = onTestLiveCall)
    Spacer(Modifier.height(10.dp))
    PausePrimaryButton("I already shared details", onClick = onAlreadyShared)
}

/* ---------------- LIVE CALL CO-PILOT (OPT-IN SPEAKERPHONE LISTEN) ---------------- */
@Composable
private fun LiveCallCoPilotScreen(
    lang: String,
    listening: Boolean,
    transcript: String,
    coaching: LiveCallCoaching?,
    errorMsg: String?,
    familyName: String,
    onBack: () -> Unit,
    onTranscriptEdit: (String) -> Unit,
    onToggleListen: () -> Unit,
    onSpeakCoach: () -> Unit,
    onDemoScamCall: () -> Unit,
    onClear: () -> Unit,
    onCallFamily: () -> Unit,
) {
    val risk = coaching?.risk ?: Risk.LOW
    val pct = ((coaching?.score ?: 0.0) * 100).toInt().coerceIn(0, 100)
    val isHigh = risk == Risk.HIGH
    val isMed = risk == Risk.MEDIUM

    InnerTopBar(if (lang == "kk") "Қоңырау" else if (lang == "ru") "Звонок" else "Call", onBack, onBack)
    PauseHeroStage(
        engravingColor = when {
            isHigh -> PauseColors.EngravingDanger
            listening -> PauseColors.EngravingSafe
            else -> PauseColors.EngravingViolet
        },
        engravingAlpha = 0.40f,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EyebrowText(
                text = when {
                    isHigh -> "SCAM DETECTED · $pct%"
                    listening -> "LISTENING · SPEAKERPHONE"
                    else -> "LIVE CALL CO-PILOT"
                },
                color = when {
                    isHigh -> PauseColors.Danger
                    listening -> PauseColors.Safe
                    else -> PauseColors.Indigo
                },
            )
            IconMedallion(
                symbol = if (isHigh) "△" else "♫",
                background = if (isHigh) PauseColors.Peach else PauseColors.Lilac,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = when {
                isHigh -> when (lang) { "kk" -> "Код айтпаңыз."; "ru" -> "Не диктуйте."; else -> "Do not share." }
                isMed -> when (lang) { "kk" -> "Асықпаңыз."; "ru" -> "Не торопитесь."; else -> "Slow down." }
                listening -> when (lang) { "kk" -> "Тыңдап тұрмын…"; "ru" -> "Слушаю…"; else -> "Listening…" }
                else -> when (lang) { "kk" -> "Тікелей көмек."; "ru" -> "Помощь в звонке."; else -> "Listen live." }
            },
            fontFamily = FontFamily.Serif,
            fontSize = 42.sp,
            lineHeight = 44.sp,
            color = if (isHigh) PauseColors.Danger else PauseColors.Ink,
        )
    }

    // Risk meter bar
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = "SCAM RISK · $pct%",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            color = PauseColors.Muted,
        )
        Text(
            text = if (coaching != null) {
                "${coaching.latencyMs} ms${if (coaching.cacheHit) " · CACHED" else " · LOCAL AI"}"
            } else {
                "ZERO AUDIO STORED"
            },
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            color = PauseColors.Muted,
        )
    }
    Spacer(Modifier.height(6.dp))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(PauseColors.Border),
    ) {
        val barColor = when {
            isHigh -> PauseColors.Danger
            isMed -> Color(0xFFC27816)
            else -> PauseColors.Safe
        }
        val fraction = (maxOf(pct, if (listening) 6 else 0) / 100f).coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(8.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(barColor),
        )
    }

    // Real-time coaching card
    Spacer(Modifier.height(14.dp))
    val cardShape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(if (isHigh) Color(0xFFFFF9F7) else PauseColors.Surface)
            .border(1.2.dp, if (isHigh) PauseColors.EngravingDanger else PauseColors.InputBorder, cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EyebrowText(
                text = if (isHigh) "SAY THIS NOW" else "COACHING",
                color = if (isHigh) PauseColors.Danger else PauseColors.Indigo,
            )
            if (coaching != null) {
                HeaderPillBadge(
                    text = if (lang == "kk") "ОҚУ" else if (lang == "ru") "ОЗВУЧИТЬ" else "SPEAK",
                    background = PauseColors.Lilac,
                    onClick = onSpeakCoach,
                )
            }
        }
        Text(
            text = coaching?.headline(lang) ?: when (lang) {
                "kk" -> "Тыңдауға дайын"
                "ru" -> "Готов слушать звонок"
                else -> "Ready to listen live"
            },
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = if (isHigh) PauseColors.Danger else PauseColors.Ink,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (isHigh) PauseColors.Peach else PauseColors.Bg)
                .padding(12.dp),
        ) {
            Text(
                text = coaching?.reply(lang) ?: when (lang) {
                    "kk" -> "Дауыс зорайтқышты қосып, «Тікелей тыңдауды бастау» түймесін басыңыз."
                    "ru" -> "Включите громкую связь и нажмите «Начать слушать звонок»."
                    else -> "Turn on speakerphone and tap Start Live Listen so Pause. can coach you live."
                },
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = PauseColors.Ink,
                lineHeight = 20.sp,
            )
        }
        Text(
            text = coaching?.tip(lang) ?: "Zero audio saved — words are checked locally in ~1 ms with cached patterns.",
            fontSize = 13.sp,
            color = PauseColors.Muted,
            lineHeight = 18.sp,
        )
        if (!coaching?.evidence.isNullOrEmpty()) {
            Text(
                text = "Flags: ${coaching!!.evidence.joinToString(" · ")}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                color = PauseColors.Danger,
            )
        }
    }

    // Live transcript box
    Spacer(Modifier.height(16.dp))
    Text(
        text = when (lang) {
            "kk" -> "Қоңырау шалушы не айтып жатыр"
            "ru" -> "Что говорит собеседник (в реальном времени)"
            else -> "What the caller is saying (live)"
        },
        fontSize = 15.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = PauseColors.Ink,
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = transcript,
        onValueChange = onTranscriptEdit,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = PauseColors.Surface,
            unfocusedContainerColor = PauseColors.Surface,
            focusedBorderColor = PauseColors.Indigo,
            unfocusedBorderColor = PauseColors.InputBorder,
        ),
        placeholder = { Text("Caller speech appears here live… (or tap Demo)", color = PauseColors.Muted, fontSize = 14.sp) },
        modifier = Modifier.fillMaxWidth().height(104.dp),
    )

    if (errorMsg != null) {
        Spacer(Modifier.height(10.dp))
        Text(errorMsg, fontSize = 13.sp, color = PauseColors.Danger)
    }

    Spacer(Modifier.height(14.dp))
    if (isHigh) {
        PausePrimaryButton(
            text = when (lang) {
                "kk" -> "Туысыма қоңырау ($familyName)"
                "ru" -> "Позвонить родным ($familyName)"
                else -> "Call family now ($familyName)"
            },
            onClick = onCallFamily,
        )
        Spacer(Modifier.height(10.dp))
    }
    PausePrimaryButton(
        text = if (listening) {
            when (lang) { "kk" -> "Тыңдауды тоқтату"; "ru" -> "Остановить прослушивание"; else -> "Stop Live Listen" }
        } else {
            when (lang) { "kk" -> "Тікелей тыңдауды бастау"; "ru" -> "Начать слушать звонок"; else -> "Start Live Listen" }
        },
        onClick = onToggleListen,
    )
    Spacer(Modifier.height(10.dp))
    PauseOutlineButton(
        text = when (lang) { "kk" -> "Демо: Жалған Kaspi қоңырауы"; "ru" -> "Демо: Звонок от лже-Kaspi"; else -> "Demo: Simulate live Kaspi scam call" },
        onClick = onDemoScamCall,
    )
    if (transcript.isNotBlank()) {
        Spacer(Modifier.height(10.dp))
        PauseOutlineButton(
            text = when (lang) { "kk" -> "Тазалау"; "ru" -> "Очистить"; else -> "Clear transcript" },
            onClick = onClear,
        )
    }
}

/* ---------------- 05 · GET HELP ---------------- */
@Composable
private fun GetHelpScreen(
    lang: String,
    onBack: () -> Unit,
    onOpenGuard: () -> Unit,
    onBackHome: () -> Unit,
) {
    InnerTopBar(if (lang == "kk") "Басты" else if (lang == "ru") "Главная" else "Home", onBack, onBack)
    PauseHeroStage(engravingColor = PauseColors.EngravingViolet, engravingAlpha = 0.36f) {
        EyebrowText("AFTER A SCAM")
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (lang) { "kk" -> "Сіз жалғыз\nемессіз."; "ru" -> "Вы не\nодни."; else -> "You're not\nalone." },
            fontFamily = FontFamily.Serif,
            fontSize = 44.sp,
            lineHeight = 46.sp,
            color = PauseColors.Ink,
        )
    }
    Spacer(Modifier.height(18.dp))
    HorizontalDivider(color = PauseColors.Border)
    PauseListRow("Stop replying", "Don't send more money or SMS codes.", leadingTag = "01", trailingText = "")
    PauseListRow("Call your bank or card issuer", "If you shared card details, freeze your card now.", leadingTag = "02", trailingText = "")
    PauseListRow("Change shared passwords", "Use the official Kaspi, Halyk or eGov app.", leadingTag = "03", trailingText = "")
    PauseListRow("Protection & family settings", leadingTag = "04", onClick = onOpenGuard)

    Spacer(Modifier.height(14.dp))
    PauseInlineCallout("Ask someone you trust to sit with you.", leadingSymbol = "✓", muted = true)
    Spacer(Modifier.height(18.dp))
    PauseOutlineButton("Back to home", onClick = onBackHome)
}

/* ---------------- 09 · PROTECTION & FAMILY ---------------- */
@Composable
private fun ProtectionScreen(
    lang: String,
    prefs: Prefs,
    resumeTick: Int,
    onBack: () -> Unit,
    onChangeLang: () -> Unit,
    onStartGuard: () -> Unit,
    onOpenCallScreeningRole: () -> Unit,
    onTestLiveCall: () -> Unit,
    onTestBackend: () -> Unit,
) {
    val context = LocalContext.current
    var familyName by remember { mutableStateOf(prefs.familyName) }
    var familyPhone by remember { mutableStateOf(prefs.familyPhone) }
    var backendUrl by remember { mutableStateOf(prefs.backendUrl) }
    var autoSpeak by remember { mutableStateOf(prefs.autoSpeak) }
    var editingFamily by remember { mutableStateOf(false) }

    val notifOn = remember(resumeTick) { isNotificationListenerEnabled(context) }
    val usageOn = remember(resumeTick) { isUsageAccessEnabled(context) }
    val overlayOn = remember(resumeTick) { Settings.canDrawOverlays(context) }

    InnerTopBar(if (lang == "kk") "Басты" else if (lang == "ru") "Главная" else "Home", onBack, onBack)
    PauseHeroStage(engravingColor = PauseColors.EngravingIndigo, engravingAlpha = 0.40f) {
        EyebrowText("PROTECTION")
        Spacer(Modifier.height(8.dp))
        Text(
            text = when (lang) { "kk" -> "Әрдайым қорғаныста."; "ru" -> "Всегда на страже."; else -> "Always on guard." },
            fontFamily = FontFamily.Serif,
            fontSize = 40.sp,
            lineHeight = 43.sp,
            color = PauseColors.Ink,
        )
    }
    Spacer(Modifier.height(16.dp))
    HorizontalDivider(color = PauseColors.Border)
    PauseListRow(
        title = "Messages (SMS, WhatsApp, Telegram)",
        leadingTag = "01",
        trailingText = if (notifOn) "On" else "Set up",
        trailingColor = if (notifOn) PauseColors.Ink else PauseColors.Danger,
        onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
    )
    PauseListRow(
        title = "Banking apps during calls",
        leadingTag = "02",
        trailingText = if (usageOn) "On" else "Set up",
        trailingColor = if (usageOn) PauseColors.Ink else PauseColors.Danger,
        onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
    )
    PauseListRow(
        title = "Full-screen stop alerts",
        leadingTag = "03",
        trailingText = if (overlayOn) "On" else "Set up",
        trailingColor = if (overlayOn) PauseColors.Ink else PauseColors.Danger,
        onClick = {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            )
        },
    )
    PauseListRow(
        title = "Family contact",
        subtitle = "$familyName · ${familyPhone.ifBlank { "Tap to set number" }}",
        leadingTag = "04",
        onClick = { editingFamily = !editingFamily },
    )
    if (editingFamily) {
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = familyName,
                onValueChange = { familyName = it; prefs.familyName = it },
                label = { Text("Family name") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = familyPhone,
                onValueChange = { familyPhone = it; prefs.familyPhone = it },
                label = { Text("Phone (+7 701 ...)") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = backendUrl,
                onValueChange = { backendUrl = it; prefs.backendUrl = it },
                label = { Text("AI server URL") },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        }
        HorizontalDivider(color = PauseColors.Border)
    }

    PauseListRow("Call screening role", trailingText = "Set up", onClick = onOpenCallScreeningRole)
    PauseListRow("Language", trailingText = "Қаз / Рус / Eng →", trailingColor = PauseColors.Ink, onClick = onChangeLang)
    PauseListRow(
        title = "Read results aloud",
        trailingText = if (autoSpeak) "On" else "Off",
        trailingColor = if (autoSpeak) PauseColors.Ink else PauseColors.Muted,
        onClick = { autoSpeak = !autoSpeak; prefs.autoSpeak = autoSpeak },
    )
    PauseListRow("Test AI server connection", onClick = onTestBackend)

    Spacer(Modifier.height(16.dp))
    PausePrimaryButton("Start background guard", onClick = onStartGuard)
    Spacer(Modifier.height(10.dp))
    PauseOutlineButton("Test live call warning", onClick = onTestLiveCall)
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
    val cn = ComponentName(context, YasGuardNotificationListener::class.java).flattenToString()
    return flat.contains(cn)
}

private fun isUsageAccessEnabled(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    val mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    return mode == AppOpsManager.MODE_ALLOWED
}
