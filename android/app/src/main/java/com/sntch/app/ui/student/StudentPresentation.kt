package com.sntch.app.ui.student

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.design.Sn
import com.sntch.app.design.SntchType
import com.sntch.app.design.initialsOf

internal val StudentHelp
    get() = SntchType.Secondary.copy(fontSize = 14.sp, lineHeight = 19.6.sp, color = Color(0xFF2D5B4E))
internal val StudentHeading
    get() = SntchType.PageTitle.copy(letterSpacing = 0.sp, fontSize = 28.sp, lineHeight = 32.2.sp)
internal val StudentPrompt
    get() = StudentHeading.copy(fontSize = 22.sp, lineHeight = 26.4.sp)
private val StudentRowText
    get() = SntchType.Field.copy(fontSize = 17.sp, lineHeight = 21.sp, color = Sn.Ink, fontWeight = FontWeight.Medium)

@Composable
internal fun StudentView(
    bottom: Dp = 120.dp,
    /**
     * The reference pins the primary action above the home indicator while the
     * body scrolls. Compose cannot expand a weight inside a scrolling column,
     * so the action is rendered outside the scroll area instead.
     */
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Sn.Bg)) {
        Column(
            Modifier.fillMaxWidth().weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 20.dp,
                    top = 8.dp,
                    end = 20.dp,
                    bottom = if (footer == null) bottom else 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
        if (footer != null) {
            Box(
                Modifier.fillMaxWidth().background(Sn.Bg)
                    .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
            ) { footer() }
        }
    }
}

@Composable
internal fun StudentHeader(title: String, subtitle: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = StudentHeading)
        if (subtitle != null) Text(subtitle, style = StudentHelp)
    }
}

@Composable
internal fun StudentTop(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onBack).padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("Back", style = StudentRowText.copy(fontSize = 16.sp, color = Sn.Forest))
        }
        Text(title, style = StudentRowText.copy(fontSize = 16.sp))
    }
}

@Composable
internal fun StudentSection(title: String) {
    Text(title, Modifier.padding(top = 6.dp), style = StudentHelp.copy(
        fontSize = 15.sp, lineHeight = 18.sp, color = Sn.Forest, fontWeight = FontWeight.Bold,
    ))
}

@Composable
internal fun StudentAvatar(name: String, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFF34D399), Sn.Forest)))
            .clickable(onClickLabel = "Open student profile", role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(initialsOf(name).ifBlank { "S" }, style = StudentPrompt.copy(fontSize = 20.sp, color = Sn.Bg))
    }
}

@Composable
internal fun StudentList(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Sn.Card).border(1.dp, Sn.Pale, shape),
        content = content,
    )
}

@Composable
internal fun StudentRow(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    divider: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFD1F5E6)))
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .then(if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = StudentRowText)
            if (subtitle != null) Text(subtitle, style = StudentHelp)
        }
        if (value != null || onClick != null) {
            Text(
                value ?: "›",
                Modifier.weight(1f, fill = false).padding(start = 12.dp),
                style = StudentRowText.copy(fontSize = if (value == null) 20.sp else 15.sp),
                textAlign = TextAlign.End,
                maxLines = 2,
            )
        }
    }
}

@Composable
internal fun StudentEmpty(title: String, message: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 8.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 300.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = StudentPrompt, textAlign = TextAlign.Center)
            Text(message, style = StudentHelp.copy(fontSize = 16.sp, lineHeight = 22.4.sp), textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun StudentChoice(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(Sn.Card)
            .border(1.dp, Sn.Pale, shape).selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(13.dp).border(1.dp, if (selected) Sn.Forest else Color(0xFF767676), CircleShape),
            contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(7.dp).background(Sn.Forest, CircleShape))
        }
        Text(text, style = StudentRowText)
    }
}

@Composable
internal fun StudentAction(
    label: String,
    icon: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).background(Sn.Card).border(1.dp, Sn.Pale, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val path = androidx.compose.runtime.remember(icon) { PathParser().parsePathString(icon).toPath() }
        Canvas(Modifier.size(24.dp)) {
            scale(size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                drawPath(path, Sn.Forest, style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Text(label, style = StudentHelp.copy(color = Sn.Forest), textAlign = TextAlign.Center)
    }
}

@Composable
internal fun StudentProgress(count: Int, index: Int) {
    val segments = count.coerceIn(1, 30)
    val filled = ((index + 1).toFloat() / count.coerceAtLeast(1) * segments)
        .let { kotlin.math.ceil(it).toInt() }
    Row(
        Modifier.fillMaxWidth().height(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(segments) { step ->
            Box(
                Modifier.weight(1f).height(4.dp)
                    .background(if (step < filled) Sn.Emerald else Sn.Pale, RoundedCornerShape(2.dp)),
            )
        }
    }
}
