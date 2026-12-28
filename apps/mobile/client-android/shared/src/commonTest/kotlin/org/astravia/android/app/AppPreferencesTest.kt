package org.astravia.android.app

import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.astravia.android.domain.cloud.AppMode

class AppPreferencesTest {
    @Test
    fun persistsTextScaleVoiceMemoryAndLaunchPreferences() {
        val backing = MapSettings()
        val prefs = AppPreferences(backing)
        assertEquals(TextScale.Standard, prefs.textScale.value)
        assertFalse(prefs.openNewChatOnLaunch.value)
        assertEquals(AppMode.Cloud, prefs.defaultLaunchMode.value)
        assertFalse(prefs.voiceAutoRead.value)
        assertEquals(1.0f, prefs.voiceRate.value)
        assertTrue(prefs.cloudMemoryEnabled.value)

        prefs.setTextScale(TextScale.Large)
        prefs.setOpenNewChatOnLaunch(true)
        prefs.setDefaultLaunchMode(AppMode.Computer)
        prefs.setVoiceAutoRead(true)
        prefs.setVoiceRate(1.4f)
        prefs.setCloudMemoryEnabled(false)
        prefs.setCloudMemoryText("Use concise Kotlin examples.")

        val reloaded = AppPreferences(backing)
        assertEquals(TextScale.Large, reloaded.textScale.value)
        assertTrue(reloaded.openNewChatOnLaunch.value)
        assertEquals(AppMode.Computer, reloaded.defaultLaunchMode.value)
        assertTrue(reloaded.voiceAutoRead.value)
        assertEquals(1.4f, reloaded.voiceRate.value)
        assertFalse(reloaded.cloudMemoryEnabled.value)
        assertEquals("Use concise Kotlin examples.", reloaded.cloudMemoryText.value)
    }

    @Test
    fun clampsVoiceRateIntoSupportedRange() {
        val prefs = AppPreferences(MapSettings())
        prefs.setVoiceRate(3.5f)
        assertEquals(1.6f, prefs.voiceRate.value)
        prefs.setVoiceRate(0.1f)
        assertEquals(0.6f, prefs.voiceRate.value)
    }
}
