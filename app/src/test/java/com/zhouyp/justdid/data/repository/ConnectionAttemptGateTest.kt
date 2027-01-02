package com.zhouyp.justdid.data.repository

import org.junit.Assert.*
import org.junit.Test

class ConnectionAttemptGateTest {
    @Test fun startupSuccessEnablesPollingAndStartupFailureDoesNot() {
        val success=ConnectionAttemptGate()
        assertTrue(success.completeAttempt(success.startupTicket(),true))
        assertNotNull(success.beginPoll())
        val failure=ConnectionAttemptGate()
        assertTrue(failure.completeAttempt(failure.startupTicket(),false))
        assertNull(failure.beginPoll())
    }

    @Test fun onlyStartupFailureIsSilent() {
        assertFalse(shouldShowConnectionFailure(ConnectionOrigin.STARTUP))
        assertTrue(shouldShowConnectionFailure(ConnectionOrigin.MANUAL))
        assertTrue(shouldShowConnectionFailure(ConnectionOrigin.POLL))
    }

    @Test fun manualSuccessRejectsOlderStartupFailure() {
        val gate=ConnectionAttemptGate()
        val cached=gate.startupTicket()
        val scan=gate.beginManual()
        assertTrue(gate.completeAttempt(scan,true))
        val poll=gate.beginPoll()!!
        assertFalse(gate.completeAttempt(cached,false))
        assertFalse(gate.isCurrent(cached))
        assertTrue(gate.isCurrent(poll))
    }

    @Test fun staleStartupSuccessCannotOverrideNewManualFailure() {
        val gate=ConnectionAttemptGate()
        val cached=gate.startupTicket()
        val scan=gate.beginManual()
        assertTrue(gate.completeAttempt(scan,false))
        assertFalse(gate.completeAttempt(cached,true))
        assertNull(gate.beginPoll())
    }

    @Test fun newerScanOwnsBothConnectionAndPoll() {
        val gate=ConnectionAttemptGate()
        gate.completeAttempt(gate.startupTicket(),true)
        val oldPoll=gate.beginPoll()!!
        val olderScan=gate.beginManual()
        assertNull(gate.beginPoll())
        val latestScan=gate.beginManual()
        assertFalse(gate.completePollFailure(oldPoll))
        assertFalse(gate.completeAttempt(olderScan,true))
        assertTrue(gate.completeAttempt(latestScan,true))
        val newPoll=gate.beginPoll()!!
        assertFalse(gate.isCurrent(oldPoll))
        assertTrue(gate.isCurrent(newPoll))
    }

    @Test fun stoppedWhileStartupPendingMustNotStartPollUntilResumed() {
        val gate=ConnectionAttemptGate()
        gate.pausePolling()
        assertTrue(gate.completeAttempt(gate.startupTicket(),true))
        assertNull(gate.beginPoll())
        gate.resumePolling()
        assertNotNull(gate.beginPoll())
    }

    @Test fun pausedOrReplacedPollCannotDisconnectCurrentConnection() {
        val gate=ConnectionAttemptGate()
        gate.completeAttempt(gate.startupTicket(),true)
        val first=gate.beginPoll()!!
        gate.pausePolling()
        assertFalse(gate.completePollFailure(first))
        gate.resumePolling()
        val second=gate.beginPoll()!!
        val third=gate.beginPoll()!!
        assertFalse(gate.completePollFailure(second))
        assertTrue(gate.completePollFailure(third))
        assertNull(gate.beginPoll())
    }

    @Test fun cancellationOfCurrentRequestFailsClosedButStaleCancellationCannotOverwrite() {
        val gate=ConnectionAttemptGate()
        val cancelled=gate.beginManual()
        val current=gate.beginManual()
        assertFalse(gate.completeAttempt(cancelled,false))
        assertTrue(gate.completeAttempt(current,false))
        assertNull(gate.beginPoll())
        assertFalse(gate.completeAttempt(current,true))
    }

    @Test fun validPollFailureAppliesOnceAndNotificationOwnershipStopsOnPause() {
        val gate=ConnectionAttemptGate()
        gate.completeAttempt(gate.startupTicket(),true)
        val poll=gate.beginPoll()!!
        assertTrue(gate.completePollFailure(poll))
        assertFalse(gate.completePollFailure(poll))
        assertTrue(gate.isCurrent(poll))
        gate.pausePolling()
        assertFalse(gate.isCurrent(poll))
    }
}
