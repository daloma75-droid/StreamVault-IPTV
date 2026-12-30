package com.streamvault.app.startup

/** Guesses the language of a provider category from its name ("ES| CINE", "|FR| SERIES", "LATINO"...). */
enum class CategoryLanguage(val label: String, codes: String, words: String) {
    SPANISH("Español", "ES,ESP,SPA", "ESPAÑA,ESPANA,ESPAÑOL,ESPANOL,SPAIN,SPANISH,CASTELLANO"),
    LATINO("Latino", "LA,LAT,LATAM,MX", "LATINO,LATINOS,LATINA,LATAM"),
    ENGLISH("Inglés", "EN,ENG,UK,US,USA", "ENGLISH,INGLES,INGLÉS"),
    FRENCH("Francés", "FR,FRA", "FRANCE,FRENCH,FRANÇAIS,FRANCAIS"),
    GERMAN("Alemán", "DE,GER", "GERMANY,GERMAN,DEUTSCH,DEUTSCHLAND"),
    ITALIAN("Italiano", "IT,ITA", "ITALIA,ITALY,ITALIAN,ITALIANO"),
    PORTUGUESE("Portugués", "PT,BR,POR", "PORTUGAL,PORTUGUESE,PORTUGUÊS,BRASIL,BRAZIL"),
    ARABIC("Árabe", "AR,ARA", "ARABIC,ARAB,ARABE,ÁRABE"),
    DUTCH("Neerlandés", "NL", "NETHERLANDS,DUTCH,NEDERLAND"),
    POLISH("Polaco", "PL", "POLAND,POLISH,POLSKA"),
    ROMANIAN("Rumano", "RO,ROU", "ROMANIA,ROMANIAN"),
    TURKISH("Turco", "TR,TUR", "TURKEY,TURKISH,TÜRK,TURK"),
    RUSSIAN("Ruso", "RU,RUS", "RUSSIA,RUSSIAN");

    private val codes = codes.split(',').toSet()
    private val words = words.split(',').toSet()

    companion object {
        private val delimiters = Regex("""[|\[\](){}:•★✦▎┃│/]|\s[-–—]\s""")
        private val nonLetters = Regex("""[^\p{L}]+""")
        // Codes safe to accept when only a space follows them at the start ("ES MOVISTAR").
        private val spacedCodes = setOf("ES", "ESP", "UK", "FR", "PT")

        fun detect(categoryName: String): CategoryLanguage? {
            val name = categoryName.trim().uppercase(java.util.Locale.ROOT)
            val words = name.split(nonLetters).toSet()
            // Latino wins over Spain: "ES| LATINO" is Latin American audio.
            if (words.any { it in LATINO.words }) return LATINO
            entries.firstOrNull { language -> words.any { it in language.words } }?.let { return it }
            name.split(delimiters).map { it.trim() }.filter { it.isNotEmpty() }.forEach { segment ->
                entries.firstOrNull { segment in it.codes }?.let { return it }
            }
            val first = name.substringBefore(' ')
            return if (first in spacedCodes) entries.firstOrNull { first in it.codes } else null
        }
    }
}
