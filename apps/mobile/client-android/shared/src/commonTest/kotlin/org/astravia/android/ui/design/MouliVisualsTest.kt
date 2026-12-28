package org.astravia.android.ui.design

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MouliVisualsTest {
    @Test
    fun phaseAtCoversAllSevenPhasesAndWraps() {
        assertEquals(MouliLogoPhase.Wordmark, MouliLogoMotion.phaseAt(0.0).first)
        assertEquals(MouliLogoPhase.Play, MouliLogoMotion.phaseAt(2_800.0).first)
        assertEquals(MouliLogoPhase.Idle, MouliLogoMotion.phaseAt(5_300.0).first)
        assertEquals(MouliLogoPhase.LookUp, MouliLogoMotion.phaseAt(7_500.0).first)
        assertEquals(MouliLogoPhase.Working, MouliLogoMotion.phaseAt(9_100.0).first)
        assertEquals(MouliLogoPhase.Waiting, MouliLogoMotion.phaseAt(11_700.0).first)
        assertEquals(MouliLogoPhase.Done, MouliLogoMotion.phaseAt(13_000.0).first)
        assertEquals(MouliLogoPhase.Wordmark, MouliLogoMotion.phaseAt(MouliLogoMotion.CYCLE_DURATION_MS + 100.0).first)
        assertEquals(MouliLogoPhase.Done, MouliLogoMotion.phaseAt(-100.0).first)
    }

    @Test
    fun frameTransitionsPlayWorkingDoneAndClickPulse() {
        val static = MouliLogoMotion.staticFrame()
        assertEquals(1f, static.pillOpacity)
        assertEquals(0f, static.playOpacity)
        assertEquals(0f, static.smileOpacity)
        assertEquals(0f, static.orbitWorkingOpacity)
        assertEquals(0f, static.orbitDoneOpacity)

        val play = MouliLogoMotion.frame(elapsedMs = 4_000.0, nowMs = 0.0)
        assertEquals(MouliLogoPhase.Play, play.phase)
        assertTrue(play.playOpacity > 0.9f)
        assertTrue(play.pillOpacity < 0.1f)

        val working = MouliLogoMotion.frame(elapsedMs = 10_400.0, nowMs = 1_000.0)
        assertEquals(MouliLogoPhase.Working, working.phase)
        assertTrue(working.orbitWorkingOpacity > 0.8f)

        val done = MouliLogoMotion.frame(elapsedMs = 13_900.0, nowMs = 2_000.0)
        assertEquals(MouliLogoPhase.Done, done.phase)
        assertTrue(done.smileOpacity > 0.9f)
        assertTrue(done.orbitDoneOpacity > 0.7f)

        val resting = MouliLogoMotion.frame(elapsedMs = 0.0, nowMs = 0.0, clickPulse = 0f)
        val bounced = MouliLogoMotion.frame(elapsedMs = 0.0, nowMs = 0.0, clickPulse = 1f)
        assertTrue(bounced.headY < resting.headY)
        assertTrue(bounced.headScaleY > resting.headScaleY)
    }

    @Test
    fun withUniqueKeysPreservesUniqueAndDeduplicatesCollisionsAndBlanks() {
        val input = listOf("a", "b", "a", "", "", "c")
        val keyed = input.withUniqueKeys { it }.map { it.first }
        assertEquals(listOf("a", "b", "a#1", "item", "item#1", "c"), keyed)
        assertEquals(keyed.size, keyed.toSet().size)
    }
}
