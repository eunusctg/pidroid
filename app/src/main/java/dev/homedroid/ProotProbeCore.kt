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
    )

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
        result.timedOut -> "timed out"
        result.exitCode != null -> "exited ${result.exitCode}"
        else -> "failed to start"
    }

    /**
     * Classifies the failure when every proot execution mode failed or timed out,
     * distinguishing fork/clone hangs (such as ptrace fork PID 0 bugs) from exec/loader failures.
     */
    fun classifyFailure(execOnly: ProbeResult?, verbose: ProbeResult?): String = when {
        execOnly?.ok == true ->
            "proot can execute /bin/true directly, but hangs/fails when /bin/sh forks a child process (likely a kernel ptrace fork/clone issue)"
        execOnly?.timedOut == true || verbose?.timedOut == true ->
            "proot stalled even without forking (/bin/true timed out)"
        else ->
            "proot could not run Alpine commands (${reason(execOnly ?: verbose ?: ProbeResult(false, false, null, ""))})"
    }

    /** Concise single-line error message surfaced when no working proot mode was found. */
    fun failureMessage(
        envSummary: String,
        seccomp: ProbeResult,
        plain: ProbeResult,
        noKillOnExit: ProbeResult?,
        execOnly: ProbeResult?,
        verbose: ProbeResult?,
    ): String {
        val parts = buildList {
            add("seccomp: ${reason(seccomp)}")
            add("plain ptrace: ${reason(plain)}")
            if (noKillOnExit != null) add("no --kill-on-exit: ${reason(noKillOnExit)}")
        }.joinToString(", ")
        val detail = classifyFailure(execOnly, verbose)
        return "$detail on $envSummary ($parts)"
    }
}
