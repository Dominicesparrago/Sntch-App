package com.sntch.app.ui

internal fun teacherPairingFeedback(code: String, status: Int): String? = when {
    code == "PAIR_DENIED" && status == 401 ->
        "Pairing was denied. Check the Wi-Fi PIN and scan a fresh CONTROL QR. " +
            "Your Wi-Fi connection remains connected; you do not need to enter the Wi-Fi PIN again."

    code == "PAIR_RATE_LIMITED" && status == 429 ->
        "Too many pairing attempts. Wait one minute before trying again. " +
            "Your Wi-Fi connection remains connected."

    else -> null
}
