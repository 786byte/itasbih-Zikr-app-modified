package com.zikr.ring.logic

/** Arabic script for common zikr, found from the transliterated name the user typed. Offline, no lookup. */
object ArabicNames {
    private val table: List<Pair<List<String>, String>> = listOf(
        listOf("astaghfirullah", "lazim") to "أَسْتَغْفِرُ ٱللَّٰهَ ٱلْعَظِيمَ",
        listOf("astaghfirullah", "azim") to "أَسْتَغْفِرُ ٱللَّٰهَ ٱلْعَظِيمَ",
        listOf("astaghfirullah") to "أَسْتَغْفِرُ ٱللَّٰهَ",
        listOf("sallallahu", "alaihi") to "صَلَّى ٱللَّٰهُ عَلَيْهِ وَسَلَّمَ",
        listOf("allahumma", "salli") to "ٱللَّٰهُمَّ صَلِّ عَلَىٰ مُحَمَّدٍ",
        listOf("durood") to "ٱللَّٰهُمَّ صَلِّ عَلَىٰ مُحَمَّدٍ",
        listOf("darood") to "ٱللَّٰهُمَّ صَلِّ عَلَىٰ مُحَمَّدٍ",
        listOf("durud") to "ٱللَّٰهُمَّ صَلِّ عَلَىٰ مُحَمَّدٍ",
        listOf("salawat") to "ٱللَّٰهُمَّ صَلِّ عَلَىٰ مُحَمَّدٍ",
        listOf("alhamdulillah", "hamid") to "ٱلْحَمْدُ لِلَّٰهِ يَا حَمِيدُ",
        listOf("alhamdulillah") to "ٱلْحَمْدُ لِلَّٰهِ",
        listOf("subhanallah", "bihamdihi", "azim") to "سُبْحَانَ ٱللَّٰهِ وَبِحَمْدِهِ سُبْحَانَ ٱللَّٰهِ ٱلْعَظِيمِ",
        listOf("subhanallah", "bihamdihi") to "سُبْحَانَ ٱللَّٰهِ وَبِحَمْدِهِ",
        listOf("subhanallah") to "سُبْحَانَ ٱللَّٰهِ",
        listOf("allahuakbar") to "ٱللَّٰهُ أَكْبَرُ",
        listOf("allahu") to "ٱللَّٰهُ",
        listOf("lahawla") to "لَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِٱللَّٰهِ",
        listOf("lailahaillallah") to "لَا إِلَٰهَ إِلَّا ٱللَّٰهُ",
        listOf("hasbunallah") to "حَسْبُنَا ٱللَّٰهُ وَنِعْمَ ٱلْوَكِيلُ",
        listOf("bismillah") to "بِسْمِ ٱللَّٰهِ",
        listOf("yahayyu") to "يَا حَيُّ يَا قَيُّومُ",
    )

    /** "Astaghfirullah Lazim" → "أَسْتَغْفِرُ ٱللَّٰهَ ٱلْعَظِيمَ"; "" when unknown. */
    fun guess(name: String): String {
        val n = name.lowercase().replace(Regex("[^a-z]"), "")
            .replace("subhanallahi", "subhanallah").replace("subhan allah", "subhanallah")
            .replace("illallah", "illallah").replace("lailaha", "lailaha")
            .replace("hawlawala", "hawla").replace("lahawlawala", "lahawla")
        return table.firstOrNull { (keys, _) -> keys.all { it in n } }?.second ?: ""
    }
}
