package kz.yasguard.app.guard

/**
 * Real Android package names of popular Kazakhstani banks, government services,
 * remote-access apps abused by scammers, and messengers.
 */
object BankAppCatalog {

    val BANK_APPS: Map<String, String> = mapOf(
        "kz.kaspi.mobile" to "Kaspi.kz",
        "kz.kkb.homebank" to "Halyk Bank",
        "kz.ffin.bank" to "Freedom Bank",
        "kz.forte.app" to "ForteBank",
        "kz.tsb.app24" to "Jusan Bank",
        "kz.bcc.starbanking" to "Банк ЦентрКредит",
        "kz.berekebank.mobile" to "Bereke Bank",
        "kz.homecredit.bank" to "Home Credit Bank",
        "kz.eurasianbank.smartbank" to "Eurasian Bank",
        "kz.nitec.egovmobile" to "eGov Mobile",
    )

    val REMOTE_ACCESS_APPS: Map<String, String> = mapOf(
        "com.anydesk.anydeskandroid" to "AnyDesk",
        "com.carriez.flutter_hbb" to "RustDesk",
        "com.teamviewer.quicksupport.market" to "TeamViewer QuickSupport",
        "com.teamviewer.teamviewer.market.mobile" to "TeamViewer",
        "com.sand.airdroid" to "AirDroid",
    )

    val MESSENGER_PACKAGES: Set<String> = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "com.instagram.android",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
    )

    val VOIP_CALL_PACKAGES: Set<String> = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
    )
}
