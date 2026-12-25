package dev.homedroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProotProbeCoreTest {
    @Test
    fun modeLabelsReflectFlags() {
        assertEquals("seccomp", ProotProbeCore.Mode(seccomp = true, killOnExit = true).label)
        assertEquals("plain ptrace", ProotProbeCore.Mode(seccomp = false, killOnExit = true).label)
        assertEquals(
            "plain ptrace (no kill-on-exit)",
            ProotProbeCore.Mode(seccomp = false, killOnExit = false).label,
        )
    }

    @Test
    fun summarizeOutputKeepsLastNonEmptyLinesAndCapsLength() {
        val longLine = "a".repeat(220)
        val raw = "\nline1\n  \nline2\nline3\n$longLine\n"
        val tail = ProotProbeCore.summarizeOutput(raw, maxLines = 2, maxLineLen = 20)
        assertEquals(listOf("line3", "a".repeat(19) + "…"), tail)
    }

    @Test
    fun classifiesForkHangVsExecStall() {
        val execOk = ProotProbeCore.ProbeResult(ok = true, timedOut = false, exitCode = 0, output = "")
        val execTimedOut = ProotProbeCore.ProbeResult(ok = false, timedOut = true, exitCode = null, output = "")
        assertTrue(ProotProbeCore.classifyFailure(execOk, null).contains("forks a child"))
        assertTrue(ProotProbeCore.classifyFailure(execTimedOut, null).contains("without forking"))
    }

    @Test
    fun failureMessageIncludesAllModeOutcomes() {
        val timedOut = ProotProbeCore.ProbeResult(false, timedOut = true, exitCode = null, output = "")
        val execOk = ProotProbeCore.ProbeResult(true, timedOut = false, exitCode = 0, output = "")
        val msg = ProotProbeCore.failureMessage(
            envSummary = "Android 17 (API 37, arm64)",
            seccomp = timedOut,
            plain = timedOut,
            noKillOnExit = timedOut,
            execOnly = execOk,
            verbose = null,
        )
        assertTrue(msg.contains("Android 17"))
        assertTrue(msg.contains("seccomp: timed out"))
        assertTrue(msg.contains("plain ptrace: timed out"))
        assertTrue(msg.contains("no --kill-on-exit: timed out"))
    }
}
