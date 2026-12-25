package com.candybianca.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickActionsTest {

    @Test
    fun runningShowsPauseAndStop() {
        assertEquals(listOf(QuickActions.PAUSE, QuickActions.STOP), QuickActions.ongoingCommands(true, "running"))
    }

    @Test
    fun pausedAndDelayedShowStopOnly() {
        assertEquals(listOf(QuickActions.STOP), QuickActions.ongoingCommands(true, "paused"))
        assertEquals(listOf(QuickActions.STOP), QuickActions.ongoingCommands(true, "delayed"))
    }

    @Test
    fun idleOrOfflineShowsNoAction() {
        assertTrue(QuickActions.ongoingCommands(true, "ready").isEmpty())
        assertTrue(QuickActions.ongoingCommands(true, "off").isEmpty())
        assertTrue(QuickActions.ongoingCommands(true, "finished").isEmpty())
        assertTrue(QuickActions.ongoingCommands(true, "error").isEmpty())
        assertTrue(QuickActions.ongoingCommands(true, "unknown").isEmpty())
        assertTrue(QuickActions.ongoingCommands(false, "running").isEmpty())
    }

    @Test
    fun replayOnlyOnFinishedAlert() {
        assertTrue(QuickActions.replayOffered("finished"))
        assertFalse(QuickActions.replayOffered("error"))
        assertFalse(QuickActions.replayOffered("offline"))
    }

    @Test
    fun replayRebuildsSameCycleStartFrame() {
        val raw = """{"MachMd":"7","PrNm":"2","PrCode":"2","prstr":"Coton","Temp":"40","SpinSp":"12","RemTime":"0"}"""
        val payload = QuickActions.replayPayload(raw)
        assertNotNull(payload)
        assertTrue(payload!!.startsWith("Write=1&StSt=1&DelVl=0"))
        assertTrue(payload.contains("PrNm=2"))
        assertTrue(payload.contains("PrCode=2"))
        assertTrue(payload.contains("PrStr=Coton"))
        assertTrue(payload.contains("TmpTgt=40"))
        assertTrue(payload.contains("SpdTgt=12"))
    }

    @Test
    fun replayWithoutSavedCycleIsNull() {
        assertNull(QuickActions.replayPayload(null))
        assertNull(QuickActions.replayPayload("  "))
        assertNull(QuickActions.replayPayload("pas du json"))
        assertNull(QuickActions.replayPayload("{}"))
    }
}
