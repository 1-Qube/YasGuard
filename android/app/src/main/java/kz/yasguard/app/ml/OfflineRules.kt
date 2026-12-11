package kz.yasguard.app.ml

import kz.yasguard.app.data.LiveCallCoaching
import kz.yasguard.app.data.Risk
import kz.yasguard.app.data.Verdict

/**
 * Tier 0 ON-DEVICE rules + Kazakh brand link checker (runs in < 1 ms, 100% offline!).
 * Used automatically:
 *   1. Inside YasGuardNotificationListener to screen incoming SMS/WhatsApp/Telegram privately.
 *   2. Whenever the phone is offline or not connected to the FastAPI backend.
 */
object OfflineRules {

    private data class Rule(val tactic: String, val weight: Double, val regex: Regex)

    private val rules = listOf(
        Rule("otp_request", 0.65, Regex("(продиктуй|назови|сообщи|отправь|перешли|скинь)\\w*\\s+(\\w+\\s+){0,3}код|код\\w*\\s+(из|с)\\s+(смс|sms)|cvv|cvc|кодты\\s+(\\w+\\s+){0,3}(айт|жібер|бер)|артындағы\\s+үш\\s+сан|(send|tell|give|read|share|say|dictate|confirm)\\s+(me\\s+)?(your\\s+|the\\s+|a\\s+)?(\\d-?digit\\s+)?(sms\\s+|verification\\s+|security\\s+|otp\\s+)?code", RegexOption.IGNORE_CASE)),
        Rule("remote_access", 0.65, Regex("anydesk|any desk|rustdesk|teamviewer|энидеск|демонстрац\\w+ экрана|экранды көрсет|share\\s+your\\s+screen", RegexOption.IGNORE_CASE)),
        Rule("personal_data_request", 0.48, Regex("(сообщите|назовите|введите)\\s+(\\w+\\s+){0,2}(номер\\w*\\s+карт|данные карт|иин|паспорт)|карта\\s+(нөмір|деректер)|жсн|(send|give|tell|share|enter)\\s+(me\\s+)?(your\\s+)?(bank\\s+|credit\\s+)?(card\\s*(number|details|cvv|cvc|pin)?|password|pin)", RegexOption.IGNORE_CASE)),
        Rule("secrecy", 0.42, Regex("никому не (говори|рассказыв)|тайн\\w* следстви|не кладите трубку|(?<!кодты\\s)(?<!оны\\s)ешкімге\\s+айтпа|тұтқаны қоймаңыз|keep\\s+this\\s+(call\\s+)?secret|don'?t\\s+tell\\s+anyone", RegexOption.IGNORE_CASE)),
        Rule("payment_request", 0.38, Regex("(безопасн|резервн|защищ[её]нн)\\w*\\s+сч[её]т|қауіпсіз\\s+шот|safe\\s+account|(?<!назар\\s)аударыңыз|ақша\\s+(жібер|аудар|керек)|переве(ди|дите)\\s+(\\w+\\s+){0,3}(\\d|деньг|на )|(transfer|send|wire|pay)\\s+(\\w+\\s+){0,2}(money|funds|gift\\s+card)", RegexOption.IGNORE_CASE)),
        Rule("authority", 0.30, Regex("служб\\w* безопасности|нацбанк|национальн\\w* банк|полици|кнб|следовател|прокуратур|қауіпсіздік қызмет|ұлттық банк|тергеуші|ұқк|(я|мы|звоню)\\s+(вам\\s+)?из\\s+(каспи|kaspi|халык|halyk|банка|egov|полици)|(i\\s+am|i'?m|calling)\\s+from\\s+(the\\s+)?(kaspi|halyk|egov|bank|police)|bank\\s+security|fraud\\s+department", RegexOption.IGNORE_CASE)),
        Rule("urgency", 0.25, Regex("срочно|немедленно|будет\\s+(заблокир|отключ|удал|заморож)|шұғыл|тез арада|дереу|бұғатталады|urgently|immediately|account\\s+(has\\s+been\\s+)?(locked|blocked|suspended)", RegexOption.IGNORE_CASE)),
        Rule("too_good_to_be_true", 0.32, Regex("выиграл\\w*|единовременн\\w+\\s+выплат|пассивн\\w+\\s+доход|ұтып алдыңыз|біржолғы төлем|300%|you\\s+(have\\s+)?won|guaranteed\\s+(profit|income)", RegexOption.IGNORE_CASE)),
        Rule("emotional_pressure", 0.35, Regex("попал\\w* в (аварию|дтп|беду)|апатқа түстім|авария болды|полиция ұстап алды|новый номер|жаңа нөмір|had\\s+an\\s+accident|arrested\\s+by\\s+police", RegexOption.IGNORE_CASE)),
    )

    private val safetyRegex = Regex(
        "никому не (сообщайте|говорите)|не сообщайте (его|код)|кодты ешкімге|оны ешкімге айтпаңыз|никогда не (просит|запрашивает|требует)|ешқашан\\s+\\S*\\s*код\\w*\\s+(сұрамайды|айтпаңыз)|never\\s+(share|tell)\\s+(this\\s+)?code",
        RegexOption.IGNORE_CASE,
    )

    private val urlRegex = Regex("(?:https?://)?(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:/[^\\s,;\"')]*)?", RegexOption.IGNORE_CASE)
    private val officialDomains = setOf(
        "kaspi.kz", "halykbank.kz", "homebank.kz", "egov.kz", "gov.kz", "enpf.kz",
        "olx.kz", "krisha.kz", "kolesa.kz", "kazpost.kz", "kcell.kz", "activ.kz",
        "beeline.kz", "tele2.kz", "freedombank.kz", "bcc.kz", "jusan.kz", "forte.kz",
        "technodom.kz", "magnum.kz", "airastana.com", "google.com", "whatsapp.com", "t.me",
    )
    private val kzBrands = listOf("kaspi", "halyk", "egov", "enpf", "kazpost", "kcell", "beeline", "tele2", "jusan", "krisha", "kolesa")
    private val riskyTlds = setOf("top", "xyz", "icu", "online", "site", "click", "shop", "live", "sbs", "cfd", "buzz")

    /** Detects a 4-6 digit OTP code arriving in an SMS/bank notification (for Context Fusion). */
    fun looksLikeOtpNotification(text: String): Boolean {
        val hasCode = Regex("\\b\\d{4,6}\\b").containsMatchIn(text)
        val hasKeyword = Regex("код|code|пароль|растау|кіру|otp|sms|kaspi|halyk|egov|freedom|forte|jusan", RegexOption.IGNORE_CASE)
            .containsMatchIn(text)
        return hasCode && hasKeyword
    }

    fun analyze(text: String): Verdict {
        val tactics = mutableListOf<String>()
        val evidence = mutableListOf<String>()
        var keep = 1.0

        for (rule in rules) {
            val match = rule.regex.find(text)
            if (match != null) {
                tactics += rule.tactic
                evidence += match.value.trim()
                keep *= (1.0 - rule.weight)
            }
        }
        var ruleScore = 1.0 - keep

        val isSafety = safetyRegex.containsMatchIn(text)
        if (isSafety && "remote_access" !in tactics) {
            ruleScore *= 0.15
        }

        // Check any URLs inside the text for fake KZ brand domains
        var linkScore = 0.0
        for (match in urlRegex.findAll(text)) {
            val raw = match.value.trimEnd('.')
            val host = raw.substringAfter("://").substringBefore("/").substringBefore(":").lowercase()
            if (host.isBlank()) continue
            val official = officialDomains.any { host == it || host.endsWith(".$it") }
            if (official) continue
            val norm = host.replace('0', 'o').replace('1', 'l').replace('3', 'e')
                .replace('4', 'a').replace('5', 's')
            var lKeep = 1.0
            val hitBrand = kzBrands.firstOrNull { norm.contains(it) }
            if (hitBrand != null) {
                lKeep *= (1.0 - 0.65)
                evidence += "$host: подделка под '$hitBrand'"
            }
            val tld = host.substringAfterLast('.')
            if (tld in riskyTlds) {
                lKeep *= (1.0 - 0.35)
                evidence += "$host: подозрительная зона .$tld"
            }
            if (host.contains("xn--")) {
                lKeep *= (1.0 - 0.50)
                evidence += "$host: скрытые символы (punycode)"
            }
            linkScore = maxOf(linkScore, 1.0 - lKeep)
        }
        if (linkScore >= 0.5 && "suspicious_link" !in tactics) {
            tactics += "suspicious_link"
        }

        val combined = maxOf(
            1.0 - (1.0 - 0.80 * ruleScore) * (1.0 - 0.90 * linkScore),
            if (!isSafety && ruleScore >= 0.70) ruleScore else 0.0,
        )
        val risk = when {
            combined >= 0.70 -> Risk.HIGH
            combined >= 0.45 -> Risk.MEDIUM
            else -> Risk.LOW
        }

        val (en, kk, ru) = when (risk) {
            Risk.HIGH -> Triple(
                "This looks like a scam! Never transfer money or share SMS codes — call a family member you trust.",
                "Бұл алаяқтар болуы мүмкін! Ақша аудармаңыз, SMS кодты айтпаңыз және туысыңызға хабарласыңыз.",
                "Это похоже на мошенников! Не переводите деньги, не говорите SMS-код и позвоните родным.",
            )
            Risk.MEDIUM -> Triple(
                "Be careful! Suspicious signs were found — check with someone you trust before paying or clicking.",
                "Абай болыңыз! Күдікті белгілер табылды. Төлем жасамас бұрын туыстарыңызбен ақылдасыңыз.",
                "Будьте осторожны! Есть подозрительные признаки. Посоветуйтесь с родными, прежде чем платить.",
            )
            Risk.LOW -> Triple(
                "No scam signs found. Still, never share SMS codes or card details with strangers.",
                "Қауіпті белгілер табылған жоқ. Бірақ ешкімге SMS кодты айтпаңыз.",
                "Опасных признаков не найдено. Но всё равно никому не говорите SMS-коды.",
            )
        }

        return Verdict(
            risk = risk,
            score = combined,
            scamType = if (risk == Risk.LOW) "none" else "other",
            tactics = tactics,
            evidence = evidence.take(6),
            explanationEn = en,
            explanationKk = kk,
            explanationRu = ru,
            action = if (risk == Risk.HIGH) "hang_up_and_call_family" else "looks_safe",
            tierUsed = 0,
            signals = mapOf(
                "offline_rules" to (ruleScore * 100).toInt() / 100.0,
                "offline_link" to (linkScore * 100).toInt() / 100.0,
            ),
        )
    }

    /** Offline phone check fallback when the backend server is unreachable. */
    fun analyzePhoneOffline(raw: String): Verdict {
        val cleaned = raw.trim().replace(Regex("[^\\d+]"), "")
        val isForeign = cleaned.startsWith("+") && !cleaned.startsWith("+7")
        val isShortcode = cleaned in setOf("1414", "9999", "7111", "102", "103", "112")
        return when {
            isShortcode -> Verdict(
                risk = Risk.LOW,
                score = 0.10,
                scamType = "none",
                evidence = listOf("Official Kazakhstan shortcode: $cleaned"),
                explanationEn = "$cleaned is an official Kazakhstan number. Scammers can spoof caller ID, so always hang up and dial it yourself.",
                explanationKk = "$cleaned — Қазақстанның ресми нөмірі. Бірақ алаяқтар нөмірді жасыруы мүмкін — өзіңіз қайта шалыңыз.",
                explanationRu = "$cleaned — официальный номер Казахстана. Мошенники умеют подменять номер — лучше перезвоните сами.",
                tierUsed = 0,
            )
            isForeign -> Verdict(
                risk = Risk.MEDIUM,
                score = 0.55,
                scamType = "other",
                tactics = listOf("suspicious_caller"),
                evidence = listOf("Foreign / non-Kazakhstan number ($cleaned)"),
                explanationEn = "$cleaned is a foreign number. Kazakhstani banks, police, and eGov never call from foreign numbers.",
                explanationKk = "$cleaned — шетелдік нөмір. Қазақстан банктері мен полициясы шетелдік нөмірден шалмайды.",
                explanationRu = "$cleaned — иностранный номер. Казахстанские банки и полиция не звонят с иностранных номеров.",
                tierUsed = 0,
            )
            else -> Verdict(
                risk = Risk.LOW,
                score = 0.20,
                scamType = "none",
                evidence = listOf("Offline check ($cleaned) — connect to server for community scam reports"),
                explanationEn = "Checked offline. Hang up if any caller asks for SMS codes, card details, or urgent transfers.",
                explanationKk = "Офлайн тексерілді. SMS код немесе ақша сұраса, тұтқаны қойыңыз.",
                explanationRu = "Проверено офлайн. Если просят SMS-код или перевод — положите трубку.",
                tierUsed = 0,
            )
        }
    }

    /** Instant offline live-call coaching fallback (< 1 ms, works even with no internet). */
    fun analyzeLiveCallOffline(transcript: String): LiveCallCoaching {
        val v = analyze(transcript)
        val tset = v.tactics.toSet()
        return when {
            v.risk == Risk.LOW -> LiveCallCoaching(
                risk = Risk.LOW,
                score = v.score,
                evidence = v.evidence,
                actionHeadlineEn = "Listening — no scam signs yet",
                actionHeadlineRu = "Слушаю — признаков обмана пока нет",
                actionHeadlineKk = "Тыңдап тұрмын — алаяқтық белгісі жоқ",
                suggestedReplyEn = "Keep calm. Never share SMS codes, card details, or passwords on a call.",
                suggestedReplyRu = "Сохраняйте спокойствие. Никому не называйте SMS-коды и данные карты.",
                suggestedReplyKk = "Сабыр сақтаңыз. SMS код пен карта деректерін ешкімге айтпаңыз.",
                coachingTipEn = "Checked locally on your phone (offline).",
                coachingTipRu = "Проверено локально на телефоне (офлайн).",
                coachingTipKk = "Телефонда офлайн тексерілді.",
                shouldTriggerStop = false,
                cacheHit = false,
                latencyMs = 0.8,
            )
            "remote_access" in tset -> LiveCallCoaching(
                risk = Risk.HIGH,
                score = maxOf(v.score, 0.85),
                scamType = "remote_access",
                evidence = v.evidence,
                actionHeadlineEn = "STOP — Do NOT install any app",
                actionHeadlineRu = "СТОП — НЕ устанавливайте приложения",
                actionHeadlineKk = "ТОҚТАҢЫЗ — Қосымша орнатпаңыз",
                suggestedReplyEn = "Say: \"I do not install apps on phone calls.\" Then hang up immediately.",
                suggestedReplyRu = "Скажите: «Я не устанавливаю программы по звонку» — и положите трубку.",
                suggestedReplyKk = "«Мен қоңырау арқылы қосымша орнатпаймын» деп тұтқаны қойыңыз.",
                coachingTipEn = "AnyDesk/RustDesk lets scammers take over your phone and banking apps.",
                coachingTipRu = "AnyDesk даёт мошенникам полный контроль над вашим телефоном и банком.",
                coachingTipKk = "AnyDesk алаяқтарға телефоныңызды басқаруға мүмкіндік береді.",
                shouldTriggerStop = true,
                latencyMs = 0.8,
            )
            "otp_request" in tset -> LiveCallCoaching(
                risk = Risk.HIGH,
                score = maxOf(v.score, 0.85),
                scamType = "fake_bank_security",
                evidence = v.evidence,
                actionHeadlineEn = "Do NOT read any SMS code",
                actionHeadlineRu = "НЕ диктуйте код из СМС",
                actionHeadlineKk = "SMS кодты ЕШҚАШАН айтпаңыз",
                suggestedReplyEn = "Say: \"I never share SMS codes on the phone. I will call the bank myself.\" Then hang up.",
                suggestedReplyRu = "Скажите: «Я не называю коды из СМС. Сам(а) позвоню в банк» — и завершите звонок.",
                suggestedReplyKk = "«Мен SMS кодты айтпаймын. Өзім банкке шаламын» деп тұтқаны қойыңыз.",
                coachingTipEn = "Real Kaspi, Halyk, and eGov staff never ask you to say an SMS code.",
                coachingTipRu = "Настоящие сотрудники Kaspi, Halyk и eGov никогда не спрашивают код из СМС.",
                coachingTipKk = "Нағыз Kaspi, Halyk, eGov қызметкерлері SMS кодты сұрамайды.",
                shouldTriggerStop = true,
                latencyMs = 0.8,
            )
            else -> LiveCallCoaching(
                risk = v.risk,
                score = v.score,
                scamType = v.scamType,
                evidence = v.evidence,
                actionHeadlineEn = if (v.risk == Risk.HIGH) "Hang up — do NOT transfer money" else "Slow down — verify who is calling",
                actionHeadlineRu = if (v.risk == Risk.HIGH) "Положите трубку — НЕ переводите деньги" else "Не торопитесь — проверьте звонящего",
                actionHeadlineKk = if (v.risk == Risk.HIGH) "Тұтқаны қойыңыз — ақша АУДАРМАҢЫЗ" else "Асықпаңыз — кім екенін тексеріңіз",
                suggestedReplyEn = "Say: \"I will hang up and check with my family or call the official number myself.\"",
                suggestedReplyRu = "Скажите: «Я положу трубку и сам(а) перезвоню по официальному номеру».",
                suggestedReplyKk = "«Мен тұтқаны қойып, ресми нөмірге өзім қайта шаламын» деп айтыңыз.",
                coachingTipEn = "Never transfer funds or share codes while on an unknown phone call.",
                coachingTipRu = "Никогда не переводите деньги и не диктуйте коды во время незнакомого звонка.",
                coachingTipKk = "Бейтаныс қоңырау кезінде ақша аудармаңыз және код айтпаңыз.",
                shouldTriggerStop = v.risk == Risk.HIGH,
                latencyMs = 0.8,
            )
        }
    }
}
