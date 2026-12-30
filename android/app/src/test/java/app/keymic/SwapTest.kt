package app.keymic

import app.keymic.Mixer.W
import org.junit.Assert.assertEquals
import org.junit.Test

/** The words are those the engine really wrote. */
class SwapTest {
    private val s = Swap(setOf("feature", "meeting", "deploy", "email", "budget", "corn", "first", "boston", "metro", "client", "rusty"), setOf("کن", "بفرست", "باستان", "ایمیل", "میت", "راستی"), setOf("راستی"))
    private fun l(vararg w: String) = w.mapIndexed { i, t -> W(t, i.toDouble(), i + 0.8) }
    private fun run(fa: List<W>, en: List<W>, plain: Boolean = false) = s.words(fa, listOf(en to plain)).joinToString(" ") { it.text }

    @Test fun englishWordsGetTheirOwnLetters() = assertEquals("این feature جدید یه meeting، deploy بزن", run(l("این", "فیچر", "جدید", "یه", "میتینگ،", "دیپلوی", "بزن"), listOf(W("feature", 1.0, 1.7), W("Meeting", 4.1, 4.7), W("deploy", 5.0, 5.6))))
    @Test fun persianEndingsStay() = assertEquals("budget\u200cشون کم بود", run(l("باجتشون", "کم", "بود"), listOf(W("Budget", 0.0, 0.6))))
    @Test fun aWordPersianKnowsChangesOnlyWhenItSoundsTheSame() = assertEquals("email بفرست کن", run(l("ایمیل", "بفرست", "کن"), listOf(W("email", 0.0, 0.6), W("first", 1.0, 1.6), W("corn", 2.0, 2.5))))
    @Test fun noNamesFromTheEnglishMode() = assertEquals("چین باستان", run(l("چین", "باستان"), listOf(W("in", 0.0, 0.5), W("Boston", 1.0, 1.7)), true))
    @Test fun aShortWordMustSoundTheSame() = assertEquals("گوگل میت", run(l("گوگل", "میت"), listOf(W("metro", 1.0, 1.6))))
    @Test fun anotherMomentIsAnotherWord() = assertEquals("کلاینت بود", run(l("کلاینت", "بود"), listOf(W("client", 7.0, 7.5))))
    @Test fun anEverydayPersianWordNeverChanges() = assertEquals("راستی به", run(l("راستی", "به"), listOf(W("rusty", 0.0, 0.7))))
    @Test fun unknownEnglishIsNotBelieved() = assertEquals("مربوط", run(l("مربوط"), listOf(W("Marput", 0.0, 0.7))))
    @Test fun aSpellingKnownByHeartNeedsNoSecondHearing() {
        val k = Swap(emptySet(), emptySet(), emptySet(), mapOf("فیچر" to "feature", "ددلاین" to "deadline"))
        assertEquals("این feature جدید deadline\u200cهاش، تموم", k.words(l("این", "فیچر", "جدید", "ددلاین‌هاش،", "تموم"), emptyList()).joinToString(" ") { it.text })
    }
}
