package com.fleethub.tracker.web

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapTouchHelperTest {

    @Test
    fun mapTouchScript_targetsOpenLayersAndProtectsControls() {
        val script = MapTouchHelper.installMapTouchFixScript
        assertTrue(script.contains(".olMapViewport"))
        assertTrue(script.contains("touch-action: none"))
        assertTrue(script.contains(".olControlPanZoomBar"))
        assertTrue(script.contains(".olControlLayerSwitcher"))
        assertTrue(script.contains(".olPopup"))
        assertTrue(script.contains("mousedown"))
        assertTrue(script.contains("mousemove"))
        assertTrue(script.contains("mouseup"))
        assertTrue(script.contains("zoomIn"))
        assertTrue(script.contains("zoomOut"))
    }

    @Test
    fun mapTouchScript_isIdempotentAndZeroPolling() {
        val script = MapTouchHelper.installMapTouchFixScript
        assertTrue(script.contains("__fleethubMapTouchInstalled"))
        assertFalse(script.contains("setInterval"))
        assertFalse(script.contains("MutationObserver"))
        assertFalse(script.contains("cf-turnstile"))
    }
}
