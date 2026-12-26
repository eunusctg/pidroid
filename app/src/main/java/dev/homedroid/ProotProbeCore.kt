package dev.homedroid

/**
 * Pure helpers for probing proot compatibility modes and formatting diagnostics
 * when a device kernel or Android release stalls or rejects proot.
 */
object ProotProbeCore {
    /** Per-probe timeout for a minimal command inside Alpine. */
    const val PROBE_TIMEOUT_SECONDS = 5L

    /** Shorter timeout for diagnostic follow-up probes after both normal modes fail. */
    const val DIAG_TIMEOUT_SECONDS = 4L

    /** Max captured output bytes per probe. */
    const val MAX_OUTPUT_BYTES = 16 * 1024

    /** Max idle time before any line of output/progress arrives during an Alpine script run. */
    const val INITIAL_SILENCE_TIMEOUT_MS = 45_000L

    /** Max idle time after output/progress has already started during an Alpine script run. */
    const val IDLE_STALL_TIMEOUT_MS = 180_000L

    /** Forces BusyBox ash to fork/clone rather than exec-optimizing a single command. */
    val FORK_CHECK_ARGV = listOf("/bin/sh", "-c", "/bin/true; /bin/true")

    /** Working proot execution mode discovered by probing. */
    data class Mode(
        val seccomp: Boolean,
        val killOnExit: Boolean = true,
    ) {
        val label: String
            get() = when {
                seccomp && killOnExit -> "seccomp"
                !seccomp && killOnExit -> "plain ptrace"
                seccomp -> "seccomp (no kill-on-exit)"
                else -> "plain ptrace (no kill-on-exit)"
            }
    }

    /** Result of one bounded proot probe invocation. */
    data class ProbeResult(
        val ok: Boolean,
        val timedOut: Boolean,
        val exitCode: Int?,
        val output: String,
        val erestartNoIntrCount: Int = 0,
        val getEventMsgError: Boolean = false,
        val reaped: Boolean = true,
    )

    /**
     * Thread-safe bounded ring buffer that keeps the tail of streamed probe output
     * while scanning every line (even lines later evicted from the tail) for known
     * Android/Linux ptrace failure signatures.
     */
    class TailBuffer(private val maxBytes: Int = MAX_OUTPUT_BYTES) {
        private val ring = ByteArray(maxBytes.coerceAtLeast(128))
        private var writePos = 0
        private var totalBytes = 0L
        private val currentLine = StringBuilder()
        private var erestartNoIntrCount = 0
        private var getEventMsgError = false

        @Synchronized
        fun append(buf: ByteArray, offset: Int, len: Int) {
            for (i in offset until (offset + len)) {
                val b = buf[i]
                ring[writePos] = b
                writePos = (writePos + 1) % ring.size
                totalBytes++
                if (b == '\n'.code.toByte()) {
                    inspectLine(currentLine.toString())
                    currentLine.setLength(0)
                } else if (currentLine.length < 1024) {
                    currentLine.append((b.toInt() and 0xFF).toChar())
                }
            }
        }

        private fun inspectLine(line: String) {
            if (line.contains(ERESTARTNOINTR_HEX) || line.contains("ERESTARTNOINTR")) {
                erestartNoIntrCount++
            }
            if (line.contains("GETEVENTMSG")) {
                getEventMsgError = true
            }
        }

        @Synchronized
        fun snapshot(): Captured {
            if (currentLine.isNotEmpty()) {
                inspectLine(currentLine.toString())
                currentLine.setLength(0)
            }
            val size = minOf(totalBytes, ring.size.toLong()).toInt()
            val out = ByteArray(size)
            val start = if (totalBytes >= ring.size) writePos else 0
            for (i in 0 until size) {
                out[i] = ring[(start + i) % ring.size]
            }
            return Captured(
                text = out.toString(Charsets.UTF_8),
                truncated = totalBytes > ring.size,
                erestartNoIntrCount = erestartNoIntrCount,
                getEventMsgError = getEventMsgError,
            )
        }
    }

    data class Captured(
        val text: String,
        val truncated: Boolean,
        val erestartNoIntrCount: Int,
        val getEventMsgError: Boolean,
    )

    private const val ERESTARTNOINTR_HEX = "0xfffffffffffffdff"

    /** Returns up to [maxLines] trimmed non-empty lines from the tail of [output]. */
    fun summarizeOutput(output: String, maxLines: Int = 6, maxLineLen: Int = 180): List<String> =
        output.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()
            .takeLast(maxLines.coerceAtLeast(1))
            .map { if (it.length > maxLineLen) it.take(maxLineLen - 1) + "…" else it }

    /** One-line reason string for a failed probe result. */
    fun reason(result: ProbeResult): String = when {
        result.timedOut && !result.reaped -> "timed out (unkillable)"
        result.timedOut -> "timed out"
        result.exitCode != null -> "exited ${result.exitCode}"
        else -> "failed to start"
    }

    /** Optional plain-language hint explaining a recognized kernel ptrace bug. */
    fun diagnosticHint(vararg results: ProbeResult?): String? {
        val erestartTotal = results.filterNotNull().sumOf { it.erestartNoIntrCount }
        if (erestartTotal >= 2) {
            return "Detected repeated -ERESTARTNOINTR (-513, seen ${erestartTotal}x): known Linux 4.14 cgroup v2 freezer ptrace_stop() kernel bug (missing commit 05b289263772, cgroup_leave_frozen). This breaks proot, strace, and gdb; a ROM/kernel update is required."
        }
        if (results.any { it?.getEventMsgError == true }) {
            return "Detected ptrace(GETEVENTMSG) error: known kernel ptrace fork-event bug (termux/proot#397). A ROM/kernel update is required."
        }
        if (results.any { it != null && it.timedOut && !it.reaped }) {
            return "A timed-out proot process could not be killed by SIGKILL (stuck in kernel R/D state). Stopped extra probes to avoid piling up stuck processes; reboot the phone. If rooted, enable Root features → Chroot in the web dashboard to bypass proot, or update to a ROM/kernel with Linux commit 05b289263772."
        }
        return null
    }

    /**
     * Classifies the failure when every proot execution mode failed or timed out,
     * distinguishing kernel -ERESTARTNOINTR loops (#417), GETEVENTMSG bugs (#397),
     * unkillable kernel D-state hangs, fork/clone hangs, and exec/loader failures.
     */
    fun classifyFailure(execOnly: ProbeResult?, verbose: ProbeResult?, unkillable: Boolean = false): String {
        val erestartCount = (execOnly?.erestartNoIntrCount ?: 0) + (verbose?.erestartNoIntrCount ?: 0)
        return when {
            erestartCount >= 2 ->
                "device kernel loops on -ERESTARTNOINTR (-513, seen ${erestartCount}x) during ptrace_stop() — known Linux 4.14 cgroup v2 freezer bug (missing upstream commit 05b289263772)"
            execOnly?.getEventMsgError == true || verbose?.getEventMsgError == true ->
                "device kernel reports ptrace(GETEVENTMSG) error on fork/clone (known ROM kernel ptrace bug)"
            unkillable ->
                "proot hung in an unkillable kernel state (SIGKILL could not reap it; skipped extra probes — reboot recommended)"
            execOnly?.ok == true ->
                "proot can execute /bin/true directly, but hangs/fails when /bin/sh forks a child process (likely a kernel ptrace fork/clone issue)"
            execOnly?.timedOut == true || verbose?.timedOut == true ->
                "proot stalled even without forking (/bin/true timed out)"
            else ->
                "proot could not run Alpine commands (${reason(execOnly ?: verbose ?: ProbeResult(false, false, null, ""))})"
        }
    }

    /** Concise single-line error message surfaced when no working proot mode was found. */
    fun failureMessage(
        envSummary: String,
        seccomp: ProbeResult,
        plain: ProbeResult?,
        noKillOnExit: ProbeResult?,
        execOnly: ProbeResult?,
        verbose: ProbeResult?,
    ): String {
        val parts = buildList {
            add("seccomp: ${reason(seccomp)}")
            if (plain != null) add("plain ptrace: ${reason(plain)}")
            if (noKillOnExit != null) add("no --kill-on-exit: ${reason(noKillOnExit)}")
        }.joinToString(", ")
        val unkillable = listOfNotNull(seccomp, plain, noKillOnExit, execOnly, verbose).any { it.timedOut && !it.reaped }
        val detail = classifyFailure(execOnly, verbose, unkillable = unkillable)
        return "$detail on $envSummary ($parts)"
    }
}
