package com.sntch.app.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.sntch.app.data.AppContainer
import com.sntch.app.data.AppPrefs
import com.sntch.app.data.LinkState
import com.sntch.app.data.ApiException
import com.sntch.app.data.ControllerTrust
import com.sntch.app.data.HardwareV2Api
import com.sntch.app.data.validSchoolEmail
import com.sntch.app.data.validSessionCode
import com.sntch.app.data.validStudentNumber
import com.sntch.app.data.LocalProfile
import com.sntch.app.data.ProfileDraft
import com.sntch.app.data.ProfileRepository
import com.sntch.app.data.BuiltInAdminAccount
import com.sntch.app.data.BuiltInTestAccounts
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.sntch.app.design.LocalReduceMotion
import com.sntch.app.design.EmptyState
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.SntchEase
import com.sntch.app.design.SntchTabBar
import com.sntch.app.design.Sn
import com.sntch.app.design.SnIcons
import com.sntch.app.design.TabItem
import com.sntch.app.design.TopBar
import com.sntch.app.design.ToastHost
import com.sntch.app.ui.student.MyWorkScreen
import com.sntch.app.ui.student.QuestionScreen
import com.sntch.app.ui.student.ReceiptScreen
import com.sntch.app.ui.student.ResultsScreen
import com.sntch.app.ui.student.ReviewScreen
import com.sntch.app.ui.student.StudentHomeScreen
import com.sntch.app.ui.student.StudentClassroomScreen
import com.sntch.app.ui.student.ActivityInstructionsScreen
import com.sntch.app.ui.student.JoinClassroomScreen
import com.sntch.app.ui.student.StudentProfileScreen
import com.sntch.app.ui.student.SubmittedResultScreen
import com.sntch.app.ui.student.V2ActivitiesScreen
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
import com.sntch.app.ui.teacher.LiveSessionsScreen
import com.sntch.app.ui.teacher.TeacherClassroomDetailsScreen
import com.sntch.app.ui.teacher.StudentProfileScreen
import com.sntch.app.ui.teacher.SubmissionsScreen
import com.sntch.app.ui.teacher.TeacherAccountScreen
import com.sntch.app.ui.teacher.TeacherHomeScreen
import com.sntch.app.ui.teacher.V2GradeScreen

/** Demo-only controls are intentionally absent: no simulated scans or drops. */
@Composable
fun SntchRoot(container: AppContainer) {
    val prefs = container.prefs
    val nav = rememberNavController()
    val reduce = LocalReduceMotion.current
    val dataOwnerProfileId = prefs.activeDataProfileId
    val teacherVm: TeacherVm = viewModel(
        key = "teacher-data-$dataOwnerProfileId",
        factory = teacherVmFactory(container, dataOwnerProfileId),
    )
    val studentVm: StudentVm = viewModel(
        key = "student-data-$dataOwnerProfileId",
        factory = studentVmFactory(container, dataOwnerProfileId),
    )
    val link by container.connection.status.collectAsState()
    var controllerUrl by remember { mutableStateOf(prefs.controllerUrl) }
    var controllerTrust by remember {
        mutableStateOf(runCatching {
            if (prefs.controllerTrustJson.isBlank() || prefs.controllerCertificatePem.isBlank()) null
            else ControllerTrust.parse(JSONObject(prefs.controllerTrustJson), prefs.controllerCertificatePem)
        }.getOrNull())
    }
    var hardwareApi by remember { mutableStateOf(controllerTrust?.let(::HardwareV2Api)) }
    var adminKey by remember { mutableStateOf("") }
    var appAdminSignedIn by remember { mutableStateOf(false) }
    var adminState by remember { mutableStateOf<HardwareAdminState?>(null) }
    var adminEvents by remember { mutableStateOf<List<HardwareAdminEvent>>(emptyList()) }
    var adminLoading by remember { mutableStateOf(false) }
    var adminBusy by remember { mutableStateOf(false) }
    var adminError by remember { mutableStateOf<String?>(null) }
    var adminNotice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val start = remember {
        when {
            prefs.role == "teacher" && prefs.teacherToken.isNotBlank() -> "teacher"
            prefs.role == "student" && prefs.studentToken.isNotBlank() -> "student"
            prefs.lastLocalRole == ProfileRepository.ROLE_TEACHER &&
                prefs.lastLocalAcademicId.isNotBlank() -> "tlogin"
            prefs.lastLocalRole == ProfileRepository.ROLE_STUDENT &&
                prefs.lastLocalAcademicId.isNotBlank() -> "slogin"
            prefs.role == ProfileRepository.ROLE_TEACHER && prefs.teacherEmail.isNotBlank() -> "tlogin"
            prefs.role == ProfileRepository.ROLE_STUDENT && prefs.studentNumber.isNotBlank() -> "slogin"
            else -> "splash"
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val inApp = destination?.hierarchy?.any { it.route == "teacher" || it.route == "student" } == true
    val route = destination?.route

    // The controller is the only authority, so the signed-in graph re-reads its
    // snapshot while it is on screen and the app is in front.
    var resumed by remember { mutableStateOf(true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            resumed = event == Lifecycle.Event.ON_RESUME
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(inApp, route, resumed) {
        if (!inApp || !resumed) return@LaunchedEffect
        val student = route?.startsWith("s") == true
        while (true) {
            kotlinx.coroutines.delay(3_000)
            if (student) studentVm.poll() else teacherVm.poll()
        }
    }
    val teacherInApp = inApp && route?.startsWith("t") == true
    LaunchedEffect(teacherInApp, resumed, dataOwnerProfileId) {
        if (!teacherInApp || !resumed) return@LaunchedEffect
        while (true) {
            if (container.connection.status.value.roleAuthenticated) {
                container.hardwareV2.maintainTeacherHeartbeat()
            }
            kotlinx.coroutines.delay(15_000L)
        }
    }

    val fadeEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition =
        { if (reduce) EnterTransition.None else fadeIn(tween(280, easing = SntchEase)) }
    val fadeExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition =
        { if (reduce) ExitTransition.None else fadeOut(tween(280, easing = SntchEase)) }
    val pushEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition =
        {
            if (reduce) EnterTransition.None
            else slideInHorizontally(tween(360, easing = SntchEase)) { it / 14 } + fadeIn(tween(360))
        }
    val pushExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition =
        {
            if (reduce) ExitTransition.None
            else slideOutHorizontally(tween(360, easing = SntchEase)) { -it / 20 } + fadeOut(tween(360))
        }
    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition =
        {
            if (reduce) EnterTransition.None
            else slideInHorizontally(tween(360, easing = SntchEase)) { -it / 14 } + fadeIn(tween(360))
        }
    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition =
        {
            if (reduce) ExitTransition.None
            else slideOutHorizontally(tween(360, easing = SntchEase)) { it / 20 } + fadeOut(tween(360))
        }

    fun resetTo(target: String) {
        nav.navigate(target) {
            popUpTo(0) { inclusive = true }
            launchSingleTop = true
        }
    }

    fun switchTab(target: String) {
        val graph = if (target.startsWith("s")) "student" else "teacher"
        nav.navigate(target) {
            popUpTo(graph) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun signInLocalProfile(profile: LocalProfile) {
        prefs.clearTeacherSession()
        prefs.studentToken = ""
        if (profile.role != ProfileRepository.ROLE_TEACHER || prefs.activeDataProfileId != profile.profileId) {
            prefs.clearV2TeacherSession()
        }
        prefs.clearV2StudentSession()
        when (profile.role) {
            ProfileRepository.ROLE_TEACHER -> {
                prefs.role = ProfileRepository.ROLE_TEACHER
                prefs.teacherEmail = profile.schoolEmail
            }
            ProfileRepository.ROLE_STUDENT -> {
                prefs.studentId = 0
                prefs.studentSessionCode = ""
                prefs.role = ProfileRepository.ROLE_STUDENT
                prefs.studentName = profile.fullName
                prefs.studentNumber = profile.academicId
                prefs.studentSection = profile.section
            }
            else -> error("Unsupported local profile role.")
        }
        prefs.lastLocalRole = profile.role
        prefs.lastLocalAcademicId = profile.academicId
        selectLocalDataOwner(prefs, profile)
        resetTo(localDashboardRoute(profile.role))
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Sn.Bg)
            .systemBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            if (inApp && link.state == LinkState.Offline) OfflineBanner()
            Box(Modifier.weight(1f)) {
                NavHost(
                    navController = nav,
                    startDestination = start,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = pushEnter,
                    exitTransition = pushExit,
                    popEnterTransition = popEnter,
                    popExitTransition = popExit,
                ) {
                    // ---------------------------------------------------- auth
                    composable("splash", enterTransition = { EnterTransition.None }, exitTransition = fadeExit) {
                        SplashScreen(onDone = {
                            nav.navigate(if (prefs.introSeen) "access" else "intro") {
                                popUpTo("splash") { inclusive = true }
                            }
                        })
                    }
                    composable("intro", enterTransition = fadeEnter, exitTransition = fadeExit) {
                        IntroScreen(
                            onFinish = {
                                prefs.introSeen = true
                                nav.navigate("create-role")
                            },
                            onSkip = {
                                prefs.introSeen = true
                                resetTo("access")
                            },
                        )
                    }
                    composable("access", enterTransition = fadeEnter, exitTransition = fadeExit) {
                        AccessScreen(
                            onTeacher = { nav.navigate("tlogin") },
                            onStudent = { nav.navigate("slogin") },
                            onHardwareAdmin = { nav.navigate("admin-account") },
                            onBack = { resetTo("intro") },
                        )
                    }
                    composable("create-role", enterTransition = fadeEnter, exitTransition = fadeExit) {
                        AccessScreen(
                            onTeacher = { nav.navigate("register?student=false") },
                            onStudent = { nav.navigate("register?student=true") },
                            onHardwareAdmin = { nav.navigate("admin-account") },
                            onBack = { nav.popBackStack() },
                        )
                    }
                    composable("admin-account") {
                        if (!BuiltInAdminAccount.isEnabled) {
                            LaunchedEffect(Unit) {
                                nav.navigate(if (hardwareApi == null) "admin-trust" else "admin-login") {
                                    popUpTo("admin-account") { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        } else {
                            BuiltInAdminLoginScreen(
                                busy = adminBusy,
                                error = adminError,
                                onAuthenticate = { username, password ->
                                    scope.launch {
                                        adminBusy = true
                                        adminError = null
                                        try {
                                            val accepted = withContext(Dispatchers.IO) {
                                                BuiltInAdminAccount.authenticate(username, password)
                                            }
                                            if (accepted) {
                                                appAdminSignedIn = true
                                                adminKey = ""
                                                adminState = null
                                                adminEvents = emptyList()
                                                adminNotice = null
                                                nav.navigate("admin") {
                                                    popUpTo("admin-account") { inclusive = true }
                                                    launchSingleTop = true
                                                }
                                            } else {
                                                adminError = "Username or password is incorrect."
                                            }
                                        } catch (error: Exception) {
                                            adminError = error.message ?: "Administrator sign-in failed."
                                        } finally {
                                            adminBusy = false
                                        }
                                    }
                                },
                                onBack = { nav.popBackStack() },
                            )
                        }
                    }
                    composable("admin-trust") {
                        ControllerTrustSetupScreen(
                            onTrustReady = { trustJson, certificatePem ->
                                scope.launch {
                                    adminBusy = true
                                    adminError = null
                                    try {
                                        val (trust, api) = withContext(Dispatchers.IO) {
                                            val parsed = ControllerTrust.parse(JSONObject(trustJson), certificatePem)
                                            val client = HardwareV2Api(parsed)
                                            val capabilities = client.capabilities()
                                            require(capabilities.hardwareId == parsed.hardwareId) {
                                                "The trusted certificate responded as a different SNTCH device."
                                            }
                                            parsed to client
                                        }
                                        prefs.controllerTrustJson = trustJson
                                        prefs.controllerCertificatePem = certificatePem
                                        controllerTrust = trust
                                        hardwareApi = api
                                        nav.navigate("admin-login") {
                                            popUpTo("admin-trust") { inclusive = true }
                                        }
                                    } catch (error: Exception) {
                                        adminError = error.message ?: "Controller identity validation failed."
                                    } finally {
                                        adminBusy = false
                                    }
                                }
                            },
                            onBack = { nav.popBackStack() },
                            error = adminError,
                            busy = adminBusy,
                        )
                    }
                    composable("admin-login") {
                        HardwareAdminLoginScreen(
                            busy = adminBusy,
                            error = adminError,
                            onAuthenticate = { key ->
                                adminKey = key
                                scope.launch {
                                    adminBusy = true
                                    adminError = null
                                    adminNotice = null
                                    try {
                                        val api = requireNotNull(hardwareApi) { "Import and validate the device trust files first." }
                                        val (stateJson, eventsJson) = withContext(Dispatchers.IO) {
                                            api.adminState(key) to api.adminEvents(key)
                                        }
                                        adminState = stateJson.toHardwareAdminState()
                                        adminEvents = eventsJson.toHardwareAdminEvents()
                                        appAdminSignedIn = true
                                        nav.navigate("admin") { popUpTo("admin-login") { inclusive = true } }
                                    } catch (error: Exception) {
                                        adminKey = ""
                                        adminError = error.message ?: "Hardware administrator authentication failed."
                                    } finally {
                                        adminBusy = false
                                    }
                                }
                            },
                            onBack = { nav.popBackStack() },
                        )
                    }
                    composable("admin") {
                        if (!appAdminSignedIn) {
                            LaunchedEffect(Unit) {
                                nav.navigate("admin-account") {
                                    popUpTo("admin") { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        } else HardwareAdminDashboardScreen(
                            state = adminState,
                            events = adminEvents,
                            loading = adminLoading,
                            busy = adminBusy,
                            error = adminError,
                            notice = adminNotice,
                            onRefresh = {
                                if (adminKey.isBlank()) {
                                    nav.navigate(if (hardwareApi == null) "admin-trust" else "admin-login")
                                } else scope.launch {
                                    adminLoading = true
                                    adminError = null
                                    try {
                                        val api = requireNotNull(hardwareApi)
                                        val (stateJson, eventsJson) = withContext(Dispatchers.IO) {
                                            api.adminState(adminKey) to api.adminEvents(adminKey)
                                        }
                                        adminState = stateJson.toHardwareAdminState()
                                        adminEvents = eventsJson.toHardwareAdminEvents()
                                    } catch (error: Exception) {
                                        adminError = error.message ?: "Device status could not be refreshed."
                                    } finally {
                                        adminLoading = false
                                    }
                                }
                            },
                            onConnectDevice = {
                                nav.navigate(if (hardwareApi == null) "admin-trust" else "admin-login")
                            },
                            onControlTarget = {
                                if (adminKey.isNotBlank() && hardwareApi != null) {
                                    adminError = null
                                    nav.navigate("admin-control")
                                }
                            },
                            onRestart = {
                                scope.launch {
                                    adminBusy = true
                                    adminError = null
                                    try {
                                        withContext(Dispatchers.IO) { requireNotNull(hardwareApi).adminRestart(adminKey) }
                                        adminNotice = "Authenticated restart request accepted by the controller."
                                    } catch (error: Exception) {
                                        adminError = error.message ?: "Restart request failed."
                                    } finally {
                                        adminBusy = false
                                    }
                                }
                            },
                            onShutdown = {
                                scope.launch {
                                    adminBusy = true
                                    adminError = null
                                    try {
                                        withContext(Dispatchers.IO) { requireNotNull(hardwareApi).adminShutdown(adminKey) }
                                        adminNotice = "Authenticated safe shutdown request accepted by the controller."
                                    } catch (error: Exception) {
                                        adminError = error.message ?: "Safe shutdown request failed."
                                    } finally {
                                        adminBusy = false
                                    }
                                }
                            },
                            onSignOut = {
                                appAdminSignedIn = false
                                adminKey = ""
                                adminState = null
                                adminEvents = emptyList()
                                adminError = null
                                adminNotice = null
                                nav.navigate("access") { popUpTo(0) { inclusive = true }; launchSingleTop = true }
                            },
                        )
                    }
                    composable("admin-control") {
                        if (!appAdminSignedIn || adminKey.isBlank() || hardwareApi == null || controllerTrust == null) {
                            LaunchedEffect(Unit) {
                                nav.navigate("admin-account") {
                                    popUpTo("admin-control") { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        } else {
                            HardwareAdminControlScreen(
                                trustedHardwareId = controllerTrust?.hardwareId.orEmpty(),
                                busy = adminBusy,
                                error = adminError,
                                onCheckTrustedIdentity = {
                                    if (adminBusy) return@HardwareAdminControlScreen
                                    scope.launch {
                                        adminBusy = true
                                        adminError = null
                                        try {
                                            val trust = requireNotNull(controllerTrust) {
                                                "No provisioned controller trust is available. Set up trusted device identity first."
                                            }
                                            val capabilities = withContext(Dispatchers.IO) {
                                                requireNotNull(hardwareApi) {
                                                    "No certificate-validated controller connection is available."
                                                }.capabilities()
                                            }
                                            require(capabilities.hardwareId == trust.hardwareId) {
                                                "The live certificate-validated controller identity does not match the provisioned device."
                                            }
                                            require(adminState?.hardwareId == trust.hardwareId) {
                                                "The current administrator session is not authenticated to this trusted device. Sign in again."
                                            }
                                            adminNotice =
                                                "CONTROL target matched ${trust.hardwareId}. Live identity was verified against provisioned trust; QR invitation freshness is not verified."
                                            nav.popBackStack()
                                        } catch (failure: Exception) {
                                            if (failure is CancellationException) throw failure
                                            adminError = failure.message
                                                ?: "The trusted controller identity could not be verified."
                                        } finally {
                                            adminBusy = false
                                        }
                                    }
                                },
                                onBack = { nav.popBackStack() },
                            )
                        }
                    }
                    composable("tlogin") { entry ->
                        val registeredIdentity by entry.savedStateHandle.getStateFlow("registeredIdentity", "").collectAsState()
                        LocalProfileLoginRoute(
                            role = ProfileRepository.ROLE_TEACHER,
                            container = container,
                            registeredIdentity = registeredIdentity,
                            onSignedIn = ::signInLocalProfile,
                            onRegister = { nav.navigate("register?student=false") },
                            onControllerSignIn = {
                                selectControllerDataOwner(prefs)
                                nav.navigate("legacy-tlogin")
                            },
                            onBack = { nav.popBackStack("access", false) },
                        )
                    }
                    composable("legacy-tlogin") {
                        TeacherLoginRoute(
                            vm = teacherVm,
                            controllerUrl = controllerUrl,
                            onSignedIn = {
                                prefs.paired = true
                                controllerUrl = prefs.controllerUrl
                                resetTo("teacher")
                            },
                            onRegister = { nav.navigate("register?student=false") },
                            onHelp = { nav.navigate("help") },
                            onPair = { nav.navigate("pair") },
                            onBack = { nav.popBackStack("access", false) },
                        )
                    }
                    composable("slogin") { entry ->
                        val registeredIdentity by entry.savedStateHandle.getStateFlow("registeredIdentity", "").collectAsState()
                        LocalProfileLoginRoute(
                            role = ProfileRepository.ROLE_STUDENT,
                            container = container,
                            registeredIdentity = registeredIdentity,
                            onSignedIn = ::signInLocalProfile,
                            onRegister = { nav.navigate("register?student=true") },
                            onControllerSignIn = {
                                selectControllerDataOwner(prefs)
                                nav.navigate("legacy-slogin")
                            },
                            onBack = { nav.popBackStack("access", false) },
                        )
                    }
                    composable("legacy-slogin") { entry ->
                        val registeredNumber by entry.savedStateHandle.getStateFlow("registeredStudentNumber", "").collectAsState()
                        StudentLoginRoute(
                            vm = studentVm,
                            container = container,
                            registeredNumber = registeredNumber,
                            onSignedIn = {
                                prefs.paired = true
                                resetTo("student")
                            },
                            onRegister = { nav.navigate("register?student=true") },
                            onHelp = { nav.navigate("help") },
                            onBack = { nav.popBackStack("access", false) },
                        )
                    }
                    composable(
                        "register?student={student}",
                        arguments = listOf(navArgument("student") { type = NavType.BoolType; defaultValue = true }),
                    ) { entry ->
                         RegisterRoute(
                             startAsStudent = entry.arguments?.getBoolean("student") ?: true,
                             container = container,
                             onCreated = { profile ->
                                 if (profile.role == ProfileRepository.ROLE_STUDENT) {
                                     container.prefs.clearTeacherSession()
                                     container.prefs.studentToken = ""
                                     container.prefs.studentId = 0
                                     container.prefs.studentSessionCode = ""
                                      container.prefs.studentName = profile.fullName
                                      container.prefs.studentNumber = profile.academicId
                                      container.prefs.studentSection = profile.section
                                       container.prefs.role = ProfileRepository.ROLE_STUDENT
                                       container.prefs.lastLocalRole = profile.role
                                       container.prefs.lastLocalAcademicId = profile.academicId
                                       selectLocalDataOwner(prefs, profile)
                                       resetTo("student")
                                 } else {
                                     prefs.clearTeacherSession()
                                     container.prefs.studentToken = ""
                                      container.prefs.role = ProfileRepository.ROLE_TEACHER
                                       container.prefs.teacherEmail = profile.schoolEmail
                                       container.prefs.lastLocalRole = profile.role
                                       container.prefs.lastLocalAcademicId = profile.academicId
                                       selectLocalDataOwner(prefs, profile)
                                       resetTo("teacher")
                                 }
                             },
                             onBack = { nav.popBackStack() },
                        )
                    }
                    composable("help") {
                        AccountHelpScreen(onBack = { nav.popBackStack() })
                    }
                    composable("pair") {
                        val controllerStage by teacherVm.linkStage.collectAsState()
                        PairingScreen(
                            controllerUrl = controllerUrl,
                            status = link,
                            controllerStage = controllerStage,
                            paired = prefs.paired,
                            busy = teacherVm.busy,
                            error = teacherVm.error,
                            onPair = { url ->
                                teacherVm.pair(url) { controllerUrl = prefs.controllerUrl }
                            },
                            onContinue = {
                                if (prefs.teacherToken.isNotBlank()) {
                                    resetTo("teacher")
                                } else {
                                    val returned = nav.popBackStack("tlogin", false)
                                    if (!returned) resetTo("tlogin")
                                }
                            },
                            onBack = { nav.popBackStack() },
                        )
                    }

                    // ------------------------------------------------- teacher
                    navigation(startDestination = "thome", route = "teacher") {
                        composable(
                            "thome",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            TeacherHomeScreen(
                                vm = teacherVm,
                                controllerUrl = controllerUrl,
                                onAttendance = { nav.navigate("tattendance") },
                                onLearning = { nav.navigate("tlearning") },
                                onSessions = { nav.navigate("tsessions") },
                                onSubmissions = {
                                    teacherVm.toast.show("Open an item in Learning to review its submissions.")
                                    nav.navigate("tlearning")
                                },
                                onAccount = { nav.navigate("taccount") },
                                 onHardware = { nav.navigate("t2hardware") },
                                 onHardwareScan = { nav.navigate("t2hardware/scan") },
                                 onHardwareWifi = { nav.navigate("t2hardware/wifi") },
                                onClassroom = { nav.navigate("tsessions") },
                                onCreateActivity = { nav.navigate("tactivity/new") },
                                onNotifications = { nav.navigate("tnotifications") },
                                onAiAssistant = { nav.navigate("tai") },
                            )
                        }
                        composable("tattendance") {
                            AttendanceScreen(teacherVm) { nav.popBackStack() }
                        }
                        composable(
                            "tclassroom",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            ClassroomScreen(
                                vm = teacherVm,
                                onStudent = { id -> nav.navigate("tstudent/$id") },
                                onImport = { nav.navigate("timport") },
                                onAdd = { nav.navigate("taddstudent") },
                            )
                        }
                        composable(
                            "tstudent/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.IntType }),
                        ) { entry ->
                            StudentProfileScreen(
                                teacherVm,
                                entry.arguments?.getInt("id") ?: 0,
                            ) { nav.popBackStack() }
                        }
                        composable("timport") {
                            ImportRosterScreen(teacherVm) { nav.popBackStack() }
                        }
                        composable("taddstudent") {
                            AddStudentScreen(teacherVm) { nav.popBackStack() }
                        }
                        composable(
                            "tlearning",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            LearningScreen(
                                vm = teacherVm,
                                onItem = { key -> nav.navigate("titem/${Uri.encode(key)}") },
                                onCreateActivity = { nav.navigate("tactivity/new") },
                                onCreateExam = { nav.navigate("texam/new") },
                                onAiAssistant = { nav.navigate("tai") },
                                onCreateActivityWithTitle = { title ->
                                    nav.currentBackStackEntry?.savedStateHandle?.set("newActivityInitialTitle", title)
                                    nav.navigate("tactivity/new")
                                },
                            )
                        }
                        composable("tai") {
                            AiAssistantScreen(
                                vm = teacherVm,
                                onBack = { nav.popBackStack() },
                                onManual = {
                                    nav.navigate("texam/new") {
                                        popUpTo("tai") { inclusive = true }
                                    }
                                },
                            )
                        }
                        composable("tactivity/new") { entry ->
                            val initialTitle = remember(entry) {
                                nav.previousBackStackEntry?.savedStateHandle
                                    ?.remove<String>("newActivityInitialTitle")
                                    .orEmpty()
                            }
                            CreateActivityScreen(
                                vm = teacherVm,
                                onBack = { nav.popBackStack() },
                                onCreated = { key ->
                                    nav.navigate("titem/${Uri.encode(key)}") {
                                        popUpTo("tactivity/new") { inclusive = true }
                                    }
                                },
                                initialTitle = initialTitle,
                            )
                        }
                        composable("texam/new") {
                            CreateExamScreen(teacherVm, onBack = { nav.popBackStack() }) { key ->
                                nav.navigate("titem/${Uri.encode(key)}") {
                                    popUpTo("texam/new") { inclusive = true }
                                }
                            }
                        }
                        composable("titem/{key}") { entry ->
                            val key = Uri.decode(entry.arguments?.getString("key").orEmpty())
                            ItemDetailScreen(
                                vm = teacherVm,
                                itemKey = key,
                                onBack = { nav.popBackStack() },
                                onQuestions = { nav.navigate("tquestions/${Uri.encode(it)}") },
                                onSubmissions = { nav.navigate("tsubmissions/${Uri.encode(it)}") },
                                onPreview = { nav.navigate("tpreview/${Uri.encode(it)}") },
                                onHardware = { nav.navigate("t2hardware") },
                            )
                        }
                        composable("tquestions/{key}") { entry ->
                            val key = Uri.decode(entry.arguments?.getString("key").orEmpty())
                            QuestionEditorScreen(
                                teacherVm,
                                key,
                                onBack = { nav.popBackStack() },
                                onPreview = { nav.navigate("tpreview/${Uri.encode(key)}") },
                            )
                        }
                        composable("tpreview/{key}") { entry ->
                            PreviewQuestionsScreen(
                                teacherVm,
                                Uri.decode(entry.arguments?.getString("key").orEmpty()),
                            ) { nav.popBackStack() }
                        }
                        composable("tsubmissions/{key}") { entry ->
                            SubmissionsScreen(
                                vm = teacherVm,
                                itemKey = Uri.decode(entry.arguments?.getString("key").orEmpty()),
                                onBack = { nav.popBackStack() },
                                onGrade = { id -> nav.navigate("tgrade/$id") },
                                onV2Grade = { key -> nav.navigate("tgrade/v2/$key") },
                            )
                        }
                        composable(
                            "tgrade/{id}",
                            arguments = listOf(navArgument("id") { type = NavType.IntType }),
                        ) { entry ->
                            GradeScreen(
                                teacherVm,
                                entry.arguments?.getInt("id") ?: 0,
                            ) { nav.popBackStack() }
                        }
                        composable(
                            "tgrade/v2/{key}",
                            arguments = listOf(navArgument("key") { type = NavType.StringType }),
                        ) { entry ->
                            val key = entry.arguments?.getString("key") ?: ""
                            V2GradeScreen(
                                vm = teacherVm,
                                submissionId = key,
                                onBack = { nav.popBackStack() },
                            )
                        }
                        composable(
                            "tsessions",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            SessionsScreen(
                                repo = container.hardwareV2,
                                onClassroom = { id -> nav.navigate("tclassroom/${Uri.encode(id)}") },
                                onHardware = { nav.navigate("t2hardware") },
                                onLiveSessions = { nav.navigate("tlive-sessions") },
                            )
                        }
                        composable("tlive-sessions") {
                            LiveSessionsScreen(
                                vm = teacherVm,
                                onCreate = { nav.navigate("tsession/new") },
                            )
                        }
                        composable("tclassroom/{classroomId}") { entry ->
                            TeacherClassroomDetailsScreen(
                                repo = container.hardwareV2,
                                localProfileId = prefs.activeDataProfileId.ifBlank {
                                    prefs.teacherEmail.ifBlank { "teacher" }
                                },
                                classroomId = Uri.decode(entry.arguments?.getString("classroomId").orEmpty()),
                                onBack = { nav.popBackStack() },
                                onManageRoster = { nav.navigate("tclassroom") },
                                onHardware = { nav.navigate("t2hardware") },
                            )
                        }
                        composable("tsession/new") {
                            CreateSessionScreen(
                                vm = teacherVm,
                                onBack = { nav.popBackStack() },
                                onDone = { nav.popBackStack() },
                                onLearning = {
                                    nav.navigate("tlearning") {
                                        popUpTo("tsessions")
                                    }
                                },
                            )
                        }
                        composable(
                            "trecords",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            RecordsScreen(teacherVm)
                        }
                        composable("tdevice") {
                            DeviceScreen(
                                vm = teacherVm,
                                controllerUrl = controllerUrl,
                                onBack = { nav.popBackStack() },
                                onUnpaired = {
                                    controllerUrl = prefs.controllerUrl
                                    resetTo("access")
                                },
                                onHardwareV2 = { nav.navigate("t2hardware") },
                            )
                        }
                        for ((route, entry) in listOf(
                            "t2hardware" to TeacherHardwareEntry.Controls,
                            "t2hardware/scan" to TeacherHardwareEntry.Scan,
                            "t2hardware/wifi" to TeacherHardwareEntry.Wifi,
                        )) {
                            composable(route) {
                                HardwareV2TeacherScreen(
                                    repo = container.hardwareV2,
                                    localProfileId = prefs.activeDataProfileId.ifBlank {
                                        prefs.teacherEmail.ifBlank { "teacher" }
                                    },
                                    entry = entry,
                                    onBack = { nav.popBackStack() },
                                )
                            }
                        }
                        composable("tnotifications") {
                            val notifications by teacherVm.notifications.collectAsState(initial = emptyList())
                            val unread by teacherVm.unreadNotifications.collectAsState(initial = 0)
                            NotificationCenterScreen(
                                notifications = notifications,
                                unread = unread,
                                onBack = { nav.popBackStack() },
                                onOpen = { note ->
                                    teacherVm.markNotificationRead(note.id)
                                    when (note.targetType) {
                                        "submission" -> nav.navigate("titem/${Uri.encode(note.targetKey)}")
                                        else -> nav.navigate("tlearning") { launchSingleTop = true }
                                    }
                                },
                                onMarkAllRead = { teacherVm.markAllNotificationsRead() },
                            )
                        }
                        composable("taccount") {
                            TeacherAccountScreen(
                                vm = teacherVm,
                                controllerUrl = controllerUrl,
                                onBack = { nav.popBackStack() },
                                onDevice = { nav.navigate("tdevice") },
                                onSignedOut = { resetTo("access") },
                                onAiAssistant = { nav.navigate("tai") },
                                onEditLocalProfile = { nav.navigate("tlocal-profile") },
                            )
                        }
                        composable("tlocal-profile") {
                            var profile by remember { mutableStateOf<LocalProfile?>(null) }
                            LaunchedEffect(prefs.lastLocalAcademicId, prefs.teacherEmail) {
                                profile = withContext(Dispatchers.IO) {
                                    container.profiles.getProfile(
                                        ProfileRepository.ROLE_TEACHER,
                                        prefs.lastLocalAcademicId,
                                    ) ?: container.profiles.listProfiles(ProfileRepository.ROLE_TEACHER)
                                        .firstOrNull { it.schoolEmail.equals(prefs.teacherEmail, ignoreCase = true) }
                                }
                            }
                            val local = profile
                            if (local != null) {
                                LocalProfileScreenV2(
                                    profile = local,
                                    repository = container.profiles,
                                    onChanged = { profile = it },
                                    onSignOut = {
                                        teacherVm.signOut()
                                        resetTo("access")
                                    },
                                    onControllerSettings = { nav.navigate("tdevice") },
                                )
                            } else {
                                ScreenColumn {
                                    TopBar("Local profile", onBack = { nav.popBackStack() })
                                    EmptyState(
                                        "Local profile unavailable",
                                        "Sign in with the academic ID used to create this profile.",
                                    )
                                }
                            }
                        }
                    }

                    // ------------------------------------------------- student
                    navigation(startDestination = "shome", route = "student") {
                        composable(
                            "shome",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            StudentHomeScreen(
                                vm = studentVm,
                                controllerUrl = controllerUrl,
                                onWorkItem = { item -> nav.navigate("sinstructions/${Uri.encode(item.key)}") },
                                onResults = { nav.navigate("sresults") },
                                onProfile = { nav.navigate("sprofile") },
                                onJoin = { switchTab("sjoin") },
                                onScan = { nav.navigate("sjoin?scan=true") },
                                onActivities = { switchTab("swork") },
                                onReceipt = { key -> nav.navigate("sreceipt/${Uri.encode(key)}") },
                                onNotifications = { nav.navigate("snotifications") },
                                onClassroom = { nav.navigate("sclassroom") },
                            )
                        }
                        composable(
                            "sjoin?scan={scan}",
                            arguments = listOf(navArgument("scan") { type = NavType.BoolType; defaultValue = false }),
                        ) { entry ->
                            JoinClassroomScreen(
                                vm = studentVm,
                                openScanner = entry.arguments?.getBoolean("scan") == true,
                                onJoined = { switchTab("shome") },
                                onHardware = { nav.navigate("s2join") },
                            )
                        }
                        composable("s2join") {
                            HardwareV2StudentScreen(
                                repo = container.hardwareV2,
                                localProfileId = prefs.studentNumber.ifBlank { "student" },
                                onBack = { nav.popBackStack() },
                            )
                        }
                        composable(
                            "swork",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            MyWorkScreen(
                                vm = studentVm,
                                onWorkItem = { item -> nav.navigate("sinstructions/${Uri.encode(item.key)}") },
                                onReceipt = { key -> nav.navigate("sreceipt/${Uri.encode(key)}") },
                                onV2Activities = { nav.navigate("sv2activities") },
                            )
                        }
                        composable("sclassroom") {
                            StudentClassroomScreen(
                                vm = studentVm,
                                onBack = { nav.popBackStack() },
                                onWorkItem = { item -> nav.navigate("sinstructions/${Uri.encode(item.key)}") },
                                onReceipt = { key -> nav.navigate("sreceipt/${Uri.encode(key)}") },
                            )
                        }
                        composable("sinstructions/{key}") { entry ->
                            val key = Uri.decode(entry.arguments?.getString("key").orEmpty())
                            ActivityInstructionsScreen(
                                vm = studentVm,
                                itemKey = key,
                                onBack = { nav.popBackStack() },
                                onBegin = { itemKey ->
                                    nav.navigate("squestion/${Uri.encode(itemKey)}")
                                },
                            )
                        }
                        composable("sv2activities") {
                            V2ActivitiesScreen(
                                vm = studentVm,
                                onBack = { nav.popBackStack() },
                                verifyActivityLocator = { hardwareId, classroomId, runId, activityId ->
                                    studentVm.verifyV2ActivityLocator(
                                        hardwareId = hardwareId,
                                        classroomId = classroomId,
                                        runId = runId,
                                        activityId = activityId,
                                    )
                                },
                            )
                        }
                        composable("squestion/{key}") { entry ->
                            val key = Uri.decode(entry.arguments?.getString("key").orEmpty())
                            QuestionScreen(
                                vm = studentVm,
                                itemKey = key,
                                onBack = { nav.popBackStack() },
                                onReview = { nav.navigate("sreview/${Uri.encode(it)}") },
                            )
                        }
                        composable("sreview/{key}") { entry ->
                            val key = Uri.decode(entry.arguments?.getString("key").orEmpty())
                            ReviewScreen(
                                vm = studentVm,
                                itemKey = key,
                                onBack = { nav.popBackStack() },
                                onQuestion = { nav.navigate("squestion/${Uri.encode(it)}") },
                                onSubmitted = { clientKey ->
                                    nav.navigate("sreceipt/${Uri.encode(clientKey)}") {
                                        popUpTo("swork") { inclusive = false }
                                    }
                                },
                            )
                        }
                        composable("sreceipt/{key}") { entry ->
                            ReceiptScreen(
                                vm = studentVm,
                                receiptKey = Uri.decode(entry.arguments?.getString("key").orEmpty()),
                                onBackToWork = {
                                    nav.navigate("swork") {
                                        popUpTo("student")
                                        launchSingleTop = true
                                    }
                                },
                            )
                        }
                        composable(
                            "sresults",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            ResultsScreen(studentVm) { key ->
                                nav.navigate("sresult/${Uri.encode(key)}")
                            }
                        }
                        composable("sresult/{key}") { entry ->
                            SubmittedResultScreen(
                                vm = studentVm,
                                submissionKey = Uri.decode(entry.arguments?.getString("key").orEmpty()),
                                onBack = { nav.popBackStack() },
                            )
                        }
                        composable("snotifications") {
                            val notifications by studentVm.notifications.collectAsState(initial = emptyList())
                            val unread by studentVm.unreadNotifications.collectAsState(initial = 0)
                            NotificationCenterScreen(
                                notifications = notifications,
                                unread = unread,
                                onBack = { nav.popBackStack() },
                                onOpen = { note ->
                                    studentVm.markNotificationRead(note.id)
                                    when (note.targetType) {
                                        "result" -> nav.navigate("sresult/${Uri.encode(note.targetKey)}")
                                        "work" -> nav.navigate("sinstructions/${Uri.encode(note.targetKey)}")
                                        else -> nav.navigate("swork") { launchSingleTop = true }
                                    }
                                },
                                onMarkAllRead = { studentVm.markAllNotificationsRead() },
                            )
                        }
                        composable(
                            "sprofile",
                            enterTransition = fadeEnter,
                            exitTransition = fadeExit,
                            popEnterTransition = fadeEnter,
                            popExitTransition = fadeExit,
                        ) {
                            // Prefer the persisted local profile so the student sees
                            // their saved email, course, year and passcode controls.
                            var savedProfile by remember { mutableStateOf<LocalProfile?>(null) }
                            LaunchedEffect(studentVm.studentNumber) {
                                savedProfile = withContext(Dispatchers.IO) {
                                    container.profiles.getProfile(
                                        ProfileRepository.ROLE_STUDENT,
                                        studentVm.studentNumber,
                                    )
                                }
                            }
                            val local = savedProfile
                            if (local != null) {
                                LocalProfileScreenV2(
                                    profile = local,
                                    repository = container.profiles,
                                    onChanged = { savedProfile = it },
                                    onSignOut = {
                                        studentVm.signOut()
                                        resetTo("access")
                                    },
                                    onControllerSettings = null,
                                )
                            } else {
                                StudentProfileScreen(
                                    vm = studentVm,
                                    controllerUrl = controllerUrl,
                                    onSignedOut = { resetTo("access") },
                                )
                            }
                        }
                    }
                }

                val tabs = when {
                    TeacherTabs.any { it.route == route } -> TeacherTabs
                    StudentTabs.any { it.route == route?.substringBefore('?') } -> StudentTabs
                    else -> emptyList()
                }
                if (tabs.isNotEmpty()) {
                    SntchTabBar(
                        items = tabs,
                        currentRoute = route?.substringBefore('?'),
                        onSelect = { switchTab(it) },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
                ToastHost(teacherVm.toast, 104.dp)
                ToastHost(studentVm.toast, 104.dp)
            }
        }
    }
}

private fun selectLocalDataOwner(prefs: AppPrefs, profile: LocalProfile) {
    prefs.activeDataProfileId = profile.profileId
}

private fun selectControllerDataOwner(prefs: AppPrefs) {
    // Controller-only access uses the legacy shared cache. It must not inherit
    // a local profile's scoped hardware session or its database selection.
    prefs.clearTeacherSession()
    prefs.studentToken = ""
    prefs.clearV2TeacherSession()
    prefs.clearV2StudentSession()
    prefs.activeDataProfileId = ""
}

private val TeacherTabs = listOf(
    TabItem("thome", "Home", SnIcons.Home),
    TabItem("tsessions", "Sessions", SnIcons.Session),
    TabItem("tlearning", "Activities", SnIcons.Learn),
    TabItem("trecords", "Results", SnIcons.Results),
    TabItem("taccount", "Profile", SnIcons.Profile),
)

private val StudentTabs = listOf(
    TabItem("shome", "Home", SnIcons.Home),
    TabItem("sjoin", "Join", SnIcons.Plus),
    TabItem("swork", "Activities", SnIcons.Learn),
    TabItem("sresults", "Results", SnIcons.Results),
    TabItem("sprofile", "Profile", SnIcons.Profile),
)

private fun JSONObject.toHardwareAdminState(): HardwareAdminState {
    fun nullableNumber(name: String): Long? = if (!has(name) || isNull(name)) null else optLong(name, -1).takeIf { it >= 0 }
    val protocol = optInt("protocol", -1)
    require(protocol == 2) { "Controller returned an unsupported administrator protocol." }
    val hardwareId = optString("hardwareId")
    require(hardwareId.matches(Regex("[A-Za-z0-9_-]{1,32}"))) { "Controller returned an invalid hardware ID." }
    return HardwareAdminState(
        hardwareId = hardwareId,
        protocol = protocol,
        storageHealthy = if (has("storageHealthy") && !isNull("storageHealthy") &&
            get("storageHealthy") is Boolean
        ) getBoolean("storageHealthy") else null,
        associationCount = nullableNumber("associationCount")?.toInt(),
        freeHeapBytes = nullableNumber("freeHeapBytes"),
        storageUsedBytes = nullableNumber("storageUsedBytes"),
        storageTotalBytes = nullableNumber("storageTotalBytes"),
        resetReason = nullableNumber("resetReason")?.toInt(),
    )
}

private fun JSONArray.toHardwareAdminEvents(): List<HardwareAdminEvent> = buildList {
    for (index in 0 until length()) {
        val item = optJSONObject(index) ?: continue
        val eventName = item.optString("event").takeIf { it.isNotBlank() } ?: continue
        val uptime = item.optLong("uptimeMs", -1)
        val status = item.optInt("status", -1)
        if (uptime >= 0 && status in 100..599) {
            add(HardwareAdminEvent(eventName, uptime, status))
        }
    }
}

@Composable
private fun LocalProfileLoginRoute(
    role: String,
    container: AppContainer,
    registeredIdentity: String,
    onSignedIn: (LocalProfile) -> Unit,
    onRegister: () -> Unit,
    onControllerSignIn: () -> Unit,
    onBack: () -> Unit,
) {
    val isStudent = role == ProfileRepository.ROLE_STUDENT
    var identity by rememberSaveable(role) {
        mutableStateOf(
            registeredIdentity.ifBlank {
                container.prefs.lastLocalAcademicId.ifBlank {
                    if (isStudent) container.prefs.studentNumber else ""
                }
            },
        )
    }
    var passcode by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(registeredIdentity, role) {
        if (registeredIdentity.isNotBlank()) {
            identity = registeredIdentity
        } else if (!isStudent && identity.isBlank() && container.prefs.teacherEmail.isNotBlank()) {
            identity = withContext(Dispatchers.IO) {
                container.profiles.listProfiles(role)
                    .firstOrNull {
                        it.schoolEmail.equals(container.prefs.teacherEmail, ignoreCase = true)
                    }
                    ?.academicId.orEmpty()
            }
        }
    }
    var hasProfile by remember(role) { mutableStateOf(true) }
    var accountsReady by remember(role) { mutableStateOf(false) }
    LaunchedEffect(container, role, registeredIdentity) {
        try {
            hasProfile = withContext(Dispatchers.IO) {
                BuiltInTestAccounts.install(container.profiles)
                container.profiles.listProfiles(role).isNotEmpty()
            }
        } catch (failure: Exception) {
            error = failure.message ?: "Local profiles could not be loaded."
        } finally {
            accountsReady = true
        }
    }
    LocalProfileLoginScreen(
        hasProfile = hasProfile,
        roleName = if (isStudent) "Student" else "Teacher",
        identityLabel = if (isStudent) "Username or student ID" else "Username or teacher ID",
        identity = identity,
        passcode = passcode,
        error = error,
        busy = busy || !accountsReady,
        onIdentityChange = { identity = it; error = null },
        onPasscodeChange = { passcode = it; error = null },
        onSignIn = {
            if (!busy && accountsReady) {
                error = when {
                    identity.isBlank() -> "Enter your username or ${if (isStudent) "student" else "teacher"} ID."
                    passcode.isBlank() -> "Enter your profile passcode."
                    else -> null
                }
                if (error == null) {
                    busy = true
                    val credential = passcode.toCharArray()
                    scope.launch {
                        try {
                            val profile = withContext(Dispatchers.IO) {
                                val login = resolveLocalProfileLoginIdentity(role, identity)
                                container.profiles.authenticate(login.role, login.academicId, credential)
                            }
                            if (profile == null) error = "The username, ID or passcode does not match a saved profile."
                            else {
                                passcode = ""
                                onSignedIn(profile)
                            }
                        } catch (failure: Exception) {
                            error = failure.message ?: "The saved profile could not be checked."
                        } finally {
                            credential.fill('\u0000')
                            passcode = ""
                            busy = false
                        }
                    }
                }
            }
        },
        onRegister = onRegister,
        onControllerSignIn = onControllerSignIn,
        onBack = onBack,
    )
}

@Composable
private fun TeacherLoginRoute(
    vm: TeacherVm,
    controllerUrl: String,
    onSignedIn: () -> Unit,
    onRegister: () -> Unit,
    onHelp: () -> Unit,
    onPair: () -> Unit,
    onBack: () -> Unit,
) {
    var email by remember { mutableStateOf(vm.email) }
    var passcode by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    TeacherLoginScreen(
        email = email,
        passcode = passcode,
        onEmailChange = { email = it; localError = null },
        onPasscodeChange = { passcode = it; localError = null },
        error = localError ?: vm.error,
        busy = vm.busy,
        controllerUrl = controllerUrl,
        onSignIn = {
            // The controller verifies the passcode only. The email is a local
            // label for this device, so it is never required.
            localError = when {
                passcode.length < 4 -> "Enter the controller passcode."
                else -> null
            }
            if (localError == null) {
                vm.clearError()
                vm.signIn(email.trim(), passcode, onSuccess = onSignedIn)
            }
        },
        onRegister = onRegister,
        onHelp = onHelp,
        onPair = onPair,
        onBack = onBack,
    )
}

@Composable
private fun StudentLoginRoute(
    vm: StudentVm,
    container: AppContainer,
    registeredNumber: String,
    onSignedIn: () -> Unit,
    onRegister: () -> Unit,
    onHelp: () -> Unit,
    onBack: () -> Unit,
) {
    var number by remember { mutableStateOf(vm.studentNumber) }
    LaunchedEffect(registeredNumber) { if (registeredNumber.isNotEmpty()) number = registeredNumber }
    var code by remember { mutableStateOf(vm.prefs.studentSessionCode) }
    var localError by remember { mutableStateOf<String?>(null) }
    val link by container.connection.status.collectAsState()
    val online = link.state == LinkState.Connected
    val cached = remember(number) { container.student.canSignInOffline(number) }

    StudentLoginScreen(
        number = number,
        code = code,
        onNumberChange = { number = it; localError = null },
        onCodeChange = { code = it; localError = null },
        error = localError ?: vm.error,
        busy = vm.busy,
        online = online,
        cachedSignInAvailable = cached,
        onSignIn = {
            localError = when {
                number.isBlank() -> "Enter your student number."
                online && code.isBlank() -> "Enter the session code shown by your teacher."
                online && !validSessionCode(code) -> "Enter an 8-character code using letters and digits, or an existing SNT- code."
                !online && !cached -> "The controller is unreachable and this student number is not cached on this device."
                else -> null
            }
            if (localError == null) {
                vm.clearError()
                vm.signIn(number.trim(), code.trim(), offlineOk = !online) { onSignedIn() }
            }
        },
        onRegister = onRegister,
        onHelp = onHelp,
        onBack = onBack,
    )
}

private val registrationDraftSaver = mapSaver<ProfileRegistrationDraft>(
    save = { draft ->
        mapOf(
            "fullName" to draft.fullName, "age" to draft.age,
            "teacherId" to draft.teacherId, "studentNumber" to draft.studentNumber,
            "schoolEmail" to draft.schoolEmail,
            "school" to draft.school, "department" to draft.department,
            "program" to draft.program, "yearLevel" to draft.yearLevel,
            "section" to draft.section,
            "acceptedTerms" to draft.acceptedTerms, "photoUri" to draft.photoUri.orEmpty(),
        )
    },
    restore = { saved ->
        fun value(key: String) = saved[key] as? String ?: ""
        ProfileRegistrationDraft(
            fullName = value("fullName"),
            age = value("age"),
            teacherId = value("teacherId"),
            studentNumber = value("studentNumber"),
            schoolEmail = value("schoolEmail"),
            school = value("school"),
            department = value("department"),
            program = value("program"),
            yearLevel = value("yearLevel"),
            section = value("section"),
            // Account credentials are deliberately excluded from saved instance state.
            passcode = "",
            confirmPasscode = "",
            acceptedTerms = saved["acceptedTerms"] as? Boolean ?: false,
            photoUri = value("photoUri").ifBlank { null },
        )
    },
)

@Composable
private fun RegisterRoute(startAsStudent: Boolean, container: AppContainer, onCreated: (LocalProfile) -> Unit, onBack: () -> Unit) {
    val studentMode = startAsStudent
    var draft by rememberSaveable(stateSaver = registrationDraftSaver) { mutableStateOf(ProfileRegistrationDraft()) }
    var busy by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    RegistrationWizardScreen(
        studentMode = studentMode,
        draft = draft,
        onDraftChange = { draft = it; localError = null },
        error = localError,
        busy = busy,
        onCreate = {
            if (!busy) {
                localError = when {
                    studentMode && !validStudentNumber(draft.studentNumber) -> "Enter your student number using digits only."
                    !validSchoolEmail(draft.schoolEmail) -> "Enter a valid school email."
                    !draft.acceptedTerms -> "Accept the Terms and Conditions to create this profile."
                    else -> null
                }
                if (localError == null) {
                    busy = true
                    val imagePath = draft.photoUri?.let { Uri.parse(it) }
                    val credential = draft.passcode.toCharArray()
                    scope.launch {
                        var copiedImagePath: String? = null
                        try {
                            copiedImagePath = imagePath?.let { container.profiles.copyProfileImage(it) }
                            val profile = withContext(Dispatchers.IO) {
                                container.profiles.saveProfile(
                                    ProfileDraft(
                                        role = if (studentMode) ProfileRepository.ROLE_STUDENT else ProfileRepository.ROLE_TEACHER,
                                        fullName = draft.fullName,
                                        teacherId = draft.teacherId,
                                        studentNumber = draft.studentNumber,
                                        schoolEmail = draft.schoolEmail,
                                        school = draft.school,
                                        department = draft.department,
                                        program = draft.program,
                                        yearLevel = draft.yearLevel,
                                        section = draft.section,
                                        profileImagePath = copiedImagePath,
                                    ),
                                    credential = credential,
                                )
                            }
                            onCreated(profile)
                            draft = ProfileRegistrationDraft()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            copiedImagePath?.let { container.profiles.discardProfileImage(it) }
                            localError = error.message ?: "The profile could not be saved on this device."
                        } finally {
                            credential.fill('\u0000')
                            busy = false
                        }
                    }
                }
            }
        },
        onBack = onBack,
    )
}
