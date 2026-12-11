package kz.yasguard.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
 * Matches PAUSE1.2.fig: soft lavender canvas (#F5F3FF), coral Pause mark (#FFAA94),
 * peach LIVE CALL GUARD badge (#FFE3D9), red Signal engraving + crimson serif "Hang up. Don't transfer.",
 * hairline "Why Pause stepped in" reasons, deep-indigo "Call family now" CTA with yellow arrow medallion,
 * and white bordered "I know this caller" CTA with lilac arrow medallion.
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
            .background(PauseColors.Bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        // Top brand bar: Coral Pause. mark + Peach LIVE CALL GUARD badge
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PauseDotMark(size = 31.dp, cornerRadius = 12.dp, background = PauseColors.CoralMark)
                Text(
                    text = "Pause.",
                    fontFamily = FontFamily.Serif,
                    fontSize = 30.sp,
                    color = PauseColors.Ink,
                )
            }
            HeaderPillBadge(
                text = if (lang == "kk") "ҚОҢЫРАУ ҚОРҒАНЫСЫ" else if (lang == "ru") "ЗАЩИТА ЗВОНКА" else "LIVE CALL GUARD",
                background = PauseColors.Peach,
            )
        }

        // Open editorial crimson hero with red Signal engraving
        PauseHeroStage(engravingColor = PauseColors.EngravingDanger, engravingAlpha = 0.42f) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EyebrowText("STOP · LIVE CALL · $scorePercent%", color = PauseColors.Danger)
                IconMedallion(symbol = "△", background = PauseColors.Peach)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = when (lang) {
                    "kk" -> "Тұтқаны қойыңыз.\nАудармаңыз."
                    "ru" -> "Положите трубку.\nНе переводите."
                    else -> "Hang up.\nDon't transfer."
                },
                fontFamily = FontFamily.Serif,
                fontSize = 42.sp,
                lineHeight = 45.sp,
                color = PauseColors.Danger,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = when (lang) {
                    "kk" -> "Бейтаныс қоңырау кезіндегі қауіпті әрекет."
                    "ru" -> "Опасные действия во время незнакомого звонка."
                    else -> "Unusual activity during an unknown call."
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = PauseColors.Ink,
                lineHeight = 23.sp,
            )
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = when (lang) {
                "kk" -> "Қорғаныс неліктен қосылды"
                "ru" -> "Почему сработала защита"
                else -> "Why Pause stepped in"
            },
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = PauseColors.Ink,
        )
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = PauseColors.Border, thickness = 1.dp)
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
            fontSize = 14.5.sp,
            color = PauseColors.Ink,
            lineHeight = 21.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Context Fusion ML ($scorePercent%) · Zero call audio recorded",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp,
            color = PauseColors.Muted,
        )

        Spacer(Modifier.height(12.dp))
        PauseInlineCallout(
            leadingSymbol = "☎",
            text = when (lang) {
                "kk" -> "Әрекет етпес бұрын сенімді туысыңызға қоңырау шалыңыз."
                "ru" -> "Позвоните близкому человеку, которому доверяете, прежде чем действовать."
                else -> "Call a family member you trust before acting."
            },
        )

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = PauseColors.Border, thickness = 1.dp)
        PauseListRow(
            title = if (lang == "kk") "Ескертуді қайта оқу" else if (lang == "ru") "Повторить предупреждение голосом" else "Read warning aloud again",
            onClick = onSpeakAgain,
        )
        PauseListRow(
            title = if (lang == "kk") "Туысыма SOS хабарлама жіберу" else if (lang == "ru") "Отправить SOS-сообщение родным" else "Send SOS SMS to family",
            onClick = onSmsFamily,
        )

        Spacer(Modifier.height(18.dp))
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
