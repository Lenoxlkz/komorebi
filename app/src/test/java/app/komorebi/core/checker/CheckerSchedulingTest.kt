package app.komorebi.core.checker

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * §10.2 scheduling (issue #14): period encodes 6/12/24 h, wifi-only adds
 * UNMETERED + battery-not-low, and toggling re-schedules observably (UPDATE
 * policy keeps exactly one periodic job).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class CheckerSchedulingTest {

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    @Test
    fun periodicRequestEncodesIntervalAndConstraints() {
        val wifi = CheckerWorker.periodicRequest(6, wifiOnly = true)
        assertEquals(6 * 3_600_000L, wifi.workSpec.intervalDuration)
        assertEquals(NetworkType.UNMETERED, wifi.workSpec.constraints.requiredNetworkType)
        assertTrue(wifi.workSpec.constraints.requiresBatteryNotLow())

        val metered = CheckerWorker.periodicRequest(24, wifiOnly = false)
        assertEquals(24 * 3_600_000L, metered.workSpec.intervalDuration)
        assertEquals(NetworkType.CONNECTED, metered.workSpec.constraints.requiredNetworkType)
        assertFalse(metered.workSpec.constraints.requiresBatteryNotLow())
    }

    @Test
    fun periodIsCoercedToOneHourMinimum() {
        assertEquals(
            3_600_000L,
            CheckerWorker.periodicRequest(0, wifiOnly = false).workSpec.intervalDuration,
        )
    }

    @Test
    fun scheduleTogglesAreObservableInWorkManager() {
        val context = ApplicationProvider.getApplicationContext<Application>()

        CheckerWorker.schedule(context, 6, wifiOnly = true)
        val infos = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("checker_periodic")
            .get()
        assertEquals(1, infos.size)
        assertEquals(NetworkType.UNMETERED, infos[0].constraints.requiredNetworkType)
        assertTrue(infos[0].constraints.requiresBatteryNotLow())

        // §10.2 acceptance: toggling interval/wifi changes scheduling observably.
        CheckerWorker.schedule(context, 24, wifiOnly = false)
        val updated = WorkManager.getInstance(context)
            .getWorkInfosForUniqueWork("checker_periodic")
            .get()
        assertEquals(1, updated.size)
        assertEquals(NetworkType.CONNECTED, updated[0].constraints.requiredNetworkType)
        assertFalse(updated[0].constraints.requiresBatteryNotLow())
    }
}
