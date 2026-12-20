package com.zikr.ring.logic

import org.junit.Assert.assertEquals
import org.junit.Test

class ArabicNamesTest {
    @Test fun defaultPlanNamesAreKnown() {
        assertEquals("أَسْتَغْفِرُ ٱللَّٰهَ ٱلْعَظِيمَ", ArabicNames.guess("Astaghfirullah Lazim"))
        assertEquals("صَلَّى ٱللَّٰهُ عَلَيْهِ وَسَلَّمَ", ArabicNames.guess("Sallallahu Alaihi Wasallam"))
        assertEquals("ٱلْحَمْدُ لِلَّٰهِ يَا حَمِيدُ", ArabicNames.guess("Alhamdulillah Ya Hamid"))
        assertEquals("لَا إِلَٰهَ إِلَّا ٱللَّٰهُ", ArabicNames.guess("La ilaha illallah"))
        assertEquals("ٱللَّٰهُ أَكْبَرُ", ArabicNames.guess("Allahu Akbar"))
        assertEquals("", ArabicNames.guess("My own zikr"))
    }

    @Test fun typedArabicWins() = assertEquals("x", PlanItem(1, "Alhamdulillah", 10, "x").arabicText)
}
