package com.briefradar.app.capture

data class SupportedApp(
    val packageName: String,
    val displayName: String,
    val isEmail: Boolean = false
)

object SupportedApps {
    const val WHATSAPP = "com.whatsapp"
    const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"
    const val INSTAGRAM = "com.instagram.android"
    const val INSTAGRAM_LITE = "com.instagram.lite"
    const val GMAIL = "com.google.android.gm"
    const val OUTLOOK = "com.microsoft.office.outlook"
    const val TELEGRAM = "org.telegram.messenger"

    val ALL = listOf(
        SupportedApp(WHATSAPP, "WhatsApp"),
        SupportedApp(WHATSAPP_BUSINESS, "WhatsApp Business"),
        SupportedApp(INSTAGRAM, "Instagram"),
        SupportedApp(INSTAGRAM_LITE, "Instagram Lite"),
        SupportedApp(GMAIL, "Gmail", isEmail = true),
        SupportedApp(OUTLOOK, "Outlook", isEmail = true),
        SupportedApp(TELEGRAM, "Telegram")
    )

    val DEFAULT_PACKAGES: Set<String> = setOf(
        WHATSAPP,
        WHATSAPP_BUSINESS,
        INSTAGRAM,
        INSTAGRAM_LITE,
        GMAIL,
        OUTLOOK
    )

    private val byPackage = ALL.associateBy { it.packageName }

    fun displayNameFor(packageName: String): String =
        byPackage[packageName]?.displayName ?: packageName.substringAfterLast('.')

    fun isEmailApp(packageName: String): Boolean =
        byPackage[packageName]?.isEmail == true

    fun isInstagramApp(packageName: String): Boolean =
        packageName == INSTAGRAM || packageName == INSTAGRAM_LITE
}
