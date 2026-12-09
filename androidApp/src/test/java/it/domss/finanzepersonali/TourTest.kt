package it.domss.finanzepersonali

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TourTest {
    private fun user(json: String) = JsonParser.parseString(json).asJsonObject

    @Test fun readsTheFlagFromUserMetadata() {
        assertTrue(onboardingDoneFrom(user("""{"id":"u1","user_metadata":{"onboarding_done":true}}""")))
        assertFalse(onboardingDoneFrom(user("""{"id":"u1","user_metadata":{"onboarding_done":false}}""")))
        assertFalse(onboardingDoneFrom(user("""{"id":"u1","user_metadata":{}}""")))
        assertFalse(onboardingDoneFrom(user("""{"id":"u1"}""")))
        assertFalse(onboardingDoneFrom(user("""{"id":"u1","user_metadata":{"onboarding_done":"true"}}""")))
    }

    @Test fun tourStartsWithWelcomeAndUsesOnlyKnownPages() {
        assertEquals(null, ANDROID_TOUR.first().target)
        val pages = setOf("Panoramica", "Movimenti", "Conti", "Altro")
        assertTrue(ANDROID_TOUR.all { it.page in pages })
        assertTrue(ANDROID_TOUR.all { it.title.isNotBlank() && it.text.length in 20..260 })
    }
}
