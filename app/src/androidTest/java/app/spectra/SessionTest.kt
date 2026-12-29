package app.spectra

import android.os.Binder
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.spectra.domain.Problem
import app.spectra.system.ShizukuAccess
import app.spectra.system.ShizukuSession
import app.spectra.system.SystemAccess
import kotlinx.coroutines.runBlocking
import moe.shizuku.server.IShizukuService
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants
import java.lang.reflect.Proxy

@RunWith(AndroidJUnit4::class)
class SessionTest {
    // Local Android Binder with an intentionally missing grant. No privileged operations.
    private class Endpoint : Binder() {
        @Volatile var attached = true
        @Volatile var registrations = 0
        @Volatile var packageName: String? = null
        @Volatile var allowed = false
        init {
            val type = IShizukuService::class.java
            val local = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                when (method.name) {
                    "asBinder" -> this
                    "checkSelfPermission" -> { check(attached); allowed }
                    "getUid" -> 2000
                    "attachApplication" -> {
                        packageName = (args!![1] as Bundle).getString(ShizukuApiConstants.ATTACH_APPLICATION_PACKAGE_NAME)
                        registrations++
                        attached = true
                        null
                    }
                    else -> error("Unexpected call: ${method.name}")
                }
            }
            attachInterface(local as IShizukuService, ShizukuApiConstants.BINDER_DESCRIPTOR)
        }
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            // The SDK's initial handshake goes through Parcel rather than the local interface.
            if (code > LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(ShizukuApiConstants.BINDER_DESCRIPTOR)
            reply?.writeNoException()
            return true
        }
    }

    @Test fun replacementIsAcceptedWhileOldBinderIsAliveAndDetachedClientCanRegisterAgain() {
        assumeTrue(Shizuku.getBinder() == null)
        val first = Endpoint()
        val second = Endpoint()
        fun deliver(server: Endpoint) {
            ShizukuSession.offer(server)
            val limit = SystemClock.elapsedRealtime() + 5000
            while (Shizuku.getBinder() !== server && SystemClock.elapsedRealtime() < limit) SystemClock.sleep(25)
            assertSame(server, Shizuku.getBinder())
        }
        try {
            deliver(first)
            deliver(second)
            assertTrue(first.pingBinder())
            second.attached = false
            val denied = runBlocking { ShizukuAccess().probe() }
            assertEquals(Problem.PERMISSION, denied.problem)
            assertTrue(denied.canRequest)
            assertEquals(BuildConfig.APPLICATION_ID, second.packageName)
            assertEquals(1, second.registrations)
            second.allowed = true
            val wrongRoute = runBlocking { SystemAccess().probe() }
            assertEquals(Problem.WRONG_UID, wrongRoute.problem)
            assertEquals(2000, wrongRoute.uid)
            assertEquals(1, second.registrations)
            assertEquals(0, first.registrations)
        } finally {
            if (Shizuku.getBinder() === first || Shizuku.getBinder() === second)
                Shizuku.onBinderReceived(null, BuildConfig.APPLICATION_ID)
        }
    }
}
