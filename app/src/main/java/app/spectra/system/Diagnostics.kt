package app.spectra.system

import app.spectra.domain.*

enum class EventKind { CONNECTED, LOST, DEMO, OFFLINE, RECONNECT, REQUESTED, CONFIRMED, WRITE_FAILED, READ_FAILED,
    READ_RETRY, READ_RECOVERED, AUTOMATION, SESSION_RENEWED, SESSION_EXPIRED, SESSION_TIMEOUT }
data class DisplayEvent(val time: Long, val kind: EventKind, val value: Int? = null)

enum class LinkState { ONLINE, CHECKING, LIMITED, OFFLINE, FAILED, DEMO }
enum class Check { AVAILABLE, UNTESTED, UNAVAILABLE, INCONCLUSIVE, INCOMPATIBLE, FAILED, CHECKING }

val Connection.linkState: LinkState get() = when {
    busy -> LinkState.CHECKING
    problem in listOf(Problem.NO_SU,Problem.NO_COMPOSITOR,Problem.DENIED,Problem.MISMATCH) -> LinkState.FAILED
    problem == Problem.PERMISSION || problem == Problem.WRONG_UID -> LinkState.LIMITED
    local && problem == Problem.NONE -> LinkState.DEMO
    !online -> LinkState.OFFLINE
    read.value == null || !usable || colors.relative || write == Write.UNVERIFIED -> LinkState.LIMITED
    write == Write.REFUSED -> LinkState.FAILED
    else -> LinkState.ONLINE
}

data class Capabilities(val service: Check, val permission: Check, val read: Check,
                        val write: Check, val restore: Check, val automation: Check)

fun DisplayState.capabilities(accessibility: Boolean): Capabilities {
    val c = connection
    if (c.busy || inspecting) return Capabilities(Check.CHECKING,Check.CHECKING,Check.CHECKING,
        Check.CHECKING,Check.CHECKING,Check.CHECKING)
    val service = when {
        c.online || c.problem in listOf(Problem.PERMISSION,Problem.WRONG_UID) -> Check.AVAILABLE
        c.problem == Problem.NO_COMPOSITOR -> Check.INCOMPATIBLE
        c.linkState == LinkState.FAILED -> Check.FAILED
        else -> Check.UNAVAILABLE
    }
    val permission = when {
        c.online -> Check.AVAILABLE
        c.problem == Problem.WRONG_UID -> Check.INCOMPATIBLE
        else -> Check.UNAVAILABLE
    }
    val read = when {
        !c.online -> Check.UNAVAILABLE
        identified != null -> Check.AVAILABLE
        c.read.problem == Problem.FILTER -> Check.INCONCLUSIVE
        else -> Check.FAILED
    }
    fun evidence(last: Write) = when {
        last == Write.REFUSED || last == Write.UNVERIFIED -> Check.FAILED
        !c.online || !c.usable || read != Check.AVAILABLE -> Check.UNAVAILABLE
        last == Write.VERIFIED -> Check.AVAILABLE
        else -> Check.UNTESTED
    }
    val write = evidence(saturationWrite)
    val restore = if (previous == null) Check.UNAVAILABLE else evidence(previousRestore)
    val automation = when {
        !accessibility || !c.usable || read != Check.AVAILABLE -> Check.UNAVAILABLE
        else -> write
    }
    return Capabilities(service,permission,read,write,restore,automation)
}

fun Connection.availability(option: Access): Check {
    if (option == Access.DEMO) return Check.AVAILABLE
    if (busy) return Check.CHECKING
    val shizuku = method == Access.SYSTEM || method == Access.SHIZUKU
    return when (option) {
        Access.AUTO -> if (online) Check.AVAILABLE else Check.UNTESTED
        Access.ROOT -> when {
            method != Access.ROOT -> Check.UNTESTED
            online && uid == 0 -> Check.AVAILABLE
            else -> Check.UNAVAILABLE
        }
        Access.SYSTEM, Access.SHIZUKU -> when {
            problem in listOf(Problem.PERMISSION,Problem.NO_SERVICE,Problem.LOST,
                Problem.SESSION_EXPIRED,Problem.SESSION_TIMEOUT) -> Check.UNAVAILABLE
            !shizuku -> Check.UNTESTED
            option == Access.SYSTEM && uid != null && uid != 1000 -> Check.INCOMPATIBLE
            online -> Check.AVAILABLE
            else -> Check.UNTESTED
        }
        Access.DEMO -> Check.AVAILABLE
    }
}

internal fun oneUiVersion(property: String): String? {
    val number = property.trim().toIntOrNull()?.takeIf { it > 0 } ?: return null
    val major = number / 10000
    val patch = number % 100
    return if (major == 0) null else "$major.${number/100%100}" + if (patch == 0) "" else ".$patch"
}
