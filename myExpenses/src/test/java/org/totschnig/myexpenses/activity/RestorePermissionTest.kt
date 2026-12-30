package org.totschnig.myexpenses.activity

import android.Manifest
import android.content.Context
import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.TestMyApplication
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.util.PermissionHelper
import org.totschnig.myexpenses.viewmodel.RestoreViewModel

@RunWith(AndroidJUnit4::class)
class RestorePermissionTest {

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val testApp: TestMyApplication
        get() = targetContext.applicationContext as TestMyApplication

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(testApp)
    }

    @Test
    fun calendarPermissionGrantedDuringRestoreCompletesFutureWithoutEnqueuingPlanner() {
        val controller = Robolectric.buildActivity(TestRestoreActivity::class.java).create()
        val activity = controller.get()
        val viewModel = ViewModelProvider(activity)[RestoreViewModel::class.java]
        val deferred = CompletableDeferred<Boolean>()
        viewModel.setPermissionRequestFutureForTest(deferred)

        Shadows.shadowOf(testApp).grantPermissions(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR
        )
        activity.onPermissionsGranted(
            PermissionHelper.PERMISSIONS_REQUEST_WRITE_CALENDAR,
            PermissionHelper.PermissionGroup.CALENDAR.androidPermissions
        )

        assertThat(deferred.isCompleted).isTrue()
        assertThat(runBlocking { deferred.await() }).isTrue()
        assertThat(viewModel.isWaitingForPermissionResult).isFalse()
        assertThat(activity.enqueuePlannerCalls).isEmpty()
        controller.destroy()
    }

    @Test
    fun partialNotificationGrantDuringRestoreDoesNotCompleteCalendarFutureOrEnqueuePlanner() {
        val controller = Robolectric.buildActivity(TestRestoreActivity::class.java).create()
        val activity = controller.get()
        val viewModel = ViewModelProvider(activity)[RestoreViewModel::class.java]
        val deferred = CompletableDeferred<Boolean>()
        viewModel.setPermissionRequestFutureForTest(deferred)

        Shadows.shadowOf(testApp).denyPermissions(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR
        )
        activity.onPermissionsGranted(
            PermissionHelper.PERMISSIONS_REQUEST_WRITE_CALENDAR,
            listOf(Manifest.permission.POST_NOTIFICATIONS)
        )

        assertThat(deferred.isCompleted).isFalse()
        assertThat(viewModel.isWaitingForPermissionResult).isTrue()
        assertThat(activity.enqueuePlannerCalls).isEmpty()

        activity.onPermissionsDenied(
            PermissionHelper.PERMISSIONS_REQUEST_WRITE_CALENDAR,
            PermissionHelper.PermissionGroup.CALENDAR.androidPermissions
        )

        assertThat(deferred.isCompleted).isTrue()
        assertThat(runBlocking { deferred.await() }).isFalse()
        assertThat(viewModel.isWaitingForPermissionResult).isFalse()
        assertThat(activity.enqueuePlannerCalls).isEmpty()
        controller.destroy()
    }

    @Test
    fun calendarPermissionGrantedOutsideRestoreStillEnqueuesPlanner() {
        val controller = Robolectric.buildActivity(TestRestoreActivity::class.java).create()
        val activity = controller.get()

        activity.onPermissionsGranted(
            PermissionHelper.PERMISSIONS_REQUEST_WRITE_CALENDAR,
            PermissionHelper.PermissionGroup.CALENDAR.androidPermissions
        )

        assertThat(activity.enqueuePlannerCalls).containsExactly(true)
        controller.destroy()
    }

    @Test
    fun preferenceActivitySkipsInitialPrefToShowWhenCalendarPermissionIsForRestore() {
        ActivityScenario.launch<PreferenceActivity>(
            PreferenceActivity.getIntent(targetContext)
        ).use { scenario ->
            scenario.onActivity { activity ->
                val viewModel = ViewModelProvider(activity)[RestoreViewModel::class.java]
                val deferred = CompletableDeferred<Boolean>()
                viewModel.setPermissionRequestFutureForTest(deferred)

                activity.onPermissionsGranted(
                    PermissionHelper.PERMISSIONS_REQUEST_WRITE_CALENDAR,
                    PermissionHelper.PermissionGroup.CALENDAR.androidPermissions
                )

                assertThat(deferred.isCompleted).isTrue()
                assertThat(runBlocking { deferred.await() }).isTrue()
                assertThat(activity.initialPrefToShow).isNull()

                activity.onPermissionsGranted(
                    PermissionHelper.PERMISSIONS_REQUEST_WRITE_CALENDAR,
                    PermissionHelper.PermissionGroup.CALENDAR.androidPermissions
                )

                assertThat(activity.initialPrefToShow)
                    .isEqualTo(activity.prefHandler.getKey(PrefKey.PLANNER_CALENDAR_ID))
            }
        }
    }

    class TestRestoreActivity : RestoreActivity() {
        val enqueuePlannerCalls = mutableListOf<Boolean>()

        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Translucent)
            super.onCreate(savedInstanceState)
        }

        override fun enqueuePlanner(forceImmediate: Boolean) {
            enqueuePlannerCalls.add(forceImmediate)
        }
    }
}
