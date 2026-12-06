package com.sntch.app.design

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.material3.LocalContentColor
import com.sntch.app.R
import com.sntch.app.design.Sn.Bg
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Layout
// ---------------------------------------------------------------------------

/** A scrollable screen with the reference's 14 dp section gap and tab-bar clearance. */
@Composable
fun ScreenColumn(
    modifier: Modifier = Modifier,
    bottomPadding: Dp = Space.BottomWithTabs,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(Space.CardGap),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Bg)
            .verticalScroll(rememberScrollState())
            .padding(
                start = Space.Side,
                end = Space.Side,
                top = 8.dp,
                bottom = bottomPadding,
            ),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

/**
 * Page title block: 28 sp bold ink over a muted subtitle. The reference `.head`
 * is one grid with a 4 px gap, so this emits a single layout node; the parent
 * column's own spacing provides the gap to the next section.
 */
@Composable
fun ScreenHeading(title: String, subtitle: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = SntchType.PageTitle)
        if (subtitle != null) Text(subtitle, style = SntchType.Subtitle)
    }
}

/**
 * The reference dashboard bell: a 44 dp white circle with an emerald unread
 * badge. Used by both role dashboards; the controller event log is a separate
 * hardware interface and is not shown here.
 */
@Composable
fun NotificationBell(unread: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        PressScaleBox(
            onClick = onClick,
            modifier = Modifier
                .size(44.dp)
                .buttonSurface(
                    shape = CircleShape,
                    fill = Color.White,
                    stroke = Sn.Border.copy(alpha = 0.2f),
                ),
        ) {
            Icon(
                SnIcons.Bell,
                contentDescription = if (unread > 0) "Notifications, $unread unread" else "Notifications",
                tint = Sn.Forest,
                modifier = Modifier.size(22.dp),
            )
        }
        if (unread > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
                    .clip(CircleShape)
                    .background(Sn.Emerald)
                    .border(2.dp, Sn.Bg, CircleShape)
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (unread > 99) "99+" else unread.toString(),
                    style = SntchType.Secondary.copy(
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Sn.Ink,
                    ),
                )
            }
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = SntchType.SectionLabel,
        // The preview gives a section heading a small top offset; the parent
        // layout supplies the main gap before and after each section.
        modifier = modifier.padding(top = 6.dp),
    )
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Sn.Line))
}

// ---------------------------------------------------------------------------
// Band
// ---------------------------------------------------------------------------

/**
 * Home headline block: deep forest, 18 dp corners, mascot behind the text.
 * Shared by the teacher and student home screens.
 */
@Composable
fun Band(
    greeting: String,
    title: String,
    subtitle: String,
    initials: String,
    onAvatarClick: (() -> Unit)? = null,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Band))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF14946B), Sn.Forest, Sn.Ink),
                ),
            )
            .clipToBounds(),
    ) {
        androidx.compose.foundation.Image(
            painter = painterResource(R.drawable.sntch_launcher_mascot),
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 2.dp, bottom = 0.dp)
                .size(108.dp),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = Space.BandPad, end = Space.BandPad, top = Space.BandPad, bottom = 20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(greeting, style = SntchType.Secondary.copy(color = Sn.BandSub))
                Avatar(
                    text = initials,
                    background = Color.White,
                    foreground = Sn.Forest,
                    size = 38.dp,
                    corner = CircleShape,
                    onClick = onAvatarClick,
                    contentDescription = "Account",
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                title,
                style = SntchType.BandTitle,
                modifier = Modifier.widthIn(max = 210.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                style = SntchType.Secondary.copy(color = Sn.BandSub),
                modifier = Modifier.widthIn(max = 210.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Statistic strip
// ---------------------------------------------------------------------------

data class Stat(val value: String, val label: String, val numeric: Int? = null)

/** One white panel, numbers side by side, 1 dp dividers. */
@Composable
fun StatStrip(stats: List<Stat>, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Card))
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.94f), Sn.Card.copy(alpha = 0.82f)),
                ),
            )
            .border(Hairline, Color.White.copy(alpha = 0.95f), RoundedCornerShape(Radius.Card))
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        stats.forEachIndexed { index, stat ->
            Column(
                Modifier.weight(1f).padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val counted = stat.numeric?.let { rememberCountUp(it) }
                Text(
                    text = if (counted != null) counted.toInt().toString() else stat.value,
                    style = SntchType.StatNumber,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    stat.label,
                    style = SntchType.Secondary.copy(fontSize = 12.sp, lineHeight = 15.sp),
                    textAlign = TextAlign.Center,
                )
            }
            if (index < stats.lastIndex) {
                Box(Modifier.width(1.dp).height(38.dp).background(Sn.Line))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Quick actions
// ---------------------------------------------------------------------------

data class QuickAction(val label: String, val onClick: () -> Unit)

/** 2 x 2 grid in one bordered panel, cells separated by hairlines. */
@Composable
fun QuickActions(actions: List<QuickAction>, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Card))
            .background(Sn.Card)
            .border(Hairline, Sn.Line, RoundedCornerShape(Radius.Card)),
    ) {
        actions.chunked(2).forEachIndexed { rowIndex, rowActions ->
            if (rowIndex > 0) Hairline()
            Row(Modifier.fillMaxWidth()) {
                rowActions.forEachIndexed { index, action ->
                    if (index > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Sn.Line))
                    Box(
                        Modifier
                            .weight(1f)
                            .clickableRow(action.onClick)
                            .padding(vertical = 18.dp, horizontal = 16.dp),
                    ) {
                        Text(action.label, style = SntchType.RowTitle.copy(color = Sn.Ink))
                    }
                }
                if (rowActions.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Tabs
// ---------------------------------------------------------------------------

/** Text tabs with a 2 dp emerald underline on the active item. */
@Composable
fun SectionTabs(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(bottom = 14.dp)) {
        tabs.forEachIndexed { index, label ->
            val active = index == selected
            Column(
                Modifier
                    .heightIn(min = Space.TouchTarget)
                    .clickableRow { onSelect(index) }
                    .padding(top = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    label,
                    style = SntchType.Subtitle.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) Sn.Ink else Sn.Muted,
                    ),
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .height(2.dp)
                        .width(if (active) 32.dp else 0.dp)
                        .background(if (active) Sn.Emerald else Color.Transparent),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Status
// ---------------------------------------------------------------------------

enum class Tone { Forest, Warn, Danger }

fun toneColor(tone: Tone): Color = when (tone) {
    Tone.Forest -> Sn.Forest
    Tone.Warn -> Sn.WarnText
    Tone.Danger -> Sn.Danger
}

/** Plain text with a 6 dp dot; no filled pills. */
@Composable
fun StatusText(text: String, tone: Tone = Tone.Forest, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(toneColor(tone)))
        Spacer(Modifier.width(6.dp))
        Text(text, style = SntchType.Secondary.copy(color = toneColor(tone)))
    }
}

/** Small status word used in place of the prototype's pill, per the final spec. */
@Composable
fun StatusWord(text: String, tone: Tone = Tone.Forest) {
    Text(
        text,
        style = SntchType.Secondary.copy(color = toneColor(tone), fontWeight = FontWeight.SemiBold),
    )
}

// ---------------------------------------------------------------------------
// Avatars and rows
// ---------------------------------------------------------------------------

@Composable
fun Avatar(
    text: String,
    size: Dp = 38.dp,
    corner: androidx.compose.ui.graphics.Shape = RoundedCornerShape(10.dp),
    background: Color = Sn.Pale,
    foreground: Color = Sn.Forest,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
) {
    val description = contentDescription
    Box(
        Modifier
            .size(size)
            .clip(corner)
            .background(background)
            .then(if (onClick != null) Modifier.clickableRow(onClick) else Modifier)
            .semantics { if (description != null) this.contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = TextStyle(
                fontFamily = androidx.compose.ui.text.font.FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.34f).sp,
                color = foreground,
            ),
        )
    }
}

fun initialsOf(name: String): String =
    name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }

/** A list row: 56 dp minimum height, hairline divider, 38 dp avatar. */
@Composable
fun PersonRow(
    title: String,
    secondary: String? = null,
    initials: String? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    showDivider: Boolean = true,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Space.ListRow)
                .then(if (onClick != null) Modifier.clickableRow(onClick) else Modifier)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (initials != null) {
                Avatar(initials)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = SntchType.RowTitle)
                if (secondary != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(secondary, style = SntchType.Secondary)
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
        if (showDivider) Hairline()
    }
}

// ---------------------------------------------------------------------------
// Surfaces
// ---------------------------------------------------------------------------

@Composable
fun CardSurface(
    modifier: Modifier = Modifier,
    padding: Dp = Space.CardPad,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Card))
            .background(Sn.Card)
            .border(Hairline, Sn.Line, RoundedCornerShape(Radius.Card))
            .padding(padding),
        content = content,
    )
}

/** Layered window surface corresponding to the reference's .glass class. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    padding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.Card)
    Column(
        modifier.fillMaxWidth()
            .shadow(10.dp, shape, ambientColor = Sn.Forest.copy(.22f), spotColor = Sn.Forest.copy(.34f))
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(.80f), Sn.Bg.copy(.60f))))
            .border(
                1.dp,
                Brush.verticalGradient(listOf(Color.White.copy(.96f), Color.White.copy(.58f))),
                shape,
            )
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun KeyValueRow(label: String, value: String, showDivider: Boolean = true) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = SntchType.Secondary.copy(fontSize = 14.sp))
            Spacer(Modifier.width(12.dp))
            Text(
                value,
                style = SntchType.RowTitle.copy(fontSize = 14.sp),
                textAlign = TextAlign.End,
            )
        }
        if (showDivider) Hairline()
    }
}

@Composable
fun Hero(name: String, subtitle: String, avatarSize: Dp = 72.dp) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(initialsOf(name), size = avatarSize, corner = RoundedCornerShape(14.dp))
        Spacer(Modifier.height(10.dp))
        Text(name, style = SntchType.TopBarTitle)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = SntchType.Secondary)
    }
}

// ---------------------------------------------------------------------------
// Attendance
// ---------------------------------------------------------------------------

// The controller accepts present | late | absent | unmarked only.
val AttendanceCodes = listOf("P" to "present", "A" to "absent", "L" to "late")

@Composable
fun AttendancePicker(status: String?, onChange: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        AttendanceCodes.forEach { (code, value) ->
            val selected = status == value
            Box(
                Modifier
                    .size(Space.TouchTarget)
                    .clip(RoundedCornerShape(Radius.Segmented))
                    .background(if (selected) Sn.Forest else Sn.Card)
                    .border(Hairline, if (selected) Sn.Forest else Sn.Line, RoundedCornerShape(Radius.Segmented))
                    .clickableRow { onChange(if (selected) "unmarked" else value) }
                    .semantics {
                        contentDescription = if (selected) {
                            "$code ${value.replaceFirstChar { it.uppercase() }}, tap to clear"
                        } else {
                            "$code ${value.replaceFirstChar { it.uppercase() }}"
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    code,
                    style = TextStyle(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) Color.White else Sn.Muted,
                    ),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Progress and charts
// ---------------------------------------------------------------------------

/** 6 dp track, emerald fill, fully rounded, fills over 900 ms. */
@Composable
fun ProgressLine(
    progress: Float,
    left: String? = null,
    right: String? = null,
    modifier: Modifier = Modifier,
) {
    val reduce = LocalReduceMotion.current
    val clamped = progress.coerceIn(0f, 1f)
    val width by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(if (reduce) 0 else 900, easing = SntchEase),
        label = "progress",
    )
    Column(modifier.fillMaxWidth()) {
        if (left != null || right != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(left ?: "", style = SntchType.Secondary.copy(fontSize = 12.sp))
                Text(right ?: "", style = SntchType.Secondary.copy(fontSize = 12.sp))
            }
            Spacer(Modifier.height(6.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(Sn.Pale),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(width)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(Sn.Emerald),
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}

/**
 * Bar chart, 110 dp tall. Bars are emerald at 50% and the latest bar is full
 * forest. A single recorded day stays one bar wide instead of stretching into
 * a block, and the scale is always labelled.
 */
@Composable
fun WeeklyBars(
    values: List<Int?>,
    labels: List<String>,
    scaleLabel: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Text(scaleLabel, style = SntchType.Secondary.copy(fontSize = 11.sp), color = Sn.Muted)
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 10.dp
            val slots = values.size.coerceAtLeast(1)
            val barWidth = ((maxWidth - gap * (slots - 1)) / slots).coerceAtMost(56.dp)
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().height(110.dp),
                    horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    values.forEachIndexed { index, value ->
                        val reduce = LocalReduceMotion.current
                        val fraction = ((value ?: 0).coerceIn(0, 100)) / 100f
                        val anim = remember { androidx.compose.animation.core.Animatable(0f) }
                        LaunchedEffect(value, reduce) {
                            if (reduce) anim.snapTo(fraction)
                            else {
                                anim.snapTo(0f)
                                delay(index * 80L)
                                anim.animateTo(fraction, tween(800, easing = SntchEase))
                            }
                        }
                        Box(
                            Modifier.width(barWidth).fillMaxHeight(),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight(anim.value)
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(
                                        if (index == values.lastIndex) Sn.Forest
                                        else Sn.Emerald.copy(alpha = 0.5f),
                                    ),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                ) {
                    labels.forEach { label ->
                        Text(
                            label,
                            style = SntchType.Secondary.copy(fontSize = 11.sp),
                            modifier = Modifier.width(barWidth),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Answer options
// ---------------------------------------------------------------------------

@Composable
fun AnswerOption(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Card))
            .background(if (selected) Sn.AnswerSurface else Sn.Card)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Sn.Emerald else Sn.Line,
                shape = RoundedCornerShape(Radius.Card),
            )
            .clickableRow(onClick)
            .padding(14.dp),
    ) {
        Text(text, style = SntchType.Field)
    }
}

// ---------------------------------------------------------------------------
// Text fields
// ---------------------------------------------------------------------------

@Composable
fun SntchField(
    label: String?,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    singleLine: Boolean = true,
    minLines: Int = 1,
    helper: String? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onImeAction: (() -> Unit)? = null,
    /** The reference's `.search` box: pale border and 12 dp corners. */
    softBorder: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(if (softBorder) 12.dp else Radius.Input)
    Column(modifier.fillMaxWidth()) {
        if (label != null) {
            Text(label, style = SntchType.FieldLabel)
            Spacer(Modifier.height(6.dp))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (singleLine) 48.dp else 120.dp)
                .clip(shape)
                .background(Sn.Card)
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = when {
                        isError -> Sn.Danger
                        focused -> Sn.Emerald
                        softBorder -> Sn.Line
                        else -> Sn.Border
                    },
                    shape = shape,
                )
                .padding(horizontal = 14.dp, vertical = if (singleLine) 10.dp else 12.dp),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        style = SntchType.Field.copy(color = Sn.Muted),
                        maxLines = if (singleLine) 1 else minLines,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = SntchType.Field,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Sn.Forest),
                    visualTransformation = visualTransformation,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = keyboardType,
                        imeAction = imeAction,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onDone = { onImeAction?.invoke() },
                        onNext = { onImeAction?.invoke() },
                    ),
                    interactionSource = interaction,
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth()) { inner() }
                    },
                )
            }
        }
        if (helper != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                helper,
                style = SntchType.Secondary.copy(fontSize = 12.sp, color = if (isError) Sn.Danger else Sn.Muted),
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

// ---------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier =
    this.clickable(
        interactionSource = MutableInteractionSource(),
        indication = null,
        onClick = onClick,
    )

/** Buttons provide a visible keyboard focus ring and a reduced-motion-aware press scale. */
@Composable
private fun PressScaleBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    alignment: Alignment = Alignment.Center,
    focusShape: Shape = RoundedCornerShape(Radius.Control),
    content: @Composable () -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduce) 0.97f else 1f,
        animationSpec = tween(if (reduce) 0 else 180, easing = if (pressed) SntchStandardEase else SntchElasticEase),
        label = "press-scale",
    )
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(focusShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .then(
                if (focused && enabled) Modifier.border(2.dp, Sn.Forest, focusShape)
                else Modifier,
            ),
        contentAlignment = alignment,
    ) { content() }
}

/** Clip-then-fill helper: the clip must come before any paint modifier. */
private fun Modifier.buttonSurface(shape: Shape, fill: Color, stroke: Color? = null): Modifier =
    clip(shape)
        .background(fill)
        .then(if (stroke != null) Modifier.border(Hairline, stroke, shape) else Modifier)

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val shape = RoundedCornerShape(Radius.Card)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled && !loading,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Space.PrimaryButton)
            .then(
                if (enabled) {
                    Modifier.shadow(
                        7.dp,
                        shape,
                        ambientColor = Sn.Forest.copy(alpha = 0.20f),
                        spotColor = Sn.Forest.copy(alpha = 0.34f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(if (enabled) Sn.Emerald else Sn.Pale)
            .border(
                1.dp,
                if (enabled) Color.White.copy(alpha = 0.34f) else Color.Transparent,
                shape,
            ),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Color.White,
                strokeWidth = 2.dp,
            )
        } else {
            Text(
                text,
                style = SntchType.Button.copy(color = if (enabled) Sn.Ink else Sn.Muted),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    small: Boolean = false,
) {
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .then(if (small) Modifier.widthIn(min = Space.TouchTarget) else Modifier.fillMaxWidth())
            .height(if (small) Space.TouchTarget else Space.PrimaryButton)
            .buttonSurface(
                shape = RoundedCornerShape(Radius.Card),
                    fill = if (enabled) Color.White else Sn.Pale,
                stroke = Sn.Border.copy(alpha = 0.28f),
            ),
    ) {
        Text(
            text,
            style = SntchType.Button.copy(color = if (enabled) Sn.Forest else Sn.Muted, fontSize = if (small) 13.sp else 17.sp),
            modifier = Modifier.padding(horizontal = 14.dp),
        )
    }
}

@Composable
fun DestructiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .height(Space.PrimaryButton)
            .buttonSurface(
                shape = RoundedCornerShape(Radius.Card),
                fill = if (enabled) Sn.Danger else Sn.Pale,
            ),
    ) {
        Text(text, style = SntchType.Button.copy(color = if (enabled) Color.White else Sn.Muted))
    }
}

/** Small button: 44 dp tall, content width. */
@Composable
fun SmallButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ghost: Boolean = true,
) {
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(Space.TouchTarget)
            .buttonSurface(
                shape = RoundedCornerShape(Radius.Card),
                fill = when {
                    !enabled -> Sn.Pale
                    ghost -> Sn.Card
                    else -> Sn.Forest
                },
                stroke = if (ghost) Sn.Line else null,
            ),
    ) {
        Text(
            text,
            style = SntchType.Button.copy(
                color = if (!enabled) Sn.Muted else if (ghost) Sn.Ink else Color.White,
                fontSize = 13.sp,
            ),
            modifier = Modifier.padding(horizontal = 14.dp),
        )
    }
}

@Composable
fun ButtonRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

// ---------------------------------------------------------------------------
// Notice
// ---------------------------------------------------------------------------

@Composable
fun Notice(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Segmented))
            .background(Sn.WarnBg)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(text, style = SntchType.Notice)
    }
}

// ---------------------------------------------------------------------------
// Top bar
// ---------------------------------------------------------------------------

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().height(Space.TopBarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            PressScaleBox(
                onClick = onBack,
                modifier = Modifier
                    .size(Space.TouchTarget)
                    .buttonSurface(
                        shape = RoundedCornerShape(Radius.Control),
                        fill = Sn.Card,
                        stroke = Sn.Line,
                    ),
            ) {
                Icon(SnIcons.ChevronLeft, contentDescription = "Back", tint = Sn.Forest, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        Text(title, style = SntchType.TopBarTitle, modifier = Modifier.weight(1f), maxLines = 1)
        if (trailing != null) trailing()
    }
}

// ---------------------------------------------------------------------------
// Tab bar
// ---------------------------------------------------------------------------

data class TabItem(
    val route: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

@Composable
fun SntchTabBar(
    items: List<TabItem>,
    currentRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduce = LocalReduceMotion.current
    var dockEntered by remember { mutableStateOf(reduce) }
    LaunchedEffect(reduce) {
        if (!reduce) delay(300)
        dockEntered = true
    }
    val dockY by androidx.compose.animation.core.animateDpAsState(
        if (dockEntered || reduce) 0.dp else 28.dp,
        if (reduce) androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring(0.9303f, 260f),
        label = "dock-arrival",
    )
    val activeIndex = items.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 26.dp)
            .offset(y = dockY)
            .shadow(18.dp, RoundedCornerShape(50), ambientColor = Sn.Forest.copy(alpha = 0.16f))
            .clip(RoundedCornerShape(50))
            .background(Brush.verticalGradient(listOf(Color.White.copy(.94f), Sn.Bg.copy(.84f))))
            .border(1.dp, Color.White.copy(.9f), RoundedCornerShape(50))
            .padding(6.dp),
    ) {
        val itemWidth = maxWidth / items.size.coerceAtLeast(1)
        val indicatorPosition by androidx.compose.animation.core.animateDpAsState(
            targetValue = itemWidth * activeIndex,
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = 0.9303f,
                stiffness = 260f,
                visibilityThreshold = 0.5.dp,
            ).let { if (reduce) androidx.compose.animation.core.snap() else it },
            label = "dock-indicator",
        )
        Box(
            Modifier
                .offset(x = indicatorPosition)
                .width(itemWidth)
                .height(54.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(.85f))
                .border(1.dp, Sn.Emerald.copy(.60f), RoundedCornerShape(50)),
        )
        Row(
            Modifier.fillMaxWidth().height(54.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val active = item.route == currentRoute
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .semantics { selected = active }
                        .clickableRow { onSelect(item.route) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        item.icon,
                        contentDescription = null,
                        tint = if (active) Sn.Ink else Sn.Forest,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        item.label,
                        style = SntchType.TabLabel.copy(color = if (active) Sn.Ink else Sn.Forest),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// States
// ---------------------------------------------------------------------------

@Composable
fun LoadingState(label: String = "Loading from the controller…") {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = Sn.Emerald, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(14.dp))
        Text(label, style = SntchType.Secondary)
    }
}

@Composable
fun EmptyState(title: String, body: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = SntchType.RowTitle)
        Spacer(Modifier.height(6.dp))
        Text(body, style = SntchType.Secondary, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(14.dp))
            SmallButton(actionLabel, onAction)
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp)) {
        Notice(message)
        if (onRetry != null) {
            Spacer(Modifier.height(12.dp))
            SmallButton("Retry", onRetry)
        }
    }
}

// ---------------------------------------------------------------------------
// Sheet
// ---------------------------------------------------------------------------

/**
 * Screenshot-only alternative to a platform dialog window. Keeping the overlay
 * in the activity composition lets Robolectric capture the scrim and sheet
 * together with the screen behind them. Production defaults to a real dialog.
 */
val LocalInlineDialogForScreenshot = compositionLocalOf { false }

/**
 * Bottom sheet: white, 24 dp top corners, 400 ms rise, 220 ms scrim fade.
 * Actions stack full width inside the sheet body.
 */
@Composable
fun SntchSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduce = LocalReduceMotion.current
    val sheet = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    sheet.targetState = visible
    if (!visible && !sheet.currentState && sheet.isIdle) return
    val dismiss by androidx.compose.runtime.rememberUpdatedState(onDismiss)
    var dragPx by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            dragPx = 0f
            dragging = false
        }
    }

    val overlay: @Composable () -> Unit = {
        val view = androidx.compose.ui.platform.LocalView.current
        androidx.compose.runtime.SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        }
        SheetOverlayContent(
            sheet = sheet,
            visible = visible,
            dismiss = dismiss,
            reduce = reduce,
            dragPx = dragPx,
            dragging = dragging,
            onDragPxChange = { dragPx = it },
            onDraggingChange = { dragging = it },
            content = content,
        )
    }
    if (LocalInlineDialogForScreenshot.current) {
        Box(Modifier.fillMaxSize()) { overlay() }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            overlay()
        }
    }
}

@Composable
private fun SheetOverlayContent(
    sheet: MutableTransitionState<Boolean>,
    visible: Boolean,
    dismiss: () -> Unit,
    reduce: Boolean,
    dragPx: Float,
    dragging: Boolean,
    onDragPxChange: (Float) -> Unit,
    onDraggingChange: (Boolean) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dim by animateFloatAsState(
        if (visible) 1f else 0f,
        tween(if (reduce) 0 else 180),
        label = "sheet-scrim",
    )
    val drag by animateFloatAsState(
        if (dragging) dragPx else 0f,
        if (dragging || reduce) androidx.compose.animation.core.snap()
        else androidx.compose.animation.core.spring(1.01f, 220f),
        label = "sheet-drag",
    )
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .background(Sn.Scrim.copy(alpha = Sn.Scrim.alpha * dim))
                .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close sheet") { dismiss() },
        )
        AnimatedVisibility(
            visibleState = sheet,
            enter = slideInVertically(
                if (reduce) androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring(1.01f, 220f),
            ) { it },
            exit = slideOutVertically(
                if (reduce) androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring(0.84f, 320f),
            ) { it },
            modifier = Modifier.align(Alignment.BottomCenter).imePadding(),
        ) {
            val shape = RoundedCornerShape(topStart = Radius.Sheet, topEnd = Radius.Sheet)
            Column(
                Modifier.fillMaxWidth().fillMaxHeight(.8f)
                    .offset { IntOffset(0, drag.toInt()) }
                    .wrapContentHeight(Alignment.Bottom)
                    .shadow(12.dp, shape)
                    .clip(shape)
                    .background(Sn.Bg)
                    .navigationBarsPadding(),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(26.dp)
                        .then(if (reduce) Modifier else Modifier.pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { onDraggingChange(true) },
                                onDragCancel = { onDraggingChange(false); onDragPxChange(0f) },
                                onDragEnd = {
                                    if (dragPx > 90.dp.toPx()) dismiss()
                                    onDraggingChange(false)
                                    onDragPxChange(0f)
                                },
                            ) { change, amount ->
                                change.consume()
                                onDragPxChange((dragPx + amount).coerceAtLeast(0f))
                            }
                        }),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(40.dp, 5.dp).clip(CircleShape).background(Sn.Border.copy(.3f)))
                }
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, bottom = 34.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun ConfirmSheet(
    visible: Boolean,
    title: String,
    message: String,
    confirmLabel: String,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    SntchSheet(visible, onDismiss) {
        Text(title, style = SntchType.SheetTitle)
        Spacer(Modifier.height(6.dp))
        Text(message, style = SntchType.Subtitle)
        Spacer(Modifier.height(18.dp))
        if (destructive) {
            DestructiveButton(confirmLabel, onClick = onConfirm)
        } else {
            PrimaryButton(confirmLabel, onClick = onConfirm)
        }
        Spacer(Modifier.height(10.dp))
        GhostButton("Cancel", onClick = onDismiss)
    }
}

// ---------------------------------------------------------------------------
// Toast
// ---------------------------------------------------------------------------

class ToastState {
    var message by mutableStateOf<String?>(null)
        private set
    var token by mutableIntStateOf(0)
        private set

    fun show(text: String) {
        message = text
        token++
    }

    fun clear() {
        message = null
    }
}

@Composable
fun rememberToastState(): ToastState = remember { ToastState() }

@Composable
fun ToastHost(state: ToastState, bottomPadding: Dp) {
    val message = state.message
    LaunchedEffect(state.token) {
        if (message != null) {
            delay(1900)
            state.clear()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = message != null,
            enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 3 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 3 },
        ) {
            Box(
                Modifier
                    .padding(start = 24.dp, end = 24.dp, bottom = bottomPadding)
                    .clip(RoundedCornerShape(Radius.Toast))
                    .background(Sn.Ink)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(message.orEmpty(), style = SntchType.Toast)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Connection
// ---------------------------------------------------------------------------

@Composable
fun ConnectionCard(state: ConnectionUi, onRetry: (() -> Unit)? = null) {
    GlassSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        when (state.kind) {
                            ConnectionKind.Connected -> Sn.Forest
                            ConnectionKind.Reconnecting -> Sn.WarnText
                            ConnectionKind.Offline -> Sn.Danger
                        },
                    ),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(state.title, style = SntchType.RowTitle)
                Spacer(Modifier.height(2.dp))
                Text(state.detail, style = SntchType.Secondary)
            }
            if (onRetry != null && state.retryLabel != null) {
                SmallButton(state.retryLabel, onRetry)
            }
        }
    }
}

enum class ConnectionKind { Connected, Reconnecting, Offline }

data class ConnectionUi(
    val kind: ConnectionKind,
    val title: String,
    val detail: String,
    val retryLabel: String? = if (kind == ConnectionKind.Connected) null else "Retry",
)

// ---------------------------------------------------------------------------
// Mascot
// ---------------------------------------------------------------------------

@Composable
fun Mascot(size: Dp = 140.dp) {
    androidx.compose.foundation.Image(
        painter = painterResource(R.drawable.sntch_launcher_mascot),
        contentDescription = null,
        modifier = Modifier.size(size),
    )
}

// ---------------------------------------------------------------------------
// Screen width helper (prototype comparisons are at 375 dp)
// ---------------------------------------------------------------------------

@Composable
fun screenWidthDp(): Int = LocalConfiguration.current.screenWidthDp

@Composable
fun pxPerDp(): Float = LocalDensity.current.density

// ---------------------------------------------------------------------------
// Lazy helpers
// ---------------------------------------------------------------------------

fun LazyListScope.itemRise(index: Int, content: @Composable () -> Unit) {
    item { RiseIn(index) { content() } }
}

internal val ScreenContentPadding = PaddingValues(
    start = Space.Side,
    end = Space.Side,
    top = 8.dp,
    bottom = Space.BottomWithTabs,
)

@Composable
internal fun LazyScreen(contentPadding: PaddingValues = ScreenContentPadding, content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().background(Bg),
        contentPadding = contentPadding,
        content = content,
    )
}

// ---------------------------------------------------------------------------
// Segmented control, error text, footer
// ---------------------------------------------------------------------------

/** Two-or-more segment control: 10 dp corners, forest selected segment. */
@Composable
fun SegmentedControl(items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(Space.TouchTarget)
                    .clip(RoundedCornerShape(Radius.Segmented))
                    .background(if (active) Sn.Forest else Sn.Card)
                    .border(
                        Hairline,
                        if (active) Sn.Forest else Sn.Line,
                        RoundedCornerShape(Radius.Segmented),
                    )
                    .clickableRow { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = SntchType.Secondary.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) Color.White else Sn.Muted,
                    ),
                )
            }
        }
    }
}

/** Inline form error, 12 sp destructive text with a stable slot. */
@Composable
fun ErrorText(message: String?) {
    Text(
        message.orEmpty(),
        style = SntchType.Secondary.copy(color = Sn.Danger, fontSize = 12.sp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 18.dp).padding(bottom = 8.dp),
    )
}

/** Footer used by the splash and access screens. */
@Composable
fun FooterLine(text: String) {
    Text(
        text,
        style = SntchType.Secondary.copy(fontSize = 11.sp),
        modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
        textAlign = TextAlign.Center,
    )
}
