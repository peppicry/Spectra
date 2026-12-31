package app.spectra.system

import app.spectra.domain.TintReport
import kotlinx.coroutines.delay

/** Window events are hints. An activity record identifies the owner behind a floating window. */
internal data class WindowHint(val pkg: String, val activity: String, val display: Int?)

/**
 * A splash screen, an activity and its rendering surface can all send window events.
 * Keep one deadline and one focus check for a single package on a single display.
 * The event is still only a hint. It never grants ownership of the display.
 */
internal class FocusBurst(first: WindowHint) {
    @Volatile var latest = first
        private set

    fun accept(next: WindowHint): Boolean {
        if (next.pkg != latest.pkg || next.display != latest.display) return false
        latest = next
        return true
    }

    fun needsRetry(observed: WindowHint, owner: String?) =
        owner != observed.pkg && latest !== observed
}

internal fun remainingSettleMs(delayMs: Int, started: Long, now: Long) =
    (delayMs.toLong() - (now - started).coerceAtLeast(0L)).coerceAtLeast(0L)

internal sealed interface WindowFocus {
    data class App(val pkg: String) : WindowFocus
    data object Changing : WindowFocus
    data object Unavailable : WindowFocus
}

private const val OWNER = "mFocusedApp=ActivityRecord{"

private fun StringBuilder.appendOwner(line: String) {
    if (!line.startsWith(OWNER) || !line.endsWith('}')) return
    val fields = line.substring(OWNER.length, line.lastIndex).substringAfter(' ', "").trimStart()
    if (!fields.startsWith('u')) return
    val user = fields.substringBefore(' ').drop(1).toIntOrNull() ?: return
    val component = fields.substringAfter(' ', "").trimStart().substringBefore(' ')
    val pkg = component.substringBefore('/', "")
    if (user >= 0 && component.substringAfter('/', "").isNotEmpty() && TintReport.packageName.matches(pkg)) {
        append(user).append(' ').append(pkg)
    }
}

/** Reduce the stream as it arrives. No window titles, activity names or other dump data survive. */
internal fun focusRecords(lines: Sequence<String>): String = buildString {
    var display: Int? = null
    for (raw in lines) {
        if ("mFocusedApp=" !in raw && "Display:" !in raw) continue
        val line = raw.trimStart()
        if (line.startsWith("Display:")) {
            display = line.substringAfter("mDisplayId=", "").substringBefore(' ').toIntOrNull()
        } else if (line.startsWith("mFocusedApp=")) {
            append(display ?: -1).append(' ')
            appendOwner(line)
            appendLine()
            check(length <= 8192)
        }
    }
}

internal fun parseFocus(records: String?, user: Int, display: Int?): WindowFocus {
    if (records.isNullOrBlank()) return WindowFocus.Unavailable
    val rows = records.lineSequence().filter { it.isNotBlank() }.map { it.split(' ') }.toList()
    val row = if (display != null && rows.any { it[0] != "-1" }) {
        rows.singleOrNull { it[0].toIntOrNull() == display }
    } else rows.singleOrNull()
    if (row == null || row.size != 3 || row[1].toIntOrNull() != user) return WindowFocus.Changing
    return WindowFocus.App(row[2])
}

/** No polling. Recheck a possible exit or a window transition once, after a short settling period. */
internal suspend fun confirmedFocus(
    previous: String?, hasSession: Boolean, hint: WindowHint?,
    read: suspend () -> WindowFocus, isActivity: suspend (WindowHint) -> Boolean
): String? {
    val first = read()
    if (first == WindowFocus.Unavailable) {
        // Without a focus report accept declared activities, never arbitrary views.
        return hint?.takeIf { isActivity(it) }?.pkg
    }
    if (first is WindowFocus.App) {
        val leaving = hasSession && first.pkg != previous
        val early = first.pkg == previous && hint != null && first.pkg != hint.pkg
        if (!leaving && !early) return first.pkg
    }
    delay(160)
    return (read() as? WindowFocus.App)?.pkg
}
