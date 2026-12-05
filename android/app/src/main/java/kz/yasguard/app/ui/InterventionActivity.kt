package kz.yasguard.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kz.yasguard.app.data.Prefs

/**
 * Full-screen red STOP intervention triggered by the Context Fusion ML engine
 * when an elderly user opens Kaspi/Halyk/AnyDesk or receives an OTP during an unknown call.
 *
 * Automatically speaks the warning aloud in Kazakh or Russian and offers 1-tap "Call Family".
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

        val score = intent.getDoubleExtra("score", 0.95)
        val explanationKk = intent.getStringExtra("explanation_kk")
            ?: "ТОҚТАҢЫЗ! Бейтаныс адаммен сөйлесіп тұрғанда ақша аудармаңыз және SMS кодты айтпаңыз!"
        val explanationRu = intent.getStringExtra("explanation_ru")
            ?: "СТОП! Не переводите деньги и не диктуйте SMS-коды во время звонка с незнакомцем!"
        val evidence = intent.getStringArrayListExtra("evidence") ?: arrayListOf()

        val lang = prefs.language
        val spoken = if (lang == "kk") explanationKk else explanationRu
        if (prefs.autoSpeak) {
            speech.speak(spoken, lang)
        }

        setContent {
            YasGuardTheme {
                InterventionScreen(
                    lang = lang,
                    scorePercent = (score * 100).toInt().coerceIn(1, 99),
                    explanationKk = explanationKk,
                    explanationRu = explanationRu,
                    evidence = evidence,
                    familyName = prefs.familyName,
                    hasFamilyPhone = prefs.familyPhone.isNotBlank(),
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
        val body = "YasGuard SOS! Мне звонил незнакомый человек и сработала защита от мошенников: " +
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
private fun InterventionScreen(
    lang: String,
    scorePercent: Int,
    explanationKk: String,
    explanationRu: String,
    evidence: List<String>,
    familyName: String,
    hasFamilyPhone: Boolean,
    onSpeakAgain: () -> Unit,
    onCallFamily: () -> Unit,
    onSmsFamily: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(YasColors.DangerRed)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text(
            text = "🛑",
            fontSize = 64.sp,
        )
        Text(
            text = if (lang == "kk") "ТОҚТАҢЫЗ! АЛАЯҚТАР БОЛУЫ МҮМКІН!" else "СТОП! ЭТО МОГУТ БЫТЬ МОШЕННИКИ!",
            color = Color.White,
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            lineHeight = 34.sp,
        )
        Text(
            text = "Риск: $scorePercent% (Context Fusion AI)",
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )

        Surface(
            color = Color.White,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (lang == "kk") explanationKk else explanationRu,
                    color = YasColors.TextDark,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 27.sp,
                )
                Text(
                    text = if (lang == "kk") explanationRu else explanationKk,
                    color = YasColors.TextMuted,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                )
                if (evidence.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (lang == "kk") "Неліктен бұл ескерту шықты:" else "Почему сработала защита:",
                        color = YasColors.DangerRed,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    evidence.forEach { item ->
                        Text("• $item", color = YasColors.TextDark, fontSize = 16.sp)
                    }
                }
            }
        }

        // Giant primary action: Call Family
        Button(
            onClick = onCallFamily,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = YasColors.DangerRed),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(68.dp),
        ) {
            val label = if (hasFamilyPhone) {
                if (lang == "kk") "📞 Туысыма қоңырау ($familyName)" else "📞 Позвонить родным ($familyName)"
            } else {
                if (lang == "kk") "📞 Туысыма қоңырау шалу" else "📞 Позвонить родным"
            }
            Text(label, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }

        Button(
            onClick = onSmsFamily,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8E1919), contentColor = Color.White),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(
                text = if (lang == "kk") "✉️ Туысыма SOS хабарлама жіберу" else "✉️ Отправить SOS родным",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        OutlinedButton(
            onClick = onSpeakAgain,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text(
                text = if (lang == "kk") "🔊 Қайта оқып беру" else "🔊 Прочитать ещё раз вслух",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onDismiss,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White.copy(alpha = 0.85f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (lang == "kk") "Мен бұл адамды танимын — жабу" else "Я знаю этого человека — закрыть",
                fontSize = 16.sp,
            )
        }
    }
}
