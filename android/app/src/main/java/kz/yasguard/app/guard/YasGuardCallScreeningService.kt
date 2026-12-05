package kz.yasguard.app.guard

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import androidx.core.content.ContextCompat
import kz.yasguard.app.ml.ContextFusionEngine

/**
 * Screens incoming GSM calls BEFORE the phone rings (Android 10+ ROLE_CALL_SCREENING).
 *
 * Notice: Android NEVER gives call audio to CallScreeningService — only metadata (phone number).
 * We use that metadata to tell ContextFusionEngine whether the caller is:
 *   - unknown (not in contacts)
 *   - foreign (outside +7 Kazakhstan/CIS prefix)
 */
class YasGuardCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart.orEmpty().trim()
        val isKnownContact = isNumberInContacts(number)
        val isForeign = number.startsWith("+") && !number.startsWith("+7")

        ContextFusionEngine.onCallStarted(
            isUnknown = !isKnownContact,
            isForeignOrVoip = isForeign,
            isReported = false,
        )

        // We never silently drop a call (could be a doctor or relative from a new number);
        // instead we let it ring and keep Context Fusion ready if a bank app or OTP triggers.
        respondToCall(callDetails, CallResponse.Builder().build())
    }

    private fun isNumberInContacts(number: String): Boolean {
        if (number.isBlank()) return false
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return false

        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(number),
            )
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)
                ?.use { it.moveToFirst() } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
