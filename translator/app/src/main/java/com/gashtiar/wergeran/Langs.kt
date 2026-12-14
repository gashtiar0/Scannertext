package com.gashtiar.wergeran

data class Lang(val code: String, val name: String)

object Langs {
    val AUTO = Lang("auto", "ناسینەوەی خۆکار")

    // Most used first, then the rest alphabetically (Google Translate codes)
    val ALL: List<Lang> = listOf(
        Lang("ckb", "کوردی سۆرانی"),
        Lang("ku", "کوردی کورمانجی · Kurdî"),
        Lang("ar", "عەرەبی · العربية"),
        Lang("en", "ئینگلیزی · English"),
        Lang("fa", "فارسی"),
        Lang("tr", "تورکی · Türkçe"),
    ) + listOf(
        Lang("af", "Afrikaans"), Lang("sq", "Albanian · Shqip"), Lang("am", "Amharic · አማርኛ"),
        Lang("hy", "Armenian · Հայերեն"), Lang("as", "Assamese"), Lang("ay", "Aymara"),
        Lang("az", "Azerbaijani · Azərbaycan"), Lang("bm", "Bambara"), Lang("eu", "Basque · Euskara"),
        Lang("be", "Belarusian"), Lang("bn", "Bengali · বাংলা"), Lang("bho", "Bhojpuri"),
        Lang("bs", "Bosnian"), Lang("bg", "Bulgarian · Български"), Lang("ca", "Catalan"),
        Lang("ceb", "Cebuano"), Lang("zh-CN", "Chinese (Simplified) · 中文"), Lang("zh-TW", "Chinese (Traditional) · 繁體"),
        Lang("co", "Corsican"), Lang("hr", "Croatian · Hrvatski"), Lang("cs", "Czech · Čeština"),
        Lang("da", "Danish · Dansk"), Lang("dv", "Dhivehi"), Lang("doi", "Dogri"),
        Lang("nl", "Dutch · Nederlands"), Lang("eo", "Esperanto"), Lang("et", "Estonian · Eesti"),
        Lang("ee", "Ewe"), Lang("tl", "Filipino"), Lang("fi", "Finnish · Suomi"),
        Lang("fr", "French · Français"), Lang("fy", "Frisian"), Lang("gl", "Galician"),
        Lang("ka", "Georgian · ქართული"), Lang("de", "German · Deutsch"), Lang("el", "Greek · Ελληνικά"),
        Lang("gn", "Guarani"), Lang("gu", "Gujarati"), Lang("ht", "Haitian Creole"),
        Lang("ha", "Hausa"), Lang("haw", "Hawaiian"), Lang("iw", "Hebrew · עברית"),
        Lang("hi", "Hindi · हिन्दी"), Lang("hmn", "Hmong"), Lang("hu", "Hungarian · Magyar"),
        Lang("is", "Icelandic"), Lang("ig", "Igbo"), Lang("ilo", "Ilocano"),
        Lang("id", "Indonesian"), Lang("ga", "Irish · Gaeilge"), Lang("it", "Italian · Italiano"),
        Lang("ja", "Japanese · 日本語"), Lang("jw", "Javanese"), Lang("kn", "Kannada"),
        Lang("kk", "Kazakh · Қазақ"), Lang("km", "Khmer"), Lang("rw", "Kinyarwanda"),
        Lang("gom", "Konkani"), Lang("ko", "Korean · 한국어"), Lang("kri", "Krio"),
        Lang("ky", "Kyrgyz"), Lang("lo", "Lao"), Lang("la", "Latin"),
        Lang("lv", "Latvian"), Lang("ln", "Lingala"), Lang("lt", "Lithuanian"),
        Lang("lg", "Luganda"), Lang("lb", "Luxembourgish"), Lang("mk", "Macedonian"),
        Lang("mai", "Maithili"), Lang("mg", "Malagasy"), Lang("ms", "Malay · Melayu"),
        Lang("ml", "Malayalam"), Lang("mt", "Maltese"), Lang("mi", "Maori"),
        Lang("mr", "Marathi"), Lang("mni-Mtei", "Meiteilon"), Lang("lus", "Mizo"),
        Lang("mn", "Mongolian"), Lang("my", "Myanmar (Burmese)"), Lang("ne", "Nepali"),
        Lang("no", "Norwegian · Norsk"), Lang("ny", "Nyanja"), Lang("or", "Odia"),
        Lang("om", "Oromo"), Lang("ps", "Pashto · پښتو"), Lang("pl", "Polish · Polski"),
        Lang("pt", "Portuguese · Português"), Lang("pa", "Punjabi"), Lang("qu", "Quechua"),
        Lang("ro", "Romanian · Română"), Lang("ru", "Russian · Русский"), Lang("sm", "Samoan"),
        Lang("sa", "Sanskrit"), Lang("gd", "Scots Gaelic"), Lang("nso", "Sepedi"),
        Lang("sr", "Serbian · Српски"), Lang("st", "Sesotho"), Lang("sn", "Shona"),
        Lang("sd", "Sindhi"), Lang("si", "Sinhala"), Lang("sk", "Slovak"),
        Lang("sl", "Slovenian"), Lang("so", "Somali"), Lang("es", "Spanish · Español"),
        Lang("su", "Sundanese"), Lang("sw", "Swahili"), Lang("sv", "Swedish · Svenska"),
        Lang("tg", "Tajik"), Lang("ta", "Tamil"), Lang("tt", "Tatar"),
        Lang("te", "Telugu"), Lang("th", "Thai · ไทย"), Lang("ti", "Tigrinya"),
        Lang("ts", "Tsonga"), Lang("tk", "Turkmen"), Lang("ak", "Twi"),
        Lang("uk", "Ukrainian · Українська"), Lang("ur", "Urdu · اردو"), Lang("ug", "Uyghur"),
        Lang("uz", "Uzbek"), Lang("vi", "Vietnamese · Tiếng Việt"), Lang("cy", "Welsh"),
        Lang("xh", "Xhosa"), Lang("yi", "Yiddish"), Lang("yo", "Yoruba"), Lang("zu", "Zulu"),
    )

    fun byCode(code: String?): Lang? =
        if (code == "auto") AUTO else ALL.firstOrNull { it.code.equals(code, true) }
            ?: ALL.firstOrNull { code != null && it.code.substringBefore('-').equals(code.substringBefore('-'), true) }

    /** BCP-47 tag for TTS / speech recognition */
    fun localeTag(code: String): String = when (code) {
        "iw" -> "he"; "jw" -> "jv"; "zh-CN" -> "zh-CN"; "zh-TW" -> "zh-TW"
        "ckb" -> "ckb"; "mni-Mtei" -> "mni"
        else -> code
    }
}
