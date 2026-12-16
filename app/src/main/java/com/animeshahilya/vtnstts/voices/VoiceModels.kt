package com.animeshahilya.vtnstts.voices

import java.util.Locale

data class ImportedVoice(
    val id: String,
    val key: String,
    val name: String,
    val label: String,
    val langTag: String,
    val era: String,
    val rootPath: String,
    val dirName: String,
    val isSpa: Boolean,
    val installFolderName: String,
) {
    val locale: Locale
        get() = Locale.forLanguageTag(langTag)

    val languageDisplay: String
        get() = locale.getDisplayName(Locale.getDefault()).ifBlank { langTag }
}
