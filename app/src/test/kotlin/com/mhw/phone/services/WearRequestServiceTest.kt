package com.mhw.phone.services

import com.google.android.gms.tasks.Task
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** The watch requests: which SIM a call uses, and the replies the watch app parses. */
@RunWith(RobolectricTestRunner::class)
class WearRequestServiceTest {

    // ---- chooseCallSim

    @Test
    fun requestedSimWins() {
        assertEquals(CallSim("sim2"), chooseCallSim(1, listOf("sim1", "sim2"), saved = "sim1", default = "sim1"))
    }

    @Test
    fun oneSimNeedsNoChoice() {
        assertEquals(CallSim<String>(null), chooseCallSim(-1, listOf("sim1"), saved = null, default = null))
    }

    @Test
    fun twoSimsUseTheSavedThenTheDefaultSim() {
        assertEquals(CallSim("sim2"), chooseCallSim(-1, listOf("sim1", "sim2"), saved = "sim2", default = "sim1"))
        assertEquals(CallSim("sim1"), chooseCallSim(-1, listOf("sim1", "sim2"), saved = null, default = "sim1"))
    }

    @Test
    fun twoSimsWithNoDefaultAskTheWatch() {
        val choice = chooseCallSim(-1, listOf("sim1", "sim2"), saved = null, default = null)
        assertTrue(choice.needSim)
        assertNull(choice.handle)
    }

    @Test
    fun invalidSimIndexFallsBackToTheUsualChoice() {
        assertEquals(CallSim("sim1"), chooseCallSim(5, listOf("sim1", "sim2"), saved = null, default = "sim1"))
    }

    // ---- onRequest

    private val service = Robolectric.buildService(WearRequestService::class.java).get()

    // The reply is set on a background thread; Tasks.await refuses the main (test) thread
    private fun <T> Task<T>.awaitDone(): Task<T> {
        repeat(200) {
            if (isComplete) return this
            Thread.sleep(10)
        }
        error("no reply")
    }

    @Test
    fun favoritesReplyIsAnItemsList() {
        val reply = service.onRequest("node", "/mhw/favorites", ByteArray(0)).awaitDone()
        val json = JSONObject(String(reply.result))
        assertEquals(0, json.getJSONArray("items").length()) // no contacts permission in the test
    }

    @Test
    fun callIsRefusedWithoutThePhonePermission() {
        val request = JSONObject().put("number", "0500000001").put("sim", -1).put("confirmed", true)
        val reply = service.onRequest("node", "/mhw/call", request.toString().toByteArray()).awaitDone()
        assertEquals("not_allowed", String(reply.result))
    }

    @Test
    fun unknownPathFails() {
        val reply = service.onRequest("node", "/mhw/nope", ByteArray(0)).awaitDone()
        assertFalse(reply.isSuccessful)
    }
}
