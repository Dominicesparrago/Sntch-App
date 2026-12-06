package com.sntch.app.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sntch.app.ShotActivity
import com.sntch.app.data.ActivityLifecycleRepository
import com.sntch.app.data.AppPrefs
import com.sntch.app.data.ConnectionMonitor
import com.sntch.app.data.ConnectionSnapshot
import com.sntch.app.data.ControllerApi
import com.sntch.app.data.HardwareV2Repository
import com.sntch.app.data.LinkState
import com.sntch.app.data.SecretStore
import com.sntch.app.data.SntchDatabase
import com.sntch.app.data.StudentRepository
import com.sntch.app.data.WorkEntity
import com.sntch.app.design.SntchTheme
import com.sntch.app.ui.student.ActivityInstructionsScreen
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class StudentInstructionsConsentTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ShotActivity>()

    private lateinit var database: SntchDatabase
    private lateinit var studentVm: StudentVm

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("sntch-device", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        val prefs = AppPrefs(context, TestSecretStore())
        val api = ControllerApi { "http://127.0.0.1:1" }
        database = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val studentRepository = StudentRepository(context, api, database, prefs)
        val hardware = HardwareV2Repository(
            prefs = prefs,
            apiFor = { throw IllegalStateException("No hardware call is expected in this test.") },
            installationId = { "test-installation" },
            installationKey = { "test-installation-key" },
        )
        studentVm = StudentVm(
            repo = studentRepository,
            prefs = prefs,
            connection = ConnectionMonitor(
                probe = { ConnectionSnapshot() },
                initialStatus = ConnectionMonitor.Status(state = LinkState.Offline),
            ),
            lifecycle = ActivityLifecycleRepository(prefs, database, hardware),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun activityStartRequiresEphemeralRulesAcknowledgment() {
        renderWork(kind = "activity", key = "activity:7")
        var began: String? = null
        composeRule.setContent {
            SntchTheme {
                ActivityInstructionsScreen(
                    vm = studentVm,
                    itemKey = "activity:7",
                    onBack = {},
                    onBegin = { began = it },
                )
            }
        }

        composeRule.onNodeWithText("I have read and understand the rules.").assertIsDisplayed()
        composeRule.onNodeWithText("Start activity").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithText("I have read and understand the rules.").performClick()
        composeRule.onNodeWithText("Start activity").assertIsEnabled().performClick()
        assertEquals("activity:7", began)
    }

    @Test
    fun examStartRequiresEphemeralExamRulesConsent() {
        renderWork(kind = "exam", key = "exam:7")
        var began: String? = null
        composeRule.setContent {
            SntchTheme {
                ActivityInstructionsScreen(
                    vm = studentVm,
                    itemKey = "exam:7",
                    onBack = {},
                    onBegin = { began = it },
                )
            }
        }

        composeRule.onNodeWithText("I understand the exam rules.").assertIsDisplayed()
        composeRule.onNodeWithText("Start exam").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithText("I understand the exam rules.").performClick()
        composeRule.onNodeWithText("Start exam").assertIsEnabled().performClick()
        assertEquals("exam:7", began)
    }

    private fun renderWork(kind: String, key: String) {
        runBlocking {
            database.work().replace(
                listOf(
                    WorkEntity(
                        key = key,
                        remoteId = 7,
                        kind = kind,
                        title = "Consent test $kind",
                        instructions = "",
                        durationMin = 10,
                        passingPct = 0,
                        questionCount = 2,
                        status = "active",
                        submitted = false,
                    ),
                ),
            )
        }
    }

    private class TestSecretStore : SecretStore {
        private val values = mutableMapOf<String, String>()

        override fun get(name: String): String? = values[name]

        override fun put(name: String, secret: String) {
            values[name] = secret
        }

        override fun remove(name: String) {
            values.remove(name)
        }

        override fun getOrCreateHex(name: String, byteCount: Int): String =
            values.getOrPut(name) { "00".repeat(byteCount) }
    }
}
