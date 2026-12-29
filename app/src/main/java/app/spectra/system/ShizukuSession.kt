package app.spectra.system

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.IBinder
import app.spectra.BuildConfig
import app.spectra.domain.Access
import app.spectra.domain.Problem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.shizuku.api.BinderContainer
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants
import rikka.shizuku.ShizukuProvider
import rikka.sui.Sui
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** A server can keep answering pingBinder after its client table has been replaced. */
internal data class SessionResult<T>(val server: T?, val connection: Connection)

internal fun <T : Any> openSession(
    systemOnly: Boolean, current: () -> T?, identify: (T) -> Connection, attach: (T) -> Unit
): SessionResult<T> {
    val method = if (systemOnly) Access.SYSTEM else Access.SHIZUKU
    fun unavailable(problem: Problem) = SessionResult<T>(null, Connection(method, problem = problem))
    // At most one registration per server. A new delivery can race either IPC.
    repeat(2) {
        val server = current() ?: return unavailable(Problem.NO_SERVICE)
        val result = try {
            try {
                identify(server)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalStateException) {
                // A missing client is different from a negative permission check.
                if (current() !== server) return@repeat
                attach(server)
                identify(server).copy(sessionRenewed = true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: SecurityException) {
            Connection(method, problem = Problem.DENIED)
        } catch (_: Exception) {
            Connection(method, problem = Problem.SESSION_EXPIRED)
        }
        if (current() === server) return SessionResult(server, result)
    }
    return unavailable(Problem.SESSION_EXPIRED)
}

// The provider library exposes no public replacement hook. Its sendBinder returns early
// while the previous handle still pings. Keep the two provider-only SDK calls isolated
// here, and exercise this boundary in SessionTest when updating the Shizuku dependency.
@SuppressLint("RestrictedApi")
private object ProviderBridge {
    @Suppress("DEPRECATION")
    fun incoming(extras: Bundle): IBinder? = runCatching {
        extras.classLoader = BinderContainer::class.java.classLoader
        extras.getParcelable<BinderContainer>("moe.shizuku.privileged.api.intent.extra.BINDER")?.binder
    }.getOrNull()

    fun replace(binder: IBinder) = Shizuku.onBinderReceived(binder, BuildConfig.APPLICATION_ID)
}

/** Keep the SDK provider's authority, permissions, Sui support and normal Binder lifecycle. */
class SpectraShizukuProvider : ShizukuProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        requireNotNull(context).enforceCallingOrSelfPermission(
            "android.permission.INTERACT_ACROSS_USERS_FULL", "Shizuku service delivery"
        )
        if (method != METHOD_SEND_BINDER || Sui.isSui()) return super.call(method, arg, extras)
        val binder = extras?.let(ProviderBridge::incoming) ?: return null
        ShizukuSession.offer(binder)
        return Bundle()
    }
}

internal object ShizukuSession {
    private val deliveries = Channel<IBinder>(Channel.CONFLATED)
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val handoff = ReentrantLock()

    fun offer(binder: IBinder) { deliveries.trySend(binder) }
    fun changed() { changes.trySend(Unit) }

    fun observe(scope: CoroutineScope, refresh: suspend () -> Unit) {
        scope.launch {
            for (incoming in deliveries) {
                val accepted = safely {
                    boundedIo {
                        if (!incoming.pingBinder() ||
                            incoming.interfaceDescriptor != ShizukuApiConstants.BINDER_DESCRIPTOR) return@boundedIo false
                        handoff.withLock {
                            if (incoming !== Shizuku.getBinder()) ProviderBridge.replace(incoming)
                        }
                        true
                    }
                }
                // Same-handle redelivery and a failed SDK attach may not produce an SDK callback.
                if (accepted == true) changed()
            }
        }
        scope.launch {
            for (event in changes) {
                delay(120)
                changes.tryReceive() // coalesce delivery, bindApplication and permission callbacks
                safely { refresh() }
            }
        }
    }

    // A reattached client receives permission replies here instead of on the SDK callback.
    // Neither callback data nor a successful attach is evidence of a grant. Probe the server.
    private val client by lazy {
        object : IShizukuApplication.Stub() {
            override fun bindApplication(data: Bundle?) = Unit
            override fun dispatchRequestPermissionResult(requestCode: Int, data: Bundle?) = changed()
            override fun showPermissionConfirmation(uid: Int, pid: Int, packageName: String?, requestCode: Int) = Unit
        }
    }

    fun reattach(server: IShizukuService) {
        server.attachApplication(client, Bundle().apply {
            putString(ShizukuApiConstants.ATTACH_APPLICATION_PACKAGE_NAME, BuildConfig.APPLICATION_ID)
            putInt(ShizukuApiConstants.ATTACH_APPLICATION_API_VERSION, ShizukuApiConstants.SERVER_VERSION)
        })
    }

    /** ShizukuBinderWrapper dispatches via the SDK's current service. Pin it for the transaction. */
    fun <T> withCurrent(server: IShizukuService, action: () -> T): T {
        // Never queue a display write behind a blocked handshake. Its caller may time out.
        check(handoff.tryLock())
        try {
            check(Shizuku.getBinder() === server.asBinder())
            return action()
        } finally { handoff.unlock() }
    }
}
