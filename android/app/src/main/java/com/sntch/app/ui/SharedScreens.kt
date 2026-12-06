package com.sntch.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.sntch.app.data.ConnectionMonitor
import com.sntch.app.data.ConnectionStage
import com.sntch.app.data.ControllerConnectionStage
import com.sntch.app.data.LinkState
import com.sntch.app.design.ConnectionKind
import com.sntch.app.design.ConnectionUi
import com.sntch.app.design.ErrorText
import com.sntch.app.design.FooterLine
import com.sntch.app.design.GhostButton
import com.sntch.app.design.Mascot
import com.sntch.app.design.Notice
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.Radius
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.SegmentedControl
import com.sntch.app.design.SntchField
import com.sntch.app.design.SntchSheet
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.Space
import com.sntch.app.design.TopBar
import kotlinx.coroutines.delay
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import com.sntch.app.design.LocalReduceMotion

// ---------------------------------------------------------------------------
// Splash
// ---------------------------------------------------------------------------

@Composable
fun SplashScreen(onDone: () -> Unit) {
    val background = rememberAuthEntrance(700, 0, androidx.compose.animation.core.CubicBezierEasing(0f, 0f, 0.58f, 1f))
    BoxWithConstraints(Modifier.fillMaxSize().background(Sn.Ink)) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = background.value }) {
            val center = Offset(widthPx / 2f, heightPx * .28f)
            val radiusX = widthPx * 1.2f
            val radiusY = heightPx * .7f
            withTransform({
                scale(1f, radiusY / radiusX.coerceAtLeast(1f), center)
            }) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF14946B), Sn.Forest, Sn.Ink),
                        center = center,
                        radius = radiusX.coerceAtLeast(1f),
                    ),
                    radius = radiusX,
                    center = center,
                )
            }
        }
        AuthColumn(
            horizontalPadding = 28.dp,
            topPadding = 40.dp,
            bottomPadding = 40.dp,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(28.dp))
            AuthMascot(200.dp, 120)
            Spacer(Modifier.height(38.dp))
            BrandWordmark(46.sp, 440, Sn.Bg)
            Spacer(Modifier.height(26.dp))
            val lede = rememberAuthEntrance(480, 960)
            Text(
                "Classroom activities that keep working without internet.",
                style = SntchType.Subtitle.copy(
                    color = Sn.Bg,
                    fontSize = 18.sp,
                    lineHeight = 24.3.sp,
                    fontWeight = FontWeight.Light,
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 300.dp).authRise(lede, 10.dp),
            )
            AuthGrow()
            val action = rememberAuthEntrance(440, 1100)
            PrimaryButton("Get started", onDone, modifier = Modifier.authRise(action, 14.dp))
        }
    }
}

@Composable
fun IntroScreen(onFinish: () -> Unit, onSkip: () -> Unit) {
    AuthColumn(bottomPadding = 56.dp) {
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AuthMascot(124.dp, 0)
            BrandWordmark(34.sp, 380, Sn.Ink)
        }
        Spacer(Modifier.height(16.dp))
        val title = rememberAuthEntrance(460, 800)
        Text("Activities that run offline", style = SntchType.PageTitle, modifier = Modifier.authRise(title, 12.dp))
        Spacer(Modifier.height(16.dp))
        val copy = rememberAuthEntrance(460, 860)
        Text(
            "Your profile stays on this device. Teachers run activities through SNTCH hardware, and students answer without a connection.",
            style = SntchType.Subtitle.copy(fontSize = 17.sp, lineHeight = 23.8.sp),
            modifier = Modifier.authRise(copy, 12.dp),
        )
        AuthGrow()
        val register = rememberAuthEntrance(460, 980)
        PrimaryButton("Create profile", onClick = onFinish, modifier = Modifier.authRise(register, 12.dp))
        Spacer(Modifier.height(16.dp))
        val signIn = rememberAuthEntrance(460, 1040)
        GhostButton("Sign in", onClick = onSkip, modifier = Modifier.authRise(signIn, 12.dp))
    }
}

@Composable
internal fun AuthColumn(
    modifier: Modifier = Modifier,
    horizontalPadding: androidx.compose.ui.unit.Dp = 20.dp,
    topPadding: androidx.compose.ui.unit.Dp = 8.dp,
    bottomPadding: androidx.compose.ui.unit.Dp,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = horizontalPadding)
                .padding(top = topPadding, bottom = bottomPadding),
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
    }
}

@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.AuthGrow() {
    Spacer(Modifier.height(48.dp))
    Spacer(Modifier.weight(1f))
}

@Composable
internal fun rememberAuthEntrance(
    duration: Int,
    delayMillis: Int,
    easing: androidx.compose.animation.core.Easing = com.sntch.app.design.SntchEase,
): androidx.compose.runtime.State<Float> {
    val reduced = LocalReduceMotion.current
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(reduced) {
        if (reduced) progress.snapTo(1f)
        else progress.animateTo(1f, tween(duration, delayMillis = delayMillis, easing = easing))
    }
    return progress.asState()
}

internal fun Modifier.authRise(
    progress: androidx.compose.runtime.State<Float>,
    fromY: androidx.compose.ui.unit.Dp,
    fromScale: Float = 1f,
): Modifier = graphicsLayer {
    val amount = progress.value
    alpha = amount
    translationY = (1f - amount) * fromY.toPx()
    scaleX = fromScale + (1f - fromScale) * amount
    scaleY = scaleX
}

@Composable
private fun AuthMascot(width: androidx.compose.ui.unit.Dp, delayMillis: Int) {
    val progress = rememberAuthEntrance(820, delayMillis, androidx.compose.animation.core.CubicBezierEasing(.22f, 1f, .36f, 1f))
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.sntch.app.R.drawable.sntch_launcher_mascot),
        contentDescription = "SNTCH detective mascot",
        modifier = Modifier.width(width).aspectRatio(513f / 487f).authRise(progress, 32.dp, .92f),
    )
}

@Composable
private fun BrandWordmark(fontSize: androidx.compose.ui.unit.TextUnit, baseDelay: Int, color: Color) {
    Row(
        Modifier.clearAndSetSemantics { contentDescription = "SNTCH" },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        "SNTCH".forEachIndexed { index, character ->
            val letter = rememberAuthEntrance(620, baseDelay + index * 70)
            Box(Modifier.clipToBounds()) {
                Text(
                    character.toString(),
                    style = SntchType.PageTitle.copy(fontSize = fontSize, lineHeight = fontSize, color = color),
                    modifier = Modifier.graphicsLayer {
                        translationY = size.height * 1.05f * (1f - letter.value)
                    }.padding(start = 2.dp, end = 2.dp, bottom = 8.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Access
// ---------------------------------------------------------------------------

@Composable
fun AccessScreen(
    onTeacher: () -> Unit,
    onStudent: () -> Unit,
    onHardwareAdmin: () -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val reduced = LocalReduceMotion.current
    val openAdmin by rememberUpdatedState(onHardwareAdmin)
    val glow = remember { Animatable(0f) }
    var glowCenter by remember { mutableStateOf(Offset.Zero) }
    var holding by remember { mutableStateOf(false) }
    LaunchedEffect(holding, reduced) {
        if (!holding) {
            glow.snapTo(0f)
        } else {
            delay(3000)
            if (reduced) {
                delay(2000)
            } else {
                glow.animateTo(1f, tween(2000, easing = androidx.compose.animation.core.CubicBezierEasing(.42f, 0f, .58f, 1f)))
            }
            openAdmin()
        }
    }
    AuthColumn(
        modifier = Modifier.drawBehind {
            val opacity = glow.value
            if (opacity > 0f) {
                drawRect(
                    Brush.radialGradient(
                        listOf(Color(0xFF07283D), Color(0xFF02111B), Color(0xFF010609)),
                        center = Offset(size.width / 2f, size.height),
                        radius = size.height.coerceAtLeast(1f),
                    ),
                    alpha = opacity * .45f,
                )
                withTransform({
                    scale(.6f + opacity * .4f, (.6f + opacity * .4f) * 170f / 300f, glowCenter)
                }) {
                    drawCircle(
                        Brush.radialGradient(
                            0f to Color(0xFFE6FBFF),
                            .2f to Color(0xFF63D5FC),
                            .46f to Color(0xFF1AA6EA),
                            .72f to Color(0x800C78C8),
                            1f to Color.Transparent,
                            center = glowCenter,
                            radius = 150.dp.toPx(),
                        ),
                        radius = 150.dp.toPx(),
                        center = glowCenter,
                        alpha = opacity * .7f,
                    )
                }
            }
        }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Final)
                glowCenter = down.position
                try {
                    while (true) {
                        val contact = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        if (contact == null || !contact.pressed || contact.isConsumed) break
                        if (contact.position.x !in 0f..size.width.toFloat() ||
                            contact.position.y !in 0f..size.height.toFloat()
                        ) break
                        glowCenter = contact.position
                        if (holding || down.position.y - contact.position.y >= 24.dp.toPx()) {
                            contact.consume()
                            holding = true
                        }
                    }
                } finally {
                    holding = false
                }
            }
        },
        bottomPadding = 120.dp,
    ) {
        AuthTopBar(title = "Role", onBack = onBack)
        Spacer(Modifier.height(16.dp))
        Text(
            "Who is this for?",
            style = SntchType.PageTitle,
            modifier = Modifier
                .semantics {
                    customActions = listOf(CustomAccessibilityAction("Hardware administrator sign-in") {
                        onHardwareAdmin()
                        true
                    })
                },
        )
        Spacer(Modifier.height(16.dp))
        RoleCard(
            title = "Teacher",
            body = "Create classrooms and activities, and review results.",
            onClick = onTeacher,
        )
        Spacer(Modifier.height(16.dp))
        RoleCard(
            title = "Student",
            body = "Join a classroom with its session code and answer activities.",
            onClick = onStudent,
        )
    }
}

@Composable
private fun RoleCard(title: String, body: String, onClick: () -> Unit) {
    // Match the preview's translucent glass pick rather than the older solid
    // mint card; keep the full surface as one obvious touch target.
    val shape = RoundedCornerShape(12.dp)
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val reduced = LocalReduceMotion.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduced) .985f else 1f,
        animationSpec = tween(
            durationMillis = if (reduced) 0 else if (pressed) 90 else 240,
            easing = if (pressed) androidx.compose.animation.core.CubicBezierEasing(.2f, 0f, 0f, 1f)
                else androidx.compose.animation.core.CubicBezierEasing(.34f, 1.3f, .64f, 1f),
        ),
        label = "role-pick-press",
    )
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 96.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(
                12.dp,
                shape,
                ambientColor = Sn.Forest.copy(alpha = 0.22f),
                spotColor = Sn.Forest.copy(alpha = 0.38f),
            )
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.84f), Sn.Bg.copy(alpha = 0.62f))))
            .border(1.dp, Color.White.copy(alpha = 0.80f), shape)
            .clickable(interactionSource = interactions, indication = null, onClick = onClick)
            .padding(18.dp),
    ) {
        Text(title, style = SntchType.RowTitle.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Sn.Ink))
        Spacer(Modifier.height(4.dp))
        Text(body, style = SntchType.Secondary.copy(fontSize = 15.sp, lineHeight = 21.sp))
    }
}

@Composable
internal fun AuthTopBar(title: String, onBack: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Text(
                "Back",
                style = SntchType.Secondary.copy(color = Sn.Forest, fontSize = 16.sp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onBack() }
                    .heightIn(min = Space.TouchTarget)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
            )
        }
        Spacer(Modifier.weight(1f))
        Text(title, style = SntchType.Field.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium))
    }
}

// ---------------------------------------------------------------------------
// Logins
// ---------------------------------------------------------------------------

@Composable
fun TeacherLoginScreen(
    email: String,
    passcode: String,
    onEmailChange: (String) -> Unit,
    onPasscodeChange: (String) -> Unit,
    error: String?,
    busy: Boolean,
    controllerUrl: String,
    onSignIn: () -> Unit,
    onRegister: () -> Unit,
    onHelp: () -> Unit,
    onPair: () -> Unit,
    onBack: () -> Unit,
) {
    ScreenColumn(bottomPadding = 32.dp) {
        AuthTopBar("Teacher", onBack)
        Spacer(Modifier.height(8.dp))
        Text("Sign in", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text("Sign in with your controller passcode.", style = SntchType.Subtitle)
        Spacer(Modifier.height(14.dp))
        SntchField(
            label = "School email (optional)",
            value = email,
            onValueChange = onEmailChange,
            placeholder = "name@school.edu",
            keyboardType = KeyboardType.Email,
            helper = "Kept on this device only. This controller checks the passcode, not the email.",
        )
        Spacer(Modifier.height(8.dp))
        SntchField(
            label = "Controller passcode",
            value = passcode,
            onValueChange = { value -> onPasscodeChange(value.filter { it.isDigit() }.take(12)) },
            placeholder = "6-digit passcode",
            keyboardType = KeyboardType.NumberPassword,
            helper = "The passcode is set on the classroom controller by school IT.",
            onImeAction = onSignIn,
        )
        ErrorText(error)
        PrimaryButton("Sign in", onClick = onSignIn, enabled = !busy, loading = busy)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Register",
                style = SntchType.Secondary.copy(color = Sn.Forest, fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onRegister() }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
            )
            Text(
                "Account help",
                style = SntchType.Secondary.copy(color = Sn.Forest, fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onHelp() }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            "Controller: $controllerUrl",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
        Text(
            "Pair or change",
            style = SntchType.Secondary.copy(
                fontSize = 12.sp,
                color = Sn.Forest,
                fontWeight = FontWeight.SemiBold,
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onPair() }
                .padding(vertical = 8.dp),
        )
    }
}

@Composable
fun StudentLoginScreen(
    number: String,
    code: String,
    onNumberChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    error: String?,
    busy: Boolean,
    online: Boolean,
    cachedSignInAvailable: Boolean,
    onSignIn: () -> Unit,
    onRegister: () -> Unit,
    onHelp: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var scanner by remember { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        scanner = granted
        scanMessage = if (granted) null else "Camera permission is off. Enter the session code manually."
    }
    SntchSheet(visible = scanner, onDismiss = { scanner = false }) {
        Text("Scan SESSION QR", style = SntchType.PageTitle)
        Spacer(Modifier.height(8.dp))
        Text("Point the camera at the classroom admission code from your teacher.", style = SntchType.Subtitle)
        Spacer(Modifier.height(10.dp))
        CameraQrPreview(
            onCode = { raw ->
                val scanned = parseLegacySessionQr(raw)
                if (scanned != null) {
                    onCodeChange(scanned)
                    scanMessage = null
                    scanner = false
                } else {
                    scanMessage = "Use a SESSION QR, not CONTROL or ACTIVITY QR."
                }
            },
            modifier = Modifier.fillMaxWidth().aspectRatio(1.4f).clip(RoundedCornerShape(Radius.Band)),
        )
        ErrorText(scanMessage)
        GhostButton("Cancel", onClick = { scanner = false })
    }
    ScreenColumn(bottomPadding = 32.dp) {
        AuthTopBar("Student", onBack)
        Spacer(Modifier.height(8.dp))
        Text("Sign in", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text("Enter your student number to open your classes.", style = SntchType.Subtitle)
        Spacer(Modifier.height(14.dp))
        if (!online) {
            Notice(
                if (cachedSignInAvailable) {
                    "The controller is unreachable. Your roster entry and answers are cached on this device; sign in to keep working offline."
                } else {
                    "The controller is unreachable. Join the SNTCH Wi-Fi network, then try again."
                },
            )
            Spacer(Modifier.height(14.dp))
        }
        SntchField(
            label = "Student number",
            value = number,
            onValueChange = onNumberChange,
            placeholder = "For example, 2024-0101",
            keyboardType = KeyboardType.Text,
        )
        Spacer(Modifier.height(8.dp))
        SntchField(
            label = "Session code",
            value = code,
            onValueChange = { value -> onCodeChange(value.uppercase(java.util.Locale.ROOT).take(32)) },
            placeholder = "SNT4F7Q2",
            keyboardType = KeyboardType.Text,
            helper = if (!online && cachedSignInAvailable) "No new code is needed for cached offline sign-in."
                else "Enter the 8-character code shown on the classroom hub. Use letters and digits. Older session codes still work.",
            onImeAction = onSignIn,
        )
        GhostButton("Scan SESSION QR", onClick = {
            scanMessage = null
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                scanner = true
            } else {
                permission.launch(Manifest.permission.CAMERA)
            }
        }, small = true)
        if (!scanner) ErrorText(scanMessage)
        ErrorText(error)
        PrimaryButton("Sign in", onClick = onSignIn, enabled = !busy, loading = busy)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Register",
                style = SntchType.Secondary.copy(color = Sn.Forest, fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onRegister() }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
            )
            Text(
                "Account help",
                style = SntchType.Secondary.copy(color = Sn.Forest, fontWeight = FontWeight.SemiBold),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onHelp() }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Your student number is printed on your school ID.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Offline-first profile authentication. Hardware pairing remains a separate, explicit action. */
@Composable
fun LocalProfileLoginScreen(
    roleName: String,
    identityLabel: String,
    identity: String,
    passcode: String,
    error: String?,
    busy: Boolean,
    onIdentityChange: (String) -> Unit,
    onPasscodeChange: (String) -> Unit,
    onSignIn: () -> Unit,
    onRegister: () -> Unit,
    onControllerSignIn: () -> Unit,
    onBack: () -> Unit,
    hasProfile: Boolean = true,
) {
    AuthColumn(bottomPadding = 120.dp) {
        AuthTopBar("Sign in", onBack)
        Spacer(Modifier.height(16.dp))
        Text("Sign in", style = SntchType.PageTitle)
        Spacer(Modifier.height(16.dp))
        if (hasProfile) {
            SntchField(
                label = identityLabel,
                value = identity,
                onValueChange = onIdentityChange,
            )
            Spacer(Modifier.height(14.dp))
            AuthPasswordField(
                label = "Passcode",
                value = passcode,
                onValueChange = { onPasscodeChange(it.take(128)) },
                onSubmit = { if (!busy) onSignIn() },
                canToggleVisibility = false,
            )
            ErrorText(error)
            AuthGrow()
            PrimaryButton("Sign in", onClick = onSignIn, enabled = !busy, loading = busy)
            Spacer(Modifier.height(10.dp))
            AuthTextAction("Create profile", onRegister, enabled = !busy)
        } else {
            Spacer(Modifier.weight(1f))
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("No ${roleName.lowercase()} profile yet", style = SntchType.PageTitle.copy(fontSize = 22.sp, lineHeight = 26.sp))
                Text(
                    "Profiles are created once on this device. Create one to continue.",
                    style = SntchType.Subtitle.copy(fontSize = 16.sp, lineHeight = 22.4.sp),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 284.dp),
                )
                PrimaryButton("Create profile", onClick = onRegister, modifier = Modifier.width(152.dp))
            }
            Spacer(Modifier.weight(1f))
        }
        AuthTextAction("Use controller sign-in", onControllerSignIn, enabled = !busy)
    }
}

@Composable
private fun AuthTextAction(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = SntchType.Secondary.copy(color = Sn.Forest, fontSize = 16.sp))
    }
}

@Composable
internal fun AuthPasswordField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    helper: String? = null,
    onSubmit: (() -> Unit)? = null,
    canToggleVisibility: Boolean = true,
) {
    var show by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = SntchType.FieldLabel.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(shape).background(Color.White)
                .border(if (focused) 3.dp else 1.dp, if (focused) Sn.Emerald else Sn.Border, shape)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).padding(vertical = 10.dp).semantics { contentDescription = label },
                textStyle = SntchType.Field.copy(fontSize = 17.sp),
                singleLine = true,
                visualTransformation = if (show) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = if (onSubmit == null) androidx.compose.ui.text.input.ImeAction.Next else androidx.compose.ui.text.input.ImeAction.Done,
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onSubmit?.invoke() }),
                interactionSource = interaction,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Sn.Forest),
            )
            if (canToggleVisibility) {
                Box(
                    Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clip(shape)
                        .clickable { show = !show }.padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (show) "Hide" else "Show",
                        style = SntchType.Secondary.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Sn.Forest),
                    )
                }
            }
        }
        if (helper != null) Text(helper, style = SntchType.Secondary.copy(fontSize = 14.sp, lineHeight = 19.6.sp))
    }
}

// ---------------------------------------------------------------------------
// Register
// ---------------------------------------------------------------------------

@Composable
fun RegisterScreen(
    studentMode: Boolean,
    onModeChange: (Boolean) -> Unit,
    fullName: String,
    onFullNameChange: (String) -> Unit,
    identity: String,
    onIdentityChange: (String) -> Unit,
    error: String?,
    busy: Boolean,
    onCreate: () -> Unit,
    onBack: () -> Unit,
    schoolEmail: String = "",
    onSchoolEmailChange: (String) -> Unit = {},
) {
    ScreenColumn(bottomPadding = 32.dp) {
        AuthTopBar("Create profile", onBack)
        Spacer(Modifier.height(8.dp))
        Text("Create account", style = SntchType.PageTitle)
        Spacer(Modifier.height(6.dp))
        Text(
            if (studentMode) {
                "Use the student number and school email your teacher added to the roster."
            } else {
                "This controller firmware has no teacher accounts. School IT gives you a passcode."
            },
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(14.dp))
        SegmentedControl(
            items = listOf("Teacher", "Student"),
            selected = if (studentMode) 1 else 0,
            onSelect = { onModeChange(it == 1) },
        )
        Spacer(Modifier.height(20.dp))
        SntchField(
            label = "Full name",
            value = fullName,
            onValueChange = onFullNameChange,
            placeholder = if (studentMode) "Your full name" else "Your name",
        )
        SntchField(
            label = if (studentMode) "Student number" else "School email",
            value = identity,
            onValueChange = onIdentityChange,
            placeholder = if (studentMode) "20240101" else "name@school.edu",
            keyboardType = if (studentMode) KeyboardType.Number else KeyboardType.Email,
            helper = if (studentMode) "Digits only. Include any leading zeros." else null,
        )
        if (studentMode) SntchField(
            label = "School email (required)",
            value = schoolEmail,
            onValueChange = onSchoolEmailChange,
            placeholder = "name@school.edu",
            keyboardType = KeyboardType.Email,
            helper = "Use the school email on your teacher’s roster.",
        )
        if (!studentMode) {
            Notice(
                "Teacher accounts cannot be created from the app. Ask school IT for the controller passcode, then sign in. The name and email you type are kept on this device only.",
            )
            Spacer(Modifier.height(14.dp))
        }
        ErrorText(error)
        PrimaryButton(
            text = if (studentMode) "Check roster details" else "Create account",
            onClick = onCreate,
            enabled = !busy && studentMode,
            loading = busy,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "I already have an account",
            style = SntchType.Secondary.copy(color = Sn.Forest, fontWeight = FontWeight.SemiBold),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onBack() }
                .padding(vertical = 10.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Account help
// ---------------------------------------------------------------------------

@Composable
fun AccountHelpScreen(onBack: () -> Unit) {
    var showSheet by remember { mutableStateOf(false) }
    ScreenColumn(bottomPadding = 32.dp) {
        TopBar("Account help", onBack)
        Spacer(Modifier.height(10.dp))
        Text("Trouble signing in?", style = SntchType.PageTitle)
        Spacer(Modifier.height(16.dp))
        CardBlock("Check your details") {
            Text(
                "Use the controller passcode your school IT office set on this controller. The school email field is only a label saved on this device.",
                style = SntchType.Secondary,
            )
        }
        Spacer(Modifier.height(12.dp))
        CardBlock("Wrong network") {
            Text(
                "The controller serves its own Wi-Fi network. Join it in system settings, then return to the app.",
                style = SntchType.Secondary,
            )
        }
        Spacer(Modifier.height(12.dp))
        CardBlock("Password and passcode resets") {
            Text(
                "Passcode resets are handled by your school IT office on the controller.",
                style = SntchType.Secondary,
            )
        }
        Spacer(Modifier.height(18.dp))
        GhostButton("Contact school IT", onClick = { showSheet = true })
        Spacer(Modifier.height(20.dp))
    }
    SntchSheet(showSheet, { showSheet = false }) {
        Text("Contact school IT", style = SntchType.SheetTitle)
        Spacer(Modifier.height(6.dp))
        Text(
            "This controller firmware does not accept help requests yet. Contact your school IT office directly and mention SNTCH.",
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(18.dp))
        PrimaryButton("Close", onClick = { showSheet = false })
    }
}

@Composable
private fun CardBlock(title: String, body: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Card))
            .background(Sn.Card)
            .border(1.dp, Sn.Line, RoundedCornerShape(Radius.Card))
            .padding(16.dp),
    ) {
        Text(title, style = SntchType.RowTitle)
        Spacer(Modifier.height(4.dp))
        body()
    }
}

// ---------------------------------------------------------------------------
// Pairing / QR
// ---------------------------------------------------------------------------

@Composable
fun PairingScreen(
    controllerUrl: String,
    status: ConnectionMonitor.Status,
    paired: Boolean,
    busy: Boolean,
    error: String?,
    onPair: (String) -> Unit,
    onContinue: () -> Unit,
    onBack: () -> Unit,
    controllerStage: ControllerConnectionStage? = null,
) {
    val context = LocalContext.current
    var manual by remember { mutableStateOf(controllerUrl) }
    var permissionChecked by remember { mutableStateOf(false) }
    var cameraAllowed by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraAllowed = granted
        permissionChecked = true
    }
    LaunchedEffect(Unit) {
        if (!cameraAllowed) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    ScreenColumn(bottomPadding = 32.dp) {
        TopBar("Classroom QR", onBack)
        Spacer(Modifier.height(6.dp))
        Text(
            "Point the camera at the QR code on the classroom controller.",
            style = SntchType.Subtitle,
        )
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(Radius.Band))
                .background(Sn.Ink),
            contentAlignment = Alignment.Center,
        ) {
            if (cameraAllowed) {
                CameraQrPreview(
                    onCode = { raw ->
                        val url = parsePairingPayload(raw)
                        if (url != null) onPair(url)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Mascot(72.dp)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (permissionChecked) {
                            "Camera access is off. Enter the controller address below instead."
                        } else {
                            "Allow camera access to scan the controller code."
                        },
                        style = SntchType.Secondary.copy(color = Sn.BandSub, textAlign = TextAlign.Center),
                    )
                    Spacer(Modifier.height(10.dp))
                    GhostButton("Allow camera", onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }, small = true)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        if (paired && status.state == LinkState.Connected && status.stage == ConnectionStage.Connected) {
            val connection = linkUi(status, controllerUrl, controllerStage)
            CardBlock(connection.title) {
                Text(status.detail, style = SntchType.Secondary)
                Text(
                    "Firmware ${status.firmware.ifBlank { "unknown" }} · ${status.latencyMs} ms · storage " +
                        if (status.storageTotal > 0) {
                            "${formatBytes(status.storageUsed)} of ${formatBytes(status.storageTotal)} used"
                        } else {
                            "Unknown"
                        },
                    style = SntchType.Secondary,
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Continue to dashboard", onClick = onContinue)
            }
            Spacer(Modifier.height(12.dp))
        } else {
            Notice(
                if (status.stage == ConnectionStage.Connected ||
                    (status.stage == ConnectionStage.Checking && controllerStage == null)
                ) {
                    "Scan the code on the controller, or enter its address below. Secure verification uses the provisioned TLS identity."
                } else {
                    linkUi(status, controllerUrl, controllerStage).detail
                },
            )
            Spacer(Modifier.height(12.dp))
        }
        SntchField(
            label = "Controller address",
            value = manual,
            onValueChange = { manual = it },
            placeholder = "http://192.168.4.1",
            keyboardType = KeyboardType.Uri,
            helper = "Printed on the controller display. The default is ${com.sntch.app.data.AppPrefs.DEFAULT_URL}.",
        )
        ErrorText(error)
        GhostButton("Verify address", onClick = { onPair(manual.trim()) }, enabled = !busy)
        Spacer(Modifier.height(10.dp))
        GhostButton("Use default address", onClick = { manual = com.sntch.app.data.AppPrefs.DEFAULT_URL; onPair(manual) }, enabled = !busy)
        Spacer(Modifier.height(20.dp))
        Text(
            "The QR code is printed on the controller and opens this screen only on the first teacher sign-in for this device.",
            style = SntchType.Secondary.copy(fontSize = 12.sp),
        )
    }
}

// ---------------------------------------------------------------------------
// Offline banner
// ---------------------------------------------------------------------------

@Composable
fun OfflineBanner() {
    Box(
        Modifier
            .fillMaxWidth()
            .background(Sn.WarnBg)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            "Working offline. Changes stay on this device and sync when the controller returns.",
            style = SntchType.Secondary.copy(fontSize = 12.sp, color = Sn.WarnText),
        )
    }
}

fun linkUi(
    status: ConnectionMonitor.Status,
    controllerUrl: String,
    controllerStage: ControllerConnectionStage? = null,
    retrying: Boolean = false,
): ConnectionUi {
    val stage = if (retrying) ConnectionStage.Checking else status.stage
    val stageName = when (controllerStage) {
        ControllerConnectionStage.WIFI -> "Wi-Fi"
        ControllerConnectionStage.REACHABILITY -> "Local controller reachability"
        ControllerConnectionStage.HTTPS -> "HTTPS"
        ControllerConnectionStage.TLS -> "TLS certificate"
        ControllerConnectionStage.IDENTITY -> "Controller identity"
        ControllerConnectionStage.AUTHENTICATION -> "Controller sign-in"
        ControllerConnectionStage.CONNECTED, null -> null
    }
    val detail = when (stage) {
        ConnectionStage.PermissionRequired ->
            "Allow nearby Wi-Fi permission so Android can request the controller's local network."
        ConnectionStage.ApprovalRequired ->
            "Approve Android's Wi-Fi connection request to join the controller."
        ConnectionStage.Associating -> "Joining the controller Wi-Fi network. It is local-only; internet is not required."
        ConnectionStage.WifiUnavailable ->
            "Open the controller Wi-Fi setup and join its current network. Approve Android’s request if prompted, then retry."
        ConnectionStage.ReachabilityFailed ->
            "The controller did not respond over local Wi-Fi. Check that it is powered on and nearby, then retry."
        ConnectionStage.HttpsFailed ->
            "The controller did not return a usable HTTPS response. Confirm the controller address and ask your SNTCH administrator to check the controller firmware."
        ConnectionStage.TlsFailed ->
            "The TLS certificate could not be verified. Check this phone’s date and time, then ask your SNTCH administrator to confirm the provisioned trust."
        ConnectionStage.IdentityFailed ->
            "Use the intended controller’s Wi-Fi and check the provisioned identity in Controller Trust. Ask your SNTCH administrator if the record is missing or does not match."
        ConnectionStage.AuthFailed ->
            status.detail.takeIf { it.isNotBlank() && it != ConnectionMonitor.Status.DEFAULT_CHECKING_DETAIL }
                ?: "The controller is reachable, but the saved sign-in was rejected. Retry the connection or sign in again."
        ConnectionStage.InvitationExpired ->
            "This controller invitation has expired. Ask the teacher for a current invitation."
        ConnectionStage.Interrupted ->
            if (stageName == null) "The secure controller check was interrupted. Retry on the SNTCH Wi-Fi network."
            else "The $stageName check was interrupted. Retry on the SNTCH Wi-Fi network."
        ConnectionStage.Unavailable ->
            status.detail.ifBlank { "The controller is unavailable. Check the local Wi-Fi connection and retry." }
        ConnectionStage.WifiPinRequired ->
            "Enter the current Wi-Fi PIN in the existing controller Wi-Fi setup screen. The PIN is not saved by Retry."
        ConnectionStage.Checking, ConnectionStage.Reconnecting ->
            connectionProgress(controllerStage) ?: if (retrying || status.lastReachableMs == 0L) {
                "Checking the secure controller at $controllerUrl."
            } else {
                status.detail.ifBlank { "Reconnecting to the controller over local Wi-Fi." }
            }
        ConnectionStage.Connected -> buildString {
            if (status.detail.isNotBlank()) append("${status.detail}\n")
            append("${status.latencyMs} ms · ${status.ssid.ifBlank { "classroom controller" }}")
            if (status.apClients != null && status.apMaxClients != null) {
                append(" · Wi-Fi ${status.apClients}/${status.apMaxClients} devices")
                if (status.apClients >= status.apMaxClients) append(" · full; rotate devices")
            }
        }
    }
    val title = when (stage) {
        ConnectionStage.Connected -> when {
            !status.roleAuthenticated -> "Controller identity verified"
            status.controllerName.isBlank() -> "Authenticated controller connection"
            else -> "Authenticated with ${status.controllerName}"
        }
        ConnectionStage.Checking -> "Checking connection"
        ConnectionStage.Reconnecting, ConnectionStage.Associating -> "Reconnecting"
        ConnectionStage.PermissionRequired -> "Wi-Fi permission needed"
        ConnectionStage.ApprovalRequired -> "Approve Wi-Fi connection"
        ConnectionStage.WifiUnavailable -> "Controller Wi-Fi unavailable"
        ConnectionStage.HttpsFailed -> "Controller HTTPS check failed"
        ConnectionStage.TlsFailed -> "Secure connection failed"
        ConnectionStage.IdentityFailed -> "Controller identity not verified"
        ConnectionStage.AuthFailed -> "Sign-in needs attention"
        ConnectionStage.InvitationExpired -> "Invitation expired"
        ConnectionStage.Interrupted -> stageName?.let { "$it check interrupted" } ?: "Connection interrupted"
        ConnectionStage.WifiPinRequired -> "Wi-Fi PIN required"
        ConnectionStage.ReachabilityFailed -> "Controller unreachable"
        ConnectionStage.Unavailable -> stageName?.let { "$it check failed" } ?: "Connection lost"
    }
    val kind = when (stage) {
        ConnectionStage.Connected -> ConnectionKind.Connected
        ConnectionStage.Checking, ConnectionStage.Reconnecting, ConnectionStage.Associating ->
            ConnectionKind.Reconnecting
        else -> ConnectionKind.Offline
    }
    return ConnectionUi(
        kind = kind,
        title = title,
        detail = detail,
        retryLabel = if (retrying || stage == ConnectionStage.Connected) null else "Retry",
    )
}

internal fun connectionProgress(stage: ControllerConnectionStage?): String? = when (stage) {
    ControllerConnectionStage.WIFI -> "Checking the controller’s local Wi-Fi. Internet is not required."
    ControllerConnectionStage.REACHABILITY -> "Checking whether the controller can be reached over local Wi-Fi."
    ControllerConnectionStage.HTTPS -> "Checking the controller’s HTTPS service."
    ControllerConnectionStage.TLS -> "Verifying the controller’s TLS certificate."
    ControllerConnectionStage.IDENTITY -> "Verifying the controller’s identity."
    ControllerConnectionStage.AUTHENTICATION -> "Checking your saved controller sign-in."
    ControllerConnectionStage.CONNECTED, null -> null
}
