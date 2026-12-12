package com.mhw.phone.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which app a WhatsApp swipe opens, and which SIM's app each swipe action means. */
class WhatsAppAppsTest {
    private val both = setOf("com.whatsapp", "com.whatsapp.w4b", "com.clone.wa")
    private fun installed(vararg pkgs: String): (String) -> Boolean = { it in pkgs }

    @Test
    fun chosenAppOpensWhenInstalled() {
        assertEquals("com.whatsapp.w4b", whatsAppPackage("com.whatsapp.w4b") { it in both })
        assertEquals("com.clone.wa", whatsAppPackage("com.clone.wa") { it in both })
    }

    @Test
    fun automaticPrefersWhatsAppThenBusiness() {
        assertEquals("com.whatsapp", whatsAppPackage("") { it in both })
        assertEquals("com.whatsapp.w4b", whatsAppPackage("", installed("com.whatsapp.w4b")))
        assertNull(whatsAppPackage("", installed()))
    }

    @Test
    fun uninstalledChoiceFallsBackToAutomatic() {
        assertEquals("com.whatsapp", whatsAppPackage("com.clone.gone", installed("com.whatsapp")))
    }

    @Test
    fun askLeavesTheChoiceToAndroid() {
        assertNull(whatsAppPackage(WHATSAPP_APP_ASK) { it in both })
    }

    @Test
    fun swipeActionsMapToTheirSim() {
        assertEquals(0, whatsAppSwipeSim(SWIPE_ACTION_WHATSAPP))
        assertEquals(1, whatsAppSwipeSim(SWIPE_ACTION_WHATSAPP_SIM_2))
        assertNull(whatsAppSwipeSim(SWIPE_ACTION_CALL))
        assertNull(whatsAppSwipeSim(SWIPE_ACTION_MESSAGE))
    }
}
