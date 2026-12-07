package kz.yasguard.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kz.yasguard.app.data.Prefs

/**
 * Screen 08 · Live call warning (Context Fusion full-screen intervention).
 *
 * Matches PAUSE.fig pixel-for-pixel: warm paper canvas, coral STOP poster ("Hang up. Don't transfer."),
 * hairline "Why Pause stepped in" reasons, soft sage advice block, flat forest-green "Call family now →",
 * and crisp bordered "I know this caller →" button.
 */
class InterventionActivity : ComponentActivity() {

    private lateinit var speech: SpeechHelper
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        prefs = Prefs(this)
        speech = SpeechHelper(this)

        val score = intent.getDoubleExtra("score", 0.99)
        val explanationKk = intent.getStringExtra("explanation_kk")
            ?: "ТОҚТАҢЫЗ! Бейтаныс адаммен сөйлесіп тұрғанда ақша аудармаңыз және SMS кодты айтпаңыз."
        val explanationRu = intent.getStringExtra("explanation_ru")
            ?: "СТОП! Не переводите деньги и не диктуйте SMS-коды во время звонка с незнакомцем."
        val evidence = intent.getStringArrayListExtra("evidence") ?: arrayListOf(
            "Unknown WhatsApp call",
            "Kaspi.kz opened during the call",
            "SMS confirmation code arrived",
        )

        val lang = prefs.language
        val spoken = if (lang == "kk") explanationKk else explanationRu
        if (prefs.autoSpeak) {
            speech.speak(spoken, lang)
        }

        setContent {
            PauseTheme {
                LiveCallWarningScreen(
                    lang = lang,
                    scorePercent = (score * 100).toInt().coerceIn(1, 99),
                    explanationKk = explanationKk,
                    explanationRu = explanationRu,
                    evidence = evidence,
                    familyName = prefs.familyName,
                    onSpeakAgain = { speech.speak(spoken, lang) },
                    onCallFamily = { callFamily() },
                    onSmsFamily = { smsFamily(evidence) },
                    onDismiss = { finish() },
                )
            }
        }
    }

    private fun callFamily() {
        val phone = prefs.familyPhone
        val uri = if (phone.isNotBlank()) Uri.parse("tel:$phone") else Uri.parse("tel:")
        startActivity(Intent(Intent.ACTION_DIAL, uri))
        finish()
    }

    private fun smsFamily(evidence: List<String>) {
        val phone = prefs.familyPhone
        val body = "Pause. SOS: Мне звонит незнакомый человек, сработала защита во время звонка: " +
            evidence.joinToString(", ")
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply {
            putExtra("sms_body", body)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        speech.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun LiveCallWarningScreen(
    lang: String,
    scorePercent: Int,
    explanationKk: String,
    explanationRu: String,
    evidence: List<String>,
    familyName: String,
    onSpeakAgain: () -> Unit,
    onCallFamily: () -> Unit,
    onSmsFamily: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PauseColors.Paper)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        // Top brand bar: Pause. | LIVE CALL GUARD
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PauseDotMark(24.dp)
                Text(
                    text = "Pause.",
                    fontFamily = FontFamily.Serif,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = PauseColors.Forest,
                )
            }
            EyebrowText(if (lang == "kk") "ҚОҢЫРАУ ҚОРҒАНЫСЫ" else if (lang == "ru") "ЗАЩИТА ЗВОНКА" else "LIVE CALL GUARD")
        }

        // Warm Coral STOP Poster
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(PauseColors.Coral)
                .padding(22.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EyebrowText("STOP · LIVE CALL · $scorePercent%", color = PauseColors.Forest.copy(alpha = 0.75f))
                    Text("△", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = PauseColors.Forest)
                }
                Text(
                    text = when (lang) {
                        "kk" -> "Тұтқаны қойыңыз.\nАудармаңыз."
                        "ru" -> "Положите трубку.\nНе переводите."
                        else -> "Hang up.\nDon't transfer."
                    },
                    fontFamily = FontFamily.Serif,
                    fontSize = 34.sp,
                    lineHeight = 37.sp,
                    fontWeight = FontWeight.Bold,
                    color = PauseColors.Forest,
                )
                Text(
                    text = when (lang) {
                        "kk" -> "Бейтаныс қоңырау кезіндегі қауіпті әрекет."
                        "ru" -> "Опасные действия во время незнакомого звонка."
                        else -> "Unusual activity during an unknown call."
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = PauseColors.Forest,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = when (lang) {
                "kk" -> "Қорғаныс неліктен қосылды"
                "ru" -> "Почему сработала защита"
                else -> "Why Pause stepped in"
            },
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = PauseColors.Forest,
        )
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = PauseColors.Line, thickness = 1.dp)
        evidence.take(4).forEach { item ->
            PauseListRow(
                title = item,
                leadingTag = "△",
                trailingText = "",
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = if (lang == "kk") explanationKk else explanationRu,
            fontSize = 14.sp,
            color = PauseColors.Forest,
            lineHeight = 20.sp,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Context Fusion ML ($scorePercent%) · Zero call audio recorded.",
            fontSize = 12.sp,
            color = PauseColors.Muted,
        )

        Spacer(Modifier.height(14.dp))
        PauseSageCallout(
            text = when (lang) {
                "kk" -> "Әрекет етпес бұрын сенімді туысыңызға қоңырау шалыңыз."
                "ru" -> "Позвоните близкому человеку, которому доверяете, прежде чем действовать."
                else -> "Call a family member you trust before acting."
            }
        )

        Spacer(Modifier.height(14.dp))
        PauseListRow(
            title = if (lang == "kk") "Ескертуді қайта оқу" else if (lang == "ru") "Повторить предупреждение голосом" else "Read warning aloud again",
            onClick = onSpeakAgain,
        )
        PauseListRow(
            title = if (lang == "kk") "Туысыма SOS хабарлама жіберу" else if (lang == "ru") "Отправить SOS-сообщение родным" else "Send SOS SMS to family",
            onClick = onSmsFamily,
        )

        Spacer(Modifier.height(16.dp))
        PausePrimaryButton(
            text = when (lang) {
                "kk" -> "Туысыма қоңырау ($familyName)"
                "ru" -> "Позвонить родным ($familyName)"
                else -> "Call family now ($familyName)"
            },
            onClick = onCallFamily,
        )
        Spacer(Modifier.height(10.dp))
        PauseOutlineButton(
            text = when (lang) {
                "kk" -> "Мен бұл адамды танимын"
                "ru" -> "Я знаю этого человека"
                else -> "I know this caller"
            },
            onClick = onDismiss,
        )
    }
}
