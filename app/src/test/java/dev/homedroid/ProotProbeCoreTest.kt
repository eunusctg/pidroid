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

    @Test
    fun tailBufferRetainsTailAndScansEvictedLines() {
        val tail = ProotProbeCore.TailBuffer(maxBytes = 128)
        val early = (
            "proot info: vpid 1: sysexit end: clone(0xfffffffffffffdff, 0x0)\n" +
                "proot warning: ptrace(GETEVENTMSG): Invalid argument\n" +
                "proot info: vpid 1: sysexit end: clone(0xfffffffffffffdff, 0x0)\n"
            ).toByteArray(Charsets.UTF_8)
        val filler = ("x".repeat(60) + "\n").repeat(4).toByteArray(Charsets.UTF_8)
        val last = "FINAL_STALL_LINE\n".toByteArray(Charsets.UTF_8)

        // Feed in small chunks to verify line scanning across chunk boundaries.
        val combined = early + filler + last
        var i = 0
        while (i < combined.size) {
            val len = minOf(17, combined.size - i)
            tail.append(combined, i, len)
            i += len
        }

        val snap = tail.snapshot()
        assertTrue(snap.truncated)
        assertTrue(snap.text.contains("FINAL_STALL_LINE"))
        assertTrue(!snap.text.contains("GETEVENTMSG"))
        assertEquals(2, snap.erestartNoIntrCount)
        assertTrue(snap.getEventMsgError)
    }

    @Test
    fun classifiesKernelErestartAndGetEventMsgBugs() {
        val execOk = ProotProbeCore.ProbeResult(ok = true, timedOut = false, exitCode = 0, output = "")
        val erestart = ProotProbeCore.ProbeResult(
            ok = false,
            timedOut = true,
            exitCode = null,
            output = "",
            erestartNoIntrCount = 12,
        )
        val getEventMsg = ProotProbeCore.ProbeResult(
            ok = false,
            timedOut = true,
            exitCode = null,
            output = "",
            getEventMsgError = true,
        )

        val erestartMsg = ProotProbeCore.classifyFailure(execOk, erestart)
        assertTrue(erestartMsg.contains("ERESTARTNOINTR"))
        assertTrue(erestartMsg.contains("05b289263772"))
        assertTrue(ProotProbeCore.diagnosticHint(erestart)!!.contains("cgroup_leave_frozen"))

        val eventMsg = ProotProbeCore.classifyFailure(execOk, getEventMsg)
        assertTrue(eventMsg.contains("GETEVENTMSG"))
        assertTrue(ProotProbeCore.diagnosticHint(getEventMsg)!!.contains("proot#397"))

        assertEquals(null, ProotProbeCore.diagnosticHint(execOk))
        assertTrue(ProotProbeCore.FORK_CHECK_ARGV.last().contains(";"))
    }

    @Test
    fun unkillableProbeFormatsHintAndOmitsSkippedModes() {
        val unkillable = ProotProbeCore.ProbeResult(
            ok = false,
            timedOut = true,
            exitCode = null,
            output = "",
            reaped = false,
        )
        assertEquals("timed out (unkillable)", ProotProbeCore.reason(unkillable))
        assertTrue(ProotProbeCore.diagnosticHint(unkillable)!!.contains("SIGKILL"))
        val msg = ProotProbeCore.failureMessage(
            envSummary = "Android 17 (API 37, aarch64)",
            seccomp = unkillable,
            plain = null,
            noKillOnExit = null,
            execOnly = null,
            verbose = null,
        )
        assertTrue(msg.contains("unkillable kernel state"))
        assertTrue(msg.contains("seccomp: timed out (unkillable)"))
        assertTrue(!msg.contains("plain ptrace:"))
    }
}
