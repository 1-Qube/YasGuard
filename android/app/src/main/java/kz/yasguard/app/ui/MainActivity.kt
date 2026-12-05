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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import kz.yasguard.app.data.ApiClient
import kz.yasguard.app.data.ContextEvent
import kz.yasguard.app.data.Prefs
import kz.yasguard.app.data.Risk
import kz.yasguard.app.data.Verdict
import kz.yasguard.app.guard.GuardForegroundService
import kz.yasguard.app.guard.YasGuardNotificationListener
import kz.yasguard.app.ml.ContextFusionEngine

/**
 * Main YasGuard screen designed for elderly users in Kazakhstan.
 *
 * Also receives Android Share Intents ("Share -> YasGuard") from WhatsApp, Telegram, SMS, Chrome,
 * and Gallery so an elderly person can forward any suspicious text, screenshot, or voice message.
 */
class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var api: ApiClient
    private lateinit var speech: SpeechHelper

    // Pending shared content when launched via "Share to YasGuard"
    private val sharedTextState = mutableStateOf<String?>(null)
    private val sharedMediaState = mutableStateOf<Pair<Uri, Boolean>?>(null) // Uri + isAudio
    private val resumeTickState = mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        api = ApiClient { prefs.backendUrl }
        speech = SpeechHelper(this)
        ContextFusionEngine.ensureLoaded(this)

        handleIncomingShare(intent)

        setContent {
            YasGuardTheme {
                YasGuardApp(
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
            mime == "text/plain" -> {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedTextState.value = it }
            }
            mime.startsWith("image/") -> {
                extractSharedUri(intent)?.let { sharedMediaState.value = it to false }
            }
            mime.startsWith("audio/") -> {
                extractSharedUri(intent)?.let { sharedMediaState.value = it to true }
            }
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
        val svc = Intent(this, GuardForegroundService::class.java)
        ContextCompat.startForegroundService(this, svc)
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

private enum class Tab { HOME, CHECK, GUARD }

@Composable
private fun YasGuardApp(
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

    var tab by remember { mutableStateOf(Tab.HOME) }
    var lang by remember { mutableStateOf(prefs.language) }
    var inputText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var verdict by remember { mutableStateOf<Verdict?>(null) }
    var backendOnline by remember { mutableStateOf<Boolean?>(null) }
    var lastCheckedPreview by remember { mutableStateOf("") }

    fun presentVerdict(v: Verdict) {
        verdict = v
        errorMsg = null
        loading = false
        tab = Tab.CHECK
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
            val isJustUrl = !cleaned.contains(" ") && cleaned.contains(".")
            val v = if (isJustUrl && !deep) api.analyzeUrl(cleaned) else api.analyzeText(cleaned, deep)
            presentVerdict(v)
        }
    }

    fun runMediaCheck(uri: Uri, isAudio: Boolean) {
        loading = true
        errorMsg = null
        tab = Tab.CHECK
        scope.launch {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: error("Cannot read file")
                val mime = context.contentResolver.getType(uri)
                    ?: if (isAudio) "audio/ogg" else "image/jpeg"
                lastCheckedPreview = if (isAudio) "[Voice message]" else "[Screenshot]"
                val result = api.analyzeMedia(bytes, if (isAudio) "voice.ogg" else "shot.jpg", mime, isAudio)
                result.onSuccess { presentVerdict(it) }
                    .onFailure {
                        loading = false
                        errorMsg = it.message ?: "Failed to analyze media (is backend + Gemini key active?)"
                    }
            } catch (e: Exception) {
                loading = false
                errorMsg = e.message ?: "Cannot open file"
            }
        }
    }

    // Handle incoming Share Intents automatically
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

    // Check backend connection once at launch
    LaunchedEffect(Unit) {
        backendOnline = api.isBackendOnline()
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runMediaCheck(uri, isAudio = false)
    }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) runMediaCheck(uri, isAudio = true)
    }
    val requestRuntimePerms = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onStartGuardService()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(YasColors.SurfaceBg),
    ) {
        // Top Header with big Kazakh / Russian toggle
        Surface(color = YasColors.Navy, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("🛡️ YasGuard", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                    val status = when (backendOnline) {
                        true -> if (lang == "kk") "AI сервері қосулы" else "AI сервер подключён"
                        false -> if (lang == "kk") "Офлайн қорғаныс (Tier 0)" else "Офлайн-защита (Tier 0)"
                        null -> "..."
                    }
                    Text(status, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                }
                Button(
                    onClick = {
                        lang = if (lang == "kk") "ru" else "kk"
                        prefs.language = lang
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.18f)),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = if (lang == "kk") "ҚАЗ / рус" else "РУС / қаз",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Big 3-tab bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TabButton(
                label = if (lang == "kk") "🏠 Басты" else "🏠 Главная",
                selected = tab == Tab.HOME,
                modifier = Modifier.weight(1f),
            ) { tab = Tab.HOME }
            TabButton(
                label = if (lang == "kk") "🔍 Тексеру" else "🔍 Проверка",
                selected = tab == Tab.CHECK,
                modifier = Modifier.weight(1f),
            ) { tab = Tab.CHECK }
            TabButton(
                label = if (lang == "kk") "🛡️ Қорғау" else "🛡️ Защита",
                selected = tab == Tab.GUARD,
                modifier = Modifier.weight(1f),
            ) { tab = Tab.GUARD }
        }

        // Scrollable screen body
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (tab) {
                Tab.HOME -> HomeScreen(
                    lang = lang,
                    familyName = prefs.familyName,
                    familyPhone = prefs.familyPhone,
                    onCheckTextClick = { tab = Tab.CHECK },
                    onPickScreenshot = { pickImage.launch("image/*") },
                    onPickVoice = { pickAudio.launch("audio/*") },
                    onCallFamily = {
                        val phone = prefs.familyPhone
                        val uri = if (phone.isNotBlank()) Uri.parse("tel:$phone") else Uri.parse("tel:")
                        context.startActivity(Intent(Intent.ACTION_DIAL, uri))
                    },
                    onOpenGuard = { tab = Tab.GUARD },
                )

                Tab.CHECK -> CheckScreen(
                    lang = lang,
                    inputText = inputText,
                    onInputChange = { inputText = it },
                    loading = loading,
                    errorMsg = errorMsg,
                    verdict = verdict,
                    onCheck = { runTextOrUrlCheck(inputText, deep = false) },
                    onDeepCheck = { runTextOrUrlCheck(inputText, deep = true) },
                    onPickScreenshot = { pickImage.launch("image/*") },
                    onPickVoice = { pickAudio.launch("audio/*") },
                    onSpeak = { v -> speech.speak(v.explanation(lang), lang) },
                    onSmsFamily = { v ->
                        val body = "YasGuard предупреждение (${(v.score * 100).toInt()}%): ${v.explanation(lang)}"
                        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${prefs.familyPhone}")).apply {
                            putExtra("sms_body", body)
                        }
                        context.startActivity(intent)
                    },
                    onFeedback = { v ->
                        scope.launch {
                            val ok = api.sendFeedback(lastCheckedPreview, v.risk, v.risk == Risk.LOW)
                            Toast.makeText(
                                context,
                                if (ok) "Спасибо! Отзыв сохранён." else "Отзыв будет доступен при подключении к серверу.",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )

                Tab.GUARD -> GuardScreen(
                    lang = lang,
                    prefs = prefs,
                    resumeTick = resumeTick,
                    onStartGuard = {
                        val perms = buildList {
                            add(Manifest.permission.READ_PHONE_STATE)
                            add(Manifest.permission.READ_CONTACTS)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        requestRuntimePerms.launch(perms.toTypedArray())
                    },
                    onOpenCallScreeningRole = onOpenCallScreeningRole,
                    onTestBackend = {
                        scope.launch {
                            val ok = api.isBackendOnline()
                            backendOnline = ok
                            Toast.makeText(
                                context,
                                if (ok) "✅ AI сервер отвечает!" else "❌ Сервер не отвечает (${prefs.backendUrl})",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    onSimulateScamCall = {
                        // Live Infomatrix Jury Demo: runs the real trained on-device Context Fusion ML!
                        val demoVerdict = ContextFusionEngine.score(
                            context,
                            ContextEvent(
                                unknownCaller = true,
                                foreignOrVoip = true,
                                callDurationSec = 260,
                                bankAppOpenedDuringCall = true,
                                otpSmsArrivedDuringCall = true,
                                bankAppName = "Kaspi.kz",
                            ),
                        )
                        ContextFusionEngine.launchIntervention(context, demoVerdict)
                    },
                )
            }
        }
    }
}

@Composable
private fun TabButton(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) YasColors.Primary else Color(0xFFE9EFF7),
            contentColor = if (selected) Color.White else YasColors.TextDark,
        ),
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun HomeScreen(
    lang: String,
    familyName: String,
    familyPhone: String,
    onCheckTextClick: () -> Unit,
    onPickScreenshot: () -> Unit,
    onPickVoice: () -> Unit,
    onCallFamily: () -> Unit,
    onOpenGuard: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (lang == "kk") "Сәлеметсіз бе! Не тексергіңіз келеді?" else "Здравствуйте! Что вы хотите проверить?",
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YasColors.TextDark,
            )
            Text(
                text = if (lang == "kk")
                    "Күдікті SMS, WhatsApp хабарламасын, сілтемені, скриншотты немесе дауыстық хабарламаны таңдаңыз."
                else
                    "Проверьте подозрительное SMS, сообщение из WhatsApp/Telegram, ссылку, скриншот или голосовое.",
                fontSize = 16.sp,
                color = YasColors.TextMuted,
            )
        }
    }

    BigActionButton(
        title = if (lang == "kk") "💬 Хабарлама немесе сілтеме" else "💬 Проверить сообщение / ссылку",
        subtitle = if (lang == "kk") "Мәтінді немесе сілтемені қойыңыз" else "Вставьте текст или адрес сайта",
        color = YasColors.Primary,
        onClick = onCheckTextClick,
    )
    BigActionButton(
        title = if (lang == "kk") "🖼️ Скриншотты тексеру" else "🖼️ Проверить скриншот",
        subtitle = if (lang == "kk") "Галереядан суретті таңдаңыз" else "Выберите фото переписки или сайта",
        color = Color(0xFF1E6B7B),
        onClick = onPickScreenshot,
    )
    BigActionButton(
        title = if (lang == "kk") "🎙️ Дауыстық хабарлама / жазба" else "🎙️ Проверить голосовое / запись",
        subtitle = if (lang == "kk") "WhatsApp дауыстық хабарламасы немесе қоңырау жазбасы" else "Голосовое из WhatsApp или запись звонка",
        color = Color(0xFF5B4B8A),
        onClick = onPickVoice,
    )
    BigActionButton(
        title = if (lang == "kk") "📞 Туысыма қоңырау шалу" else "📞 Позвонить родным",
        subtitle = if (familyPhone.isNotBlank()) "$familyName ($familyPhone)"
        else if (lang == "kk") "Қорғау бөлімінде нөмірді сақтаңыз" else "Укажите номер родных во вкладке «Защита»",
        color = YasColors.SafeGreen,
        onClick = onCallFamily,
    )

    OutlinedButton(
        onClick = onOpenGuard,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(54.dp),
    ) {
        Text(
            text = if (lang == "kk") "🛡️ Автоматты қорғанысты баптау" else "🛡️ Настроить автоматическую защиту",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun BigActionButton(title: String, subtitle: String, color: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(subtitle, fontSize = 14.sp, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

@Composable
private fun CheckScreen(
    lang: String,
    inputText: String,
    onInputChange: (String) -> Unit,
    loading: Boolean,
    errorMsg: String?,
    verdict: Verdict?,
    onCheck: () -> Unit,
    onDeepCheck: () -> Unit,
    onPickScreenshot: () -> Unit,
    onPickVoice: () -> Unit,
    onSpeak: (Verdict) -> Unit,
    onSmsFamily: (Verdict) -> Unit,
    onFeedback: (Verdict) -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = inputText,
                onValueChange = onInputChange,
                modifier = Modifier.fillMaxWidth().height(130.dp),
                label = {
                    Text(if (lang == "kk") "Хабарлама немесе сілтеме" else "Сообщение или ссылка", fontSize = 16.sp)
                },
            )
            Button(
                onClick = onCheck,
                enabled = !loading && inputText.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(58.dp),
            ) {
                Text(
                    text = if (lang == "kk") "🔍 Тексеру" else "🔍 Проверить",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickScreenshot, modifier = Modifier.weight(1f)) {
                    Text(if (lang == "kk") "🖼️ Скриншот" else "🖼️ Скриншот", fontSize = 15.sp)
                }
                OutlinedButton(onClick = onPickVoice, modifier = Modifier.weight(1f)) {
                    Text(if (lang == "kk") "🎙️ Голосовое" else "🎙️ Голосовое", fontSize = 15.sp)
                }
            }
            OutlinedButton(
                onClick = onDeepCheck,
                enabled = !loading && inputText.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("✨ Deep AI Check (Gemini LLM)", fontSize = 15.sp)
            }
        }
    }

    if (loading) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator()
            Spacer(Modifier.padding(8.dp))
            Text(if (lang == "kk") "Тексерілуде…" else "Проверяем…", fontSize = 18.sp)
        }
    }

    if (errorMsg != null) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))) {
            Text(
                text = "Ошибка: $errorMsg",
                color = YasColors.DangerRed,
                fontSize = 16.sp,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    if (verdict != null) {
        VerdictCard(
            verdict = verdict,
            lang = lang,
            onSpeak = { onSpeak(verdict) },
            onSmsFamily = { onSmsFamily(verdict) },
            onFeedback = { onFeedback(verdict) },
        )
    }
}

@Composable
private fun VerdictCard(
    verdict: Verdict,
    lang: String,
    onSpeak: () -> Unit,
    onSmsFamily: () -> Unit,
    onFeedback: () -> Unit,
) {
    val bg = when (verdict.risk) {
        Risk.HIGH -> YasColors.DangerRed
        Risk.MEDIUM -> YasColors.WarnAmber
        Risk.LOW -> YasColors.SafeGreen
    }
    val headline = when (verdict.risk) {
        Risk.HIGH -> if (lang == "kk") "🔴 АЛАЯҚТЫҚ!" else "🔴 ОСТОРОЖНО — МОШЕННИКИ!"
        Risk.MEDIUM -> if (lang == "kk") "🟡 АБАЙ БОЛЫҢЫЗ!" else "🟡 БУДЬТЕ ОСТОРОЖНЫ!"
        Risk.LOW -> if (lang == "kk") "🟢 ҚАУІПСІЗ КӨРІНЕДІ" else "🟢 ПОХОЖЕ НА БЕЗОПАСНОЕ"
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(headline, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                text = "${(verdict.score * 100).toInt()}% риска",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = verdict.explanation(lang),
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 27.sp,
            )

            Button(
                onClick = onSpeak,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = bg),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Text(
                    text = if (lang == "kk") "🔊 Дауыстап оқу" else "🔊 Прочитать вслух",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (verdict.risk != Risk.LOW) {
                Button(
                    onClick = onSmsFamily,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Black.copy(alpha = 0.25f), contentColor = Color.White),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        text = if (lang == "kk") "✉️ Туысыма ескерту жіберу" else "✉️ Отправить предупреждение родным",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Evidence & AI transparency box
            Surface(color = Color.White, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (verdict.evidence.isNotEmpty()) {
                        Text(
                            text = if (lang == "kk") "Табылған белгілер:" else "Найденные признаки:",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = YasColors.TextDark,
                        )
                        verdict.evidence.forEach { ev ->
                            Text("• $ev", fontSize = 15.sp, color = YasColors.TextDark)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    }
                    if (!verdict.extractedText.isNullOrBlank()) {
                        Text("Распознанный текст:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(verdict.extractedText, fontSize = 14.sp, color = YasColors.TextMuted)
                        HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    }
                    val tierLabel = when {
                        verdict.offlineFallback -> "Tier 0 (Offline on-device fallback)"
                        verdict.tierUsed == 3 -> "Tier 3 (Local ML + Gemini LLM)"
                        verdict.tierUsed == 1 -> "Tier 1 (Local ML + Rules)"
                        else -> "Tier 0 (Rules / URL)"
                    }
                    Text("AI: $tierLabel · type=${verdict.scamType}", fontSize = 13.sp, color = YasColors.TextMuted)
                    if (verdict.signals.isNotEmpty()) {
                        val sig = verdict.signals.entries.joinToString("  ") { "${it.key}=${it.value}" }
                        Text("Signals: $sig", fontSize = 13.sp, color = YasColors.TextMuted)
                    }
                    OutlinedButton(onClick = onFeedback, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = if (lang == "kk") "✋ Бұл жауап қате" else "✋ Этот ответ ошибочный",
                            fontSize = 14.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GuardScreen(
    lang: String,
    prefs: Prefs,
    resumeTick: Int,
    onStartGuard: () -> Unit,
    onOpenCallScreeningRole: () -> Unit,
    onTestBackend: () -> Unit,
    onSimulateScamCall: () -> Unit,
) {
    val context = LocalContext.current
    var familyName by remember { mutableStateOf(prefs.familyName) }
    var familyPhone by remember { mutableStateOf(prefs.familyPhone) }
    var backendUrl by remember { mutableStateOf(prefs.backendUrl) }
    var autoSpeak by remember { mutableStateOf(prefs.autoSpeak) }

    val notifEnabled = remember(resumeTick) { isNotificationListenerEnabled(context) }
    val usageEnabled = remember(resumeTick) { isUsageAccessEnabled(context) }
    val overlayEnabled = remember(resumeTick) { Settings.canDrawOverlays(context) }

    // 1. Live Jury Demo Card
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "🎯 Demo: Context Fusion (Call + Kaspi + OTP)",
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = YasColors.TextDark,
            )
            Text(
                text = "Runs the real on-device ML weights (fusion_weights.json) for an unknown WhatsApp call + Kaspi opened + SMS OTP, triggering the full-screen red STOP alert with voice readout.",
                fontSize = 14.sp,
                color = YasColors.TextMuted,
            )
            Button(
                onClick = onSimulateScamCall,
                colors = ButtonDefaults.buttonColors(containerColor = YasColors.DangerRed),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Text("🚨 Simulate Scam Call STOP Alert", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    // 2. Real-time Protection Permissions
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (lang == "kk") "Автоматты қорғаныс" else "Автоматическая защита",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Button(onClick = onStartGuard, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(
                    text = if (lang == "kk") "▶️ Қорғанысты қосу" else "▶️ Включить фоновую защиту",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            PermissionRow(
                title = "1. Чтение уведомлений (SMS, WhatsApp, Telegram)",
                enabled = notifEnabled,
                onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            )
            PermissionRow(
                title = "2. Доступ к открытым банкам (Kaspi, Halyk, AnyDesk)",
                enabled = usageEnabled,
                onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            )
            PermissionRow(
                title = "3. Показ СТОП-экрана поверх других приложений",
                enabled = overlayEnabled,
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    )
                },
            )
            OutlinedButton(onClick = onOpenCallScreeningRole, modifier = Modifier.fillMaxWidth()) {
                Text("4. Включить определитель звонков (Call Screening)", fontSize = 15.sp)
            }
        }
    }

    // 3. Family Guardian Setup
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (lang == "kk") "👨‍👩‍👧 Жақын туыс (SOS)" else "👨‍👩‍👧 Контакт родных (SOS)",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = familyName,
                onValueChange = { familyName = it; prefs.familyName = it },
                label = { Text("Имя (например: Сын Арман)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = familyPhone,
                onValueChange = { familyPhone = it; prefs.familyPhone = it },
                label = { Text("Телефон (+7 701 ...)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Озвучивать ответы голосом", fontSize = 16.sp)
                Switch(checked = autoSpeak, onCheckedChange = { autoSpeak = it; prefs.autoSpeak = it })
            }
        }
    }

    // 4. AI Server Settings (USB adb reverse or Wi-Fi LAN)
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("⚙️ AI Backend URL", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "USB (adb reverse): http://127.0.0.1:8000\nEmulator: http://10.0.2.2:8000\nWi-Fi: http://<laptop-ip>:8000",
                fontSize = 13.sp,
                color = YasColors.TextMuted,
            )
            OutlinedTextField(
                value = backendUrl,
                onValueChange = { backendUrl = it; prefs.backendUrl = it },
                label = { Text("Server URL") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedButton(onClick = onTestBackend, modifier = Modifier.fillMaxWidth()) {
                Text("Test AI Server Connection", fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = 14.sp, modifier = Modifier.weight(1f), color = YasColors.TextDark)
            Text(
                text = if (enabled) "✅ ВКЛ" else "⚠️ ВКЛЮЧИТЬ",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) YasColors.SafeGreen else YasColors.WarnAmber,
            )
        }
    }
}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        ?: return false
    val cn = ComponentName(context, YasGuardNotificationListener::class.java).flattenToString()
    return flat.contains(cn)
}

private fun isUsageAccessEnabled(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    val mode = appOps.unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        context.packageName,
    )
    return mode == AppOpsManager.MODE_ALLOWED
}
