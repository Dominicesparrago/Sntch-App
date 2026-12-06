package com.sntch.app.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View.MeasureSpec
import com.sntch.app.ShotActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.sntch.app.data.AttendanceEntity
import com.sntch.app.data.AppPrefs
import com.sntch.app.data.ConnectionMonitor
import com.sntch.app.data.ConnectionSnapshot
import com.sntch.app.data.ControllerApi
import com.sntch.app.data.ActivityLifecycleRepository
import com.sntch.app.data.DeviceEntity
import com.sntch.app.data.EventEntity
import com.sntch.app.data.HardwareV2Repository
import com.sntch.app.data.ItemEntity
import com.sntch.app.data.LinkState
import com.sntch.app.data.LocalProfile
import com.sntch.app.data.ProfileDraft
import com.sntch.app.data.ProfileRepository
import com.sntch.app.data.QuestionEntity
import com.sntch.app.data.SecretStore
import com.sntch.app.data.SessionEntity
import com.sntch.app.data.SntchDatabase
import com.sntch.app.data.StudentEntity
import com.sntch.app.data.StudentSnapshot
import com.sntch.app.data.StudentRepository
import com.sntch.app.data.TeacherSnapshot
import com.sntch.app.data.SubmissionEntity
import com.sntch.app.data.TeacherRepository
import com.sntch.app.data.WorkEntity
import com.sntch.app.data.toEntity
import com.sntch.app.design.LocalReduceMotion
import com.sntch.app.design.LocalInlineDialogForScreenshot
import com.sntch.app.design.Sn
import com.sntch.app.design.SnIcons
import com.sntch.app.design.SntchTabBar
import com.sntch.app.design.SntchTheme
import com.sntch.app.design.TabItem
import com.sntch.app.ui.student.ActivityInstructionsScreen
import com.sntch.app.ui.student.JoinClassroomScreen
import com.sntch.app.ui.student.MyWorkScreen
import com.sntch.app.ui.student.QuestionScreen
import com.sntch.app.ui.student.ReceiptScreen
import com.sntch.app.ui.student.ResultsScreen
import com.sntch.app.ui.student.ReviewScreen
import com.sntch.app.ui.student.StudentClassroomScreen
import com.sntch.app.ui.student.StudentHomeScreen
import com.sntch.app.ui.student.StudentProfileScreen
import com.sntch.app.ui.LocalProfileScreenV2
import com.sntch.app.ui.student.SubmittedResultScreen
import com.sntch.app.ui.teacher.AddStudentScreen
import com.sntch.app.ui.teacher.AiAssistantScreen
import com.sntch.app.ui.teacher.AttendanceScreen
import com.sntch.app.ui.teacher.ClassroomScreen
import com.sntch.app.ui.teacher.CreateActivityScreen
import com.sntch.app.ui.teacher.CreateExamScreen
import com.sntch.app.ui.teacher.CreateSessionScreen
import com.sntch.app.ui.teacher.DeviceScreen
import com.sntch.app.ui.teacher.GradeScreen
import com.sntch.app.ui.teacher.ImportRosterScreen
import com.sntch.app.ui.teacher.ItemDetailScreen
import com.sntch.app.ui.teacher.LearningScreen
import com.sntch.app.ui.teacher.PreviewQuestionsScreen
import com.sntch.app.ui.teacher.QuestionEditorScreen
import com.sntch.app.ui.teacher.RecordsScreen
import com.sntch.app.ui.teacher.SessionsScreen
import com.sntch.app.ui.teacher.TeacherClassroomDetailsScreen
import com.sntch.app.ui.teacher.StudentProfileScreen
import com.sntch.app.ui.teacher.SubmissionsScreen
import com.sntch.app.ui.teacher.TeacherAccountScreen
import com.sntch.app.ui.teacher.TeacherHomeScreen
import com.sntch.app.ui.HardwareV2StudentScreen
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetSocketAddress

/**
 * Rasterises the real Compose screens to PNGs with Robolectric. No emulator:
 * the decor view is measured, laid out and drawn into a bitmap. See
 * tools/visual_test.sh and docs/TESTING.md.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w393dp-h852dp-xxhdpi")
class ScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ShotActivity>()

    @get:Rule
    val testName = TestName()

    private lateinit var server: HttpServer
    private lateinit var prefs: AppPrefs
    private lateinit var teacherDb: SntchDatabase
    private lateinit var studentDb: SntchDatabase
    private lateinit var teacherVm: TeacherVm
    private lateinit var studentVm: StudentVm
    private lateinit var hardwareV2: HardwareV2Repository
    private lateinit var profileRepository: ProfileRepository
    private lateinit var teacherLocalProfile: LocalProfile
    private lateinit var url: String
    private lateinit var fixtureConnectionStatus: ConnectionMonitor.Status

    private val outputDir = File("build/screenshots")

    /** `tab` renders the real floating navigation dock over the screen, as Root does. */
    private data class Screen(
        val name: String,
        val tab: String? = null,
        val ready: () -> Boolean = { true },
        val prepare: () -> Unit = {},
        val content: @androidx.compose.runtime.Composable () -> Unit,
    )

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val body = route(path).toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        url = "http://127.0.0.1:${server.address.port}"

        prefs = AppPrefs(context, ScreenshotSecretStore()).apply {
            controllerUrl = url
            paired = true
            introSeen = true
            role = "teacher"
            teacherToken = "teacher-token"
            teacherEmail = "ana.cruz@school.example"
            showCorrect = true
            studentToken = "student-token"
            studentNumber = "001"
            studentName = "Ana Cruz"
            studentId = 1
            studentSection = "9-A"
            studentSessionCode = ""
            v2TeacherToken = "screenshot-v2-teacher"
            v2HardwareId = ScreenshotV2Transport.HARDWARE_ID
        }

        teacherDb = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        studentDb = Room.inMemoryDatabaseBuilder(context, SntchDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        profileRepository = ProfileRepository(context, teacherDb.profiles())

        val api = ControllerApi { url }
        fixtureConnectionStatus = ConnectionMonitor.Status(
            state = LinkState.Connected,
            latencyMs = 18,
            controllerName = "SNTCH-SIM",
            firmware = "0.1.0-host-sim",
            ssid = "SNTCH-EXAM",
            storageUsed = 1612,
            storageTotal = 1_048_576,
            lastReachableMs = System.currentTimeMillis(),
        )
        val connection = ConnectionMonitor(
            probe = {
                ConnectionSnapshot(
                    controllerName = "SNTCH-SIM",
                    firmware = "v2",
                    ssid = "SNTCH-EXAM",
                )
            },
            initialStatus = fixtureConnectionStatus,
        )
        val teacherRepo = TeacherRepository(context, api, teacherDb, prefs)
        val studentRepo = StudentRepository(context, api, studentDb, prefs)
        hardwareV2 = HardwareV2Repository(
            prefs = prefs,
            apiFor = { ScreenshotV2Transport.create() },
            installationId = { "test-installation" },
            installationKey = { "test-installation-key" },
        )
        teacherVm = TeacherVm(
            teacherRepo,
            prefs,
            connection,
            api,
            ActivityLifecycleRepository(prefs, teacherDb, hardwareV2),
        )
        studentVm = StudentVm(
            studentRepo,
            prefs,
            connection,
            lifecycle = ActivityLifecycleRepository(prefs, studentDb, hardwareV2),
        )
        teacherVm.section = "9-A"

        runBlocking {
            // Seed the same snapshots used by the HTTP fixture directly into
            // test databases. Screenshot tests must not weaken or bypass the
            // production cleartext-host restriction to reach loopback.
            seedTeacherFixture()
            seedStudentFixture()
            teacherLocalProfile = profileRepository.saveProfile(
                ProfileDraft(
                    role = ProfileRepository.ROLE_TEACHER,
                    fullName = "Ana Cruz",
                    teacherId = "T-2048",
                    schoolEmail = "ana.cruz@school.example",
                    school = "San Isidro National High School",
                    department = "Science",
                ),
                credential = "screenshot-only-passcode".toCharArray(),
                profileId = "screenshot-teacher-profile",
            )

            teacherDb.attendance().upsert(
                listOf(
                    AttendanceEntity(
                        key = "${todayIso()}|9-A|1",
                        date = todayIso(),
                        section = "9-A",
                        studentId = 1,
                        status = "present",
                        pendingSync = false,
                    ),
                    AttendanceEntity(
                        key = "${todayIso()}|9-A|2",
                        date = todayIso(),
                        section = "9-A",
                        studentId = 2,
                        status = "late",
                        pendingSync = true,
                    ),
                ),
            )

            studentDb.submissions().upsert(
                SubmissionEntity(
                    key = RECEIPT,
                    remoteId = 0,
                    refType = "exam",
                    refId = 1,
                    sessionId = 0,
                    studentId = 1,
                    studentName = "Ana Cruz",
                    title = "Photosynthesis check",
                    status = "pending",
                    score = 0,
                    total = 0,
                    percent = 0,
                    passed = false,
                    timeout = false,
                    submittedMs = System.currentTimeMillis() - 90_000,
                    reviewed = false,
                    answersJson = """{"1":0,"2":"oxygen"}""",
                    pendingSync = true,
                ),
            )
        }

    }

    @Test
    fun studentV2JoinCanOpenAndCloseTheCameraScanner() {
        composeRule.setContent {
            SntchTheme {
                HardwareV2StudentScreen(
                    repo = hardwareV2,
                    localProfileId = "student-001",
                    onBack = {},
                )
            }
        }
        composeRule.onNodeWithText("Scan SESSION QR").performClick()
        composeRule.onNodeWithText("Scan SESSION QR").assertIsDisplayed()
        composeRule.onNodeWithText("Allow camera").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Join by invitation").assertIsDisplayed()
    }

    @Test
    fun examInstructionsRequireEphemeralConsentBeforeStarting() {
        runBlocking { seedStudentWorkFixture() }
        var beganItem: String? = null

        composeRule.setContent {
            SntchTheme {
                ActivityInstructionsScreen(
                    vm = studentVm,
                    itemKey = "exam:1",
                    onBack = {},
                    onBegin = { beganItem = it },
                )
            }
        }

        composeRule.onNodeWithText("Photosynthesis check").assertIsDisplayed()
        composeRule.onNodeWithText("I understand the exam rules.").assertIsDisplayed()
        composeRule.onNodeWithText("Start exam").assertIsNotEnabled()

        composeRule.onNodeWithText("I understand the exam rules.").performClick()
        composeRule.onNodeWithText("Start exam").assertIsEnabled().performClick()
        org.junit.Assert.assertEquals("exam:1", beganItem)
    }

    @Test
    fun switchesEditorAcrossAllElevenQuestionTypes() {
        composeRule.setContent {
            SntchTheme {
                CompositionLocalProvider(LocalInlineDialogForScreenshot provides true) {
                    CreateActivityScreen(teacherVm, {}, {})
                }
            }
        }
        composeRule.onNodeWithText("Add question").performClick()

        val editorStates = listOf(
            "True or false" to "False",
            "Identification" to "Accepted answers",
            "Enumeration" to "Accepted items",
            "Essay" to "Grading guide",
            "Fill in the blanks" to "Accepted answer per blank",
            "Matching" to "Matching pairs",
            "Ordering" to "Correct order",
            "Image-based" to "Attach one accessible image above.",
            "4 Pics One Word" to "Picture descriptions",
            "Questionnaire" to "Scale labels",
        )
        editorStates.forEach { (type, field) ->
            composeRule.onNodeWithText(type).performScrollTo().performClick()
            composeRule.onNodeWithText(field, substring = true).performScrollTo().assertIsDisplayed()
            composeRule.waitForIdle()
        }
    }

    private fun captureQuestionEditorStates() {
        val editorStates = listOf(
            Triple("True or false", "False", "native-only-q-tf"),
            Triple("Identification", "Accepted answers", "native-only-q-ident"),
            Triple("Enumeration", "Accepted items", "native-only-q-enum"),
            Triple("Essay", "Grading guide", "native-only-q-essay"),
            Triple("Fill in the blanks", "Accepted answer per blank", "native-only-q-fill"),
            Triple("Matching", "Matching pairs", "native-only-q-match"),
            Triple("Ordering", "Correct order", "native-only-q-order"),
            Triple("Image-based", "Attach one accessible image above.", "native-only-q-img"),
            Triple("4 Pics One Word", "Picture descriptions", "native-only-q-4pics"),
            Triple("Questionnaire", "Scale labels", "native-only-q-questionnaire"),
        )
        composeRule.onNodeWithText("Add question").performClick()
        composeRule.waitForIdle()
        capture("native-only-q-mc")
        editorStates.forEach { (type, field, captureName) ->
            composeRule.onNodeWithText(type).performScrollTo().performClick()
            composeRule.onNodeWithText(field, substring = true).performScrollTo().assertIsDisplayed()
            composeRule.waitForIdle()
            capture(captureName)
        }
    }

    @Test
    fun registrationFitsNarrowViewportWithLargeFontScaleAndExposesStepSemantics() {
        outputDir.mkdirs()
        val displayDensity = composeRule.activity.resources.displayMetrics.density
        composeRule.setContent {
            SntchTheme {
                CompositionLocalProvider(
                    LocalReduceMotion provides true,
                    LocalDensity provides Density(displayDensity, fontScale = 1.3f),
                ) {
                    Box(Modifier.width(320.dp).height(640.dp)) {
                        RegistrationWizardScreen(
                            studentMode = true,
                            draft = ProfileRegistrationDraft(
                                fullName = "Ana Cruz",
                                studentNumber = "001",
                                schoolEmail = "ana@school.example",
                                school = "North School",
                                program = "STEM",
                                yearLevel = "Grade 9",
                                section = "9-A",
                            ),
                            onDraftChange = {},
                            error = null,
                            busy = false,
                            onCreate = {},
                            onBack = {},
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText("Full name").assertIsDisplayed()
        composeRule.onNodeWithText("Continue").assertIsDisplayed()
        composeRule.onNodeWithText("Step 1 of 4 · Personal details").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Registration step 1 of four: Personal details",
        ).assertIsDisplayed()
        composeRule.waitForIdle()
        capture("responsive-registration-narrow-large-font")
    }

    @After
    fun tearDown() {
        server.stop(0)
        teacherDb.close()
        studentDb.close()
    }

    private suspend fun seedTeacherFixture() {
        val now = System.currentTimeMillis()
        val snapshotJson = JSONObject(resource("teacher_state.json"))
        snapshotJson.getJSONArray("sessions").getJSONObject(0).put("title", "Grade 9 Science")
        snapshotJson.getJSONArray("exams").getJSONObject(0).put("questionCount", 1)
        val snapshot = TeacherSnapshot.parse(
            snapshotJson,
            latencyMs = fixtureConnectionStatus.latencyMs,
            nowMs = now,
        )
        teacherDb.students().replace(
            snapshot.students.map { StudentEntity(it.id, it.number, it.name, it.section, it.email) },
        )
        teacherDb.items().replace(snapshot.activities.map { it.toEntity() })
        snapshot.activities.forEach { item ->
            teacherDb.items().upsertQuestions(
                item.questions.mapIndexed { index, question -> question.toEntity(item.key, index) },
            )
        }
        teacherDb.sessions().replace(
            snapshot.sessions.map { session ->
                SessionEntity(
                    id = session.id,
                    code = session.code,
                    refType = session.refType,
                    refId = session.refId,
                    title = session.title,
                    target = session.target,
                    state = session.state,
                    expiresInSec = session.expiresInSec,
                    createdMs = session.createdMs,
                    startedMs = session.startedMs,
                    endedMs = session.endedMs,
                    joined = session.joined.joinToString(","),
                    itemStatus = session.itemStatus,
                )
            },
        )
        teacherDb.events().replace(
            snapshot.events.map { EventEntity(atMs = it.atMs, text = it.text, tone = it.tone) },
        )
        snapshot.device?.let { device ->
            teacherDb.device().upsert(
                DeviceEntity(
                    firmware = device.firmware,
                    name = device.name,
                    ip = device.ip,
                    ssid = device.ssid,
                    uptimeMs = device.uptimeMs,
                    students = device.students,
                    openSessions = device.openSessions,
                    storageUsed = device.storageUsed,
                    storageTotal = device.storageTotal,
                    freeHeap = device.freeHeap,
                    storageError = device.storageError,
                    latencyMs = device.latencyMs,
                    lastSyncMs = device.lastSyncMs,
                ),
            )
        }
    }

    private suspend fun seedStudentFixture() {
        val snapshotJson = JSONObject(studentState())
            .put("session", JSONObject.NULL)
            .put("availableWork", org.json.JSONArray())
            .put("mySubmissions", org.json.JSONArray())
        val snapshot = StudentSnapshot.parse(snapshotJson)
        studentDb.work().replace(
            snapshot.availableWork.map { work ->
                WorkEntity(
                    key = work.key,
                    remoteId = work.id,
                    kind = work.kind,
                    title = work.title,
                    instructions = work.instructions,
                    durationMin = work.durationMin,
                    passingPct = work.passingPct,
                    questionCount = work.questionCount,
                    status = work.status,
                    submitted = work.submitted,
                )
            } + WorkEntity(
                key = "activity:7",
                remoteId = 7,
                kind = "activity",
                title = "Photosynthesis worksheet",
                instructions = "Write a short response.",
                durationMin = 0,
                passingPct = 0,
                questionCount = 0,
                status = "active",
                submitted = false,
            ),
        )
    }

    private suspend fun seedStudentWorkFixture() {
        val snapshotJson = JSONObject(studentState())
            .put("session", JSONObject.NULL)
            .put("mySubmissions", org.json.JSONArray())
        val snapshot = StudentSnapshot.parse(snapshotJson)
        studentDb.work().replace(
            snapshot.availableWork.map { work ->
                WorkEntity(
                    key = work.key,
                    remoteId = work.id,
                    kind = work.kind,
                    title = work.title,
                    instructions = work.instructions,
                    durationMin = work.durationMin,
                    passingPct = work.passingPct,
                    questionCount = work.questionCount,
                    status = work.status,
                    submitted = work.submitted,
                )
            },
        )
    }

    private suspend fun seedStudentClassroomFixture() {
        prefs.studentSessionCode = "SNT-254H"
        val snapshot = TeacherSnapshot.parse(
            JSONObject(resource("teacher_state.json")),
            latencyMs = fixtureConnectionStatus.latencyMs,
            nowMs = System.currentTimeMillis(),
        )
        studentDb.sessions().replace(
            snapshot.sessions.map { session ->
                SessionEntity(
                    id = session.id,
                    code = session.code,
                    refType = session.refType,
                    refId = session.refId,
                    title = session.title,
                    target = session.target,
                    state = session.state,
                    expiresInSec = session.expiresInSec,
                    createdMs = session.createdMs,
                    startedMs = session.startedMs,
                    endedMs = session.endedMs,
                    joined = session.joined.joinToString(","),
                    itemStatus = session.itemStatus,
                )
            },
        )
        seedStudentWorkFixture()
    }

    @Test
    fun rendersEveryScreen() {
        outputDir.deleteRecursively()
        outputDir.mkdirs()

        val screens = screens()
        val index = mutableIntStateOf(0)

        composeRule.setContent {
            SntchTheme {
                CompositionLocalProvider(
                    LocalReduceMotion provides true,
                    // Dialog overlays render in this activity's tree so the
                    // PNG includes both the underlying screen and the scrim.
                    LocalInlineDialogForScreenshot provides true,
                ) {
                    Box(Modifier.fillMaxSize().background(Sn.Bg)) {
                        val screen = screens[index.intValue]
                        key(index.intValue) { screen.content() }
                        val tabs = when (screen.tab?.first()) {
                            't' -> TeacherTabs
                            's' -> StudentTabs
                            else -> null
                        }
                        if (screen.tab != null && tabs != null) {
                            SntchTabBar(
                                items = tabs,
                                currentRoute = screen.tab,
                                onSelect = {},
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }
        }

        screens.forEachIndexed { position, screen ->
            index.intValue = position
            composeRule.waitForIdle()
            screen.prepare()
            settle(screen.ready)
            when (screen.name) {
                "preview-admin-restart-confirmation" ->
                    composeRule.onNodeWithText("Restart this controller?").assertIsDisplayed()
                "preview-admin-shutdown-confirmation" ->
                    composeRule.onNodeWithText("Stop controller services?").assertIsDisplayed()
            }
            capture(screen.name)
        }
        index.intValue = screens.indexOfFirst { it.name == "native-only-18-activity-editor" }
        composeRule.waitForIdle()
        captureQuestionEditorStates()
    }

    // ---------------------------------------------------------------- screens

    private fun screens(): List<Screen> {
        val status = fixtureConnectionStatus
        return listOf(
            Screen("01-splash") { SplashScreen {} },
            Screen("02-intro") { IntroScreen({}, {}) },
            Screen("03-access") { AccessScreen({}, {}, onBack = {}) },
            Screen("39-admin-login") {
                BuiltInAdminLoginScreen(
                    busy = false,
                    error = null,
                    onAuthenticate = { _, password -> password.fill('\u0000') },
                    onBack = {},
                )
            },
            Screen("03a-teacher-profile-login") {
                LocalProfileLoginScreen(
                    roleName = "Teacher", identityLabel = "Teacher ID", identity = "", passcode = "",
                    error = null, busy = false, onIdentityChange = {}, onPasscodeChange = {},
                    onSignIn = {}, onRegister = {}, onControllerSignIn = {}, onBack = {},
                )
            },
            Screen("03b-student-profile-login") {
                LocalProfileLoginScreen(
                    roleName = "Student", identityLabel = "School ID", identity = "", passcode = "",
                    error = "The ID or passcode does not match a saved profile.", busy = false,
                    onIdentityChange = {}, onPasscodeChange = {}, onSignIn = {}, onRegister = {},
                    onControllerSignIn = {}, onBack = {},
                )
            },
            Screen("ref-login-empty") {
                LocalProfileLoginScreen(
                    roleName = "Student", identityLabel = "School ID", identity = "", passcode = "",
                    error = null, busy = false, onIdentityChange = {}, onPasscodeChange = {},
                    onSignIn = {}, onRegister = {}, onControllerSignIn = {}, onBack = {},
                )
            },
            Screen("04-teacher-login") {
                TeacherLoginScreen(
                    email = "ana.cruz@school.example",
                    passcode = "",
                    onEmailChange = {},
                    onPasscodeChange = {},
                    error = null,
                    busy = false,
                    controllerUrl = url,
                    onSignIn = {},
                    onRegister = {},
                    onHelp = {},
                    onPair = {},
                    onBack = {},
                )
            },
            Screen("05-student-login") {
                StudentLoginScreen(
                    number = "001",
                     code = "SNTVDU82",
                    onNumberChange = {},
                    onCodeChange = {},
                    error = null,
                    busy = false,
                    online = true,
                    cachedSignInAvailable = true,
                    onSignIn = {},
                    onRegister = {},
                    onHelp = {},
                    onBack = {},
                )
            },
            Screen("06-student-login-offline") {
                StudentLoginScreen(
                    number = "001",
                     code = "SNTVDU82",
                    onNumberChange = {},
                    onCodeChange = {},
                    error = null,
                    busy = false,
                    online = false,
                    cachedSignInAvailable = true,
                    onSignIn = {},
                    onRegister = {},
                    onHelp = {},
                    onBack = {},
                )
            },
            Screen("07-register") {
                RegisterScreen(
                    studentMode = true,
                    onModeChange = {},
                    fullName = "",
                    onFullNameChange = {},
                    identity = "",
                    onIdentityChange = {},
                    error = null,
                    busy = false,
                    onCreate = {},
                    onBack = {},
                )
            },
            Screen("07a-registration-wizard") {
                RegistrationWizardScreen(
                    studentMode = true,
                    draft = ProfileRegistrationDraft(),
                    onDraftChange = {},
                    error = null,
                    busy = false,
                    onCreate = {},
                    onBack = {},
                )
            },
            Screen("07b-registration-academic") {
                RegistrationWizardScreen(
                    studentMode = true,
                    draft = demoDraft,
                    onDraftChange = {},
                    error = null,
                    busy = false,
                    onCreate = {},
                    onBack = {},
                    initialStep = 1,
                )
            },
            Screen("07c-registration-account") {
                RegistrationWizardScreen(
                    studentMode = true,
                    draft = demoDraft,
                    onDraftChange = {},
                    error = null,
                    busy = false,
                    onCreate = {},
                    onBack = {},
                    initialStep = 2,
                )
            },
            Screen("07d-registration-review") {
                RegistrationWizardScreen(
                    studentMode = true,
                    draft = demoDraft,
                    onDraftChange = {},
                    error = null,
                    busy = false,
                    onCreate = {},
                    onBack = {},
                    initialStep = 3,
                )
            },
            Screen("ref-teacher-register") {
                RegistrationWizardScreen(
                    studentMode = false,
                    draft = demoDraft.copy(studentNumber = ""),
                    onDraftChange = {},
                    error = null,
                    busy = false,
                    onCreate = {},
                    onBack = {},
                    initialStep = 1,
                )
            },
            Screen(
                name = "ref-terms",
                prepare = {
                    composeRule.onNodeWithText("terms status").performClick()
                    composeRule.waitForIdle()
                },
            ) {
                RegistrationWizardScreen(
                    studentMode = true,
                    draft = demoDraft,
                    onDraftChange = {},
                    error = null,
                    busy = false,
                    onCreate = {},
                    onBack = {},
                    initialStep = 3,
                )
            },
            Screen("08-account-help") { AccountHelpScreen {} },
            Screen("09-pairing") {
                PairingScreen(
                    controllerUrl = url,
                    status = status,
                    paired = true,
                    busy = false,
                    error = null,
                    onPair = {},
                    onContinue = {},
                    onBack = {},
                )
            },
            Screen("10-offline-banner") { OfflineBanner() },

            // Teacher
            Screen("11-teacher-home", tab = "thome") {
                TeacherHomeScreen(
                    vm = teacherVm,
                    controllerUrl = url,
                    onAttendance = {},
                    onLearning = {},
                    onSessions = {},
                    onSubmissions = {},
                    onAccount = {},
                    onHardware = {},
                    onClassroom = {},
                    onCreateActivity = {},
                    onNotifications = {},
                    onAiAssistant = {},
                )
            },
            Screen("native-only-12-classroom-roster") {
                ClassroomScreen(teacherVm, {}, {}, {})
            },
            Screen(
                name = "12-classroom",
                ready = {
                    composeRule.onAllNodesWithText("Show SESSION QR").fetchSemanticsNodes().isNotEmpty()
                },
            ) {
                TeacherClassroomDetailsScreen(
                    repo = hardwareV2,
                    localProfileId = "screenshot-teacher-profile",
                    classroomId = ScreenshotV2Transport.CLASSROOM_ID,
                    onBack = {},
                    onManageRoster = {},
                    onHardware = {},
                )
            },
            Screen("13-student-profile") {
                StudentProfileScreen(teacherVm, 1) {}
            },
            Screen("14-import-roster") { ImportRosterScreen(teacherVm) {} },
            Screen("15-add-student") { AddStudentScreen(teacherVm) {} },
            Screen("16-attendance") { AttendanceScreen(teacherVm) {} },
            Screen(
                name = "17-learning",
                tab = "tlearning",
                prepare = {
                    runBlocking {
                        teacherDb.items().all().firstOrNull { it.key == "exam:1" }?.let { item ->
                            teacherDb.items().upsert(listOf(item.copy(target = "Grade 9 Science")))
                        }
                    }
                    teacherVm.section = "Grade 9 Science"
                },
            ) {
                LearningScreen(teacherVm, {}, {}, {})
            },
            Screen(
                name = "18-create-activity",
                ready = {
                    composeRule.onAllNodesWithText("New activity")
                        .fetchSemanticsNodes().isNotEmpty()
                },
                prepare = {
                    composeRule.onNodeWithText("New activity").performClick()
                    composeRule.waitForIdle()
                },
            ) {
                LearningScreen(
                    vm = teacherVm,
                    onItem = {},
                    onCreateActivity = {},
                    onCreateExam = {},
                    onCreateActivityWithTitle = {},
                )
            },
            Screen(
                name = "native-only-18-activity-editor",
                prepare = {
                    teacherVm.section = "9-A"
                    runBlocking {
                        teacherDb.items().all().firstOrNull { it.key == "exam:1" }?.let { item ->
                            teacherDb.items().upsert(listOf(item.copy(target = "9-A")))
                        }
                    }
                },
            ) {
                CreateActivityScreen(teacherVm, {}, {})
            },
            Screen("19-create-exam") {
                CreateExamScreen(teacherVm, {}, {})
            },
            Screen("native-only-20-item-detail") {
                ItemDetailScreen(teacherVm, "exam:1", {}, {}, {}, {}, {})
            },
            Screen("native-only-21-question-list") {
                QuestionEditorScreen(teacherVm, "exam:1", {}, {})
            },
            Screen("22-question-preview") {
                PreviewQuestionsScreen(teacherVm, "exam:1") {}
            },
            Screen("native-only-23-submissions") {
                SubmissionsScreen(teacherVm, "exam:1", {}, {}, {})
            },
            Screen(
                name = "24-grade",
                ready = {
                    composeRule.onAllNodesWithText("Fetching the answer sheet…")
                        .fetchSemanticsNodes().isEmpty()
                },
            ) {
                GradeScreen(teacherVm, 1) {}
            },
            Screen(
                name = "25-sessions",
                tab = "tsessions",
                ready = {
                    composeRule.onAllNodesWithText("Grade 9 Science")
                        .fetchSemanticsNodes().isNotEmpty()
                },
            ) {
                SessionsScreen(
                    repo = hardwareV2,
                    onClassroom = {},
                    onHardware = {},
                    onLiveSessions = {},
                )
            },
            Screen("26-create-session") {
                CreateSessionScreen(teacherVm, {}, {}, {})
            },
            Screen("27-records", tab = "trecords") { RecordsScreen(teacherVm) },
            Screen("28-device") {
                DeviceScreen(teacherVm, url, {}, {})
            },
            Screen("29-teacher-account", tab = "taccount") {
                TeacherAccountScreen(teacherVm, url, {}, {}, {})
            },
            Screen("29-teacher-local-profile") {
                LocalProfileScreenV2(
                    profile = teacherLocalProfile,
                    repository = profileRepository,
                    onChanged = { teacherLocalProfile = it },
                    onSignOut = {},
                )
            },

            // Student
            Screen("30-student-home", tab = "shome") {
                StudentHomeScreen(
                    vm = studentVm,
                    controllerUrl = url,
                    onWorkItem = {},
                    onResults = {},
                    onProfile = {},
                    onJoin = {},
                    onScan = {},
                    onActivities = {},
                    onReceipt = {},
                    onNotifications = {},
                )
            },
            Screen(
                name = "31-my-work",
                tab = "swork",
                ready = {
                    composeRule.onAllNodesWithText("Scan ACTIVITY QR")
                        .fetchSemanticsNodes().isNotEmpty() &&
                        composeRule.onAllNodesWithText("Photosynthesis worksheet")
                            .fetchSemanticsNodes().isNotEmpty()
                },
                prepare = { runBlocking { seedStudentWorkFixture() } },
            ) {
                MyWorkScreen(studentVm, {}, {})
            },
            Screen(
                name = "32-question",
                ready = {
                    composeRule.onAllNodesWithText("What do chloroplasts capture?")
                        .fetchSemanticsNodes().isNotEmpty()
                },
            ) {
                QuestionScreen(studentVm, "exam:1", {}, {})
            },
            Screen(
                name = "33-review",
                ready = {
                    composeRule.onAllNodesWithText("Review answers").fetchSemanticsNodes().isNotEmpty()
                },
            ) {
                ReviewScreen(studentVm, "exam:1", {}, {}, {})
            },
            Screen("34-receipt") {
                ReceiptScreen(studentVm, RECEIPT, {})
            },
            Screen(
                name = "35-results",
                tab = "sresults",
                prepare = { runBlocking { studentDb.submissions().delete(RECEIPT) } },
            ) {
                ResultsScreen(studentVm) {}
            },
            Screen("36-student-profile", tab = "sprofile") {
                StudentProfileScreen(
                    studentVm,
                    url,
                    {},
                    localProfile = demoLocalProfile,
                    onChangePasscode = {},
                )
            },
            Screen("37-student-result") { SubmittedResultScreen(studentVm, "remote:1", {}) },
            Screen("41-student-join", tab = "sjoin") {
                JoinClassroomScreen(studentVm, onJoined = {})
            },
            Screen(
                name = "native-only-42-student-instructions",
                prepare = { runBlocking { seedStudentWorkFixture() } },
            ) {
                ActivityInstructionsScreen(studentVm, "activity:7", {}, {})
            },
            Screen(
                name = "native-only-47-student-classroom",
                prepare = { runBlocking { seedStudentClassroomFixture() } },
            ) {
                StudentClassroomScreen(studentVm, {}, {}, {})
            },
            Screen("44-notifications") {
                NotificationCenterScreen(
                    notifications = emptyList(),
                    unread = 0,
                    onBack = {},
                    onOpen = {},
                    onMarkAllRead = {},
                )
            },
            Screen("45-notifications-empty") {
                NotificationCenterScreen(
                    notifications = emptyList(),
                    unread = 0,
                    onBack = {},
                    onOpen = {},
                    onMarkAllRead = {},
                )
            },
            Screen("46-ai-assistant") { AiAssistantScreen(teacherVm, {}, {}) },
            Screen("38-controller-trust") { ControllerTrustSetupScreen({ _, _ -> }, {}) },
            Screen("39-hardware-admin-login") { HardwareAdminLoginScreen(false, null, {}, {}) },
            hardwareAdminScreen("preview-admin-overview"),
            hardwareAdminScreen(
                "preview-admin-devices",
                prepare = { composeRule.onNodeWithText("Devices").performClick() },
            ),
            hardwareAdminScreen(
                "preview-admin-diagnostics",
                prepare = { composeRule.onNodeWithText("Diagnostics").performClick() },
            ),
            hardwareAdminScreen(
                "preview-admin-settings",
                prepare = { composeRule.onNodeWithText("Settings").performClick() },
            ),
            hardwareAdminScreen(
                "preview-admin-technical-logs",
                prepare = {
                    composeRule.onNodeWithText("Diagnostics").performClick()
                    composeRule.waitForIdle()
                    composeRule.onNodeWithText("View technical logs").performClick()
                },
            ),
            hardwareAdminScreen(
                "preview-admin-restart-confirmation",
                prepare = {
                    composeRule.onNodeWithText("Devices").performClick()
                    composeRule.waitForIdle()
                    composeRule.onNodeWithText("Restart device").performClick()
                },
            ),
            hardwareAdminScreen(
                "preview-admin-shutdown-confirmation",
                prepare = {
                    composeRule.onNodeWithText("Devices").performClick()
                    composeRule.waitForIdle()
                    composeRule.onNodeWithText("Safe software shutdown").performClick()
                },
            ),
            hardwareAdminScreen(
                "preview-admin-disconnected",
                connected = false,
            ),
            hardwareAdminScreen(
                "preview-admin-loading",
                connected = false,
                loading = true,
            ),
            hardwareAdminScreen(
                "preview-admin-error",
                error = "Could not read authenticated device status.",
            ),
        )
    }

    private fun hardwareAdminScreen(
        name: String,
        prepare: () -> Unit = {},
        connected: Boolean = true,
        loading: Boolean = false,
        error: String? = null,
    ) = Screen(name = name, prepare = prepare) {
        // Screenshot-only fixture; no controller or physical hardware access.
        // Values are limited to fields in the authenticated admin-state contract.
        HardwareAdminDashboardScreen(
            state = if (connected) {
                HardwareAdminState(
                    hardwareId = "SNTCH-SIM",
                    protocol = 2,
                    storageHealthy = true,
                    associationCount = 2,
                    freeHeapBytes = 200_000,
                    storageUsedBytes = 1612,
                    storageTotalBytes = 1_048_576,
                    resetReason = 1,
                )
            } else {
                null
            },
            events = listOf(HardwareAdminEvent("ready", 25, 200)),
            loading = loading,
            busy = false,
            error = error,
            notice = null,
            onRefresh = {},
            onConnectDevice = {},
            onControlTarget = {},
            onRestart = {},
            onShutdown = {},
            onSignOut = {},
        )
    }

    // --------------------------------------------------------------- plumbing

    private fun settle(ready: () -> Boolean) {
        composeRule.waitForIdle()
        val deadline = System.currentTimeMillis() + 6_000
        while (System.currentTimeMillis() < deadline) {
            val done = runCatching { ready() }.getOrDefault(false)
            if (done) break
            Thread.sleep(40)
            composeRule.waitForIdle()
        }
        repeat(3) { composeRule.waitForIdle() }
        Thread.sleep(40)
        composeRule.waitForIdle()
    }

    private fun capture(name: String) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val activity = composeRule.activity
            val metrics = activity.resources.displayMetrics
            val width = metrics.widthPixels
            val height = metrics.heightPixels
            val root = activity.window.decorView
            val content = activity.window.decorView.findViewById<android.view.ViewGroup>(android.R.id.content)
            println(
                "SHOT $name metrics=${width}x$height decor=${root.width}x${root.height} " +
                    "content=${content?.width}x${content?.height} child=${content?.childCount} " +
                    "class=${content?.getChildAt(0)?.javaClass?.name}",
            )
            root.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
            root.layout(0, 0, width, height)
            println("SHOT $name hardware=${root.isHardwareAccelerated}")
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            File(outputDir, "$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    private fun route(path: String): String = when {
        path == "/api/health" -> resource("health.json")
        path == "/api/teacher/state" -> resource("teacher_state.json")
        path == "/api/student/state" -> studentState()
        path == "/api/teacher/submissions/1" -> resource("teacher_submission.json")
        path == "/api/student/submissions/1" -> resource("student_submission.json")
        path.startsWith("/api/student/exams/") && path.endsWith("/start") -> resource("exam_start.json")
        else -> """{"ok":true}"""
    }

    /** The captured snapshot has one submitted exam; add open work for the UI shots. */
    private fun studentState(): String {
        val json = JSONObject(resource("student_state.json"))
        val work = json.getJSONArray("availableWork")
        work.getJSONObject(0).put("submitted", false)
        work.put(
            JSONObject()
                .put("id", 7)
                .put("kind", "activity")
                .put("title", "Photosynthesis worksheet")
                .put(
                    "instructions",
                    "Explain how a plant converts light energy into chemical energy. Use the terms chloroplast, glucose and oxygen.",
                )
                .put("durationMin", 0)
                .put("passingPct", 0)
                .put("questionCount", 0)
                .put("status", "active")
                .put("submitted", false),
        )
        return json.toString()
    }

    private val demoLocalProfile = com.sntch.app.data.LocalProfile(
        profileId = "demo-profile",
        role = "student",
        academicId = "001",
        fullName = "Ana Cruz",
        schoolEmail = "ana.cruz@school.example",
        school = "San Isidro National High School",
        department = "",
        program = "STEM",
        yearLevel = "Grade 9",
        section = "9-A",
        profileImagePath = null,
        createdAtMs = 0,
        updatedAtMs = 0,
    )

    private val demoDraft = ProfileRegistrationDraft(
        fullName = "Ana Cruz",
        age = "14",
        studentNumber = "001",
        schoolEmail = "ana.cruz@school.example",
        school = "San Isidro National High School",
        program = "STEM",
        yearLevel = "Grade 9",
        section = "9-A",
        passcode = "correct-horse",
        confirmPasscode = "correct-horse",
        acceptedTerms = true,
    )

    /** Avoids Android Keystore access in Robolectric; only screenshot fixtures use this store. */
    private class ScreenshotSecretStore : SecretStore {
        private val values = mutableMapOf<String, String>()
        private val random = java.security.SecureRandom()

        override fun get(name: String): String? = values[name]

        override fun put(name: String, secret: String) {
            values[name] = secret
        }

        override fun remove(name: String) {
            values.remove(name)
        }

        override fun getOrCreateHex(name: String, byteCount: Int): String =
            values.getOrPut(name) {
                ByteArray(byteCount).also(random::nextBytes)
                    .joinToString("") { byte -> "%02x".format(byte) }
            }
    }

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("controller/$name")!!
            .bufferedReader()
            .use { it.readText() }

    private companion object {
        const val RECEIPT = "3f7a91c2-6d4b-4f0e-9a52-1b8c7d5e2f10"

        val TeacherTabs = listOf(
            TabItem("thome", "Home", SnIcons.Home),
            TabItem("tsessions", "Sessions", SnIcons.Session),
            TabItem("tlearning", "Activities", SnIcons.Learn),
            TabItem("trecords", "Results", SnIcons.Results),
            TabItem("taccount", "Profile", SnIcons.Profile),
        )
        val StudentTabs = listOf(
            TabItem("shome", "Home", SnIcons.Home),
            TabItem("sjoin", "Join", SnIcons.Plus),
            TabItem("swork", "Activities", SnIcons.Learn),
            TabItem("sresults", "Results", SnIcons.Results),
            TabItem("sprofile", "Profile", SnIcons.Profile),
        )
    }
}
