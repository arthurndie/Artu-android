package com.hfatech.artu.security

import com.hfatech.artu.core.Settings

/**
 * Apps Artu never drives with screen automation: banking, mobile money, payments, crypto wallets, password managers
 * and authenticators. Artu can open them when asked, but never reads, taps or types inside them. The owner can add
 * more in Settings → Privacy.
 */
object Blocklist {
    private val PACKAGE_PARTS = listOf(
        "bank", "banque", "wallet", "paypal", "momo", "mobilemoney", "orangemoney", "om.cm", "mtn.mm", "wave.", "westernunion",
        "moneygram", "payoneer", "skrill", "binance", "coinbase", "metamask", "trustwallet", "exodus", "kucoin", "bybit",
        "authenticator", "authy", "password", "bitwarden", "lastpass", "onepassword", "1password", "keepass", "dashlane",
        "nordpass", "keeper", "enpass", "afriland", "ecobank", "uba", "bicec", "sgcameroun", "expressunion", "cca.bank",
        "com.google.android.apps.walletnfcrel", "com.samsung.android.spay", "net.one97.paytm", "com.mpesa",
    )
    private val LABEL = Regex(
        "\\b(bank|banque|banking|momo|mobile money|orange money|wallet|portefeuille|pay|paypal|wave|western union|moneygram|" +
            "crypto|binance|coinbase|metamask|password|mot de passe|bitwarden|lastpass|1password|keepass|dashlane|authenticator|" +
            "authy|afriland|ecobank|bicec|express union)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun isBlocked(packageName: String?, label: String?, settings: Settings): Boolean {
        val p = (packageName ?: "").lowercase()
        val l = (label ?: "").lowercase()
        if (p.isEmpty() && l.isEmpty()) return false
        if (settings.strList("EXTRA_BLOCKED_APPS").any { it.isNotBlank() && (it.lowercase() in p || it.lowercase() == l) }) return true
        return PACKAGE_PARTS.any { it in p } || LABEL.containsMatchIn(l)
    }
}
