package com.sntch.app.ui.teacher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.design.GlassSurface
import com.sntch.app.design.PrimaryButton
import com.sntch.app.design.Radius
import com.sntch.app.design.Space
import com.sntch.app.design.Sn
import com.sntch.app.design.SntchType

/** The reference .list has one border around its rows, with no padding around each divider. */
@Composable
internal fun TeacherReferenceList(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Radius.List)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Color.White).border(1.dp, Sn.Pale, shape),
        content = content,
    )
}

@Composable
internal fun TeacherReferenceRow(
    title: String,
    subtitle: String? = null,
    divider: Boolean = false,
    onClick: (() -> Unit)? = null,
    end: @Composable (() -> Unit)? = null,
) {
    if (divider) Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFD1F5E6)))
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = Space.ListRow).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = SntchType.RowTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium))
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = SntchType.Secondary)
        }
        if (end != null) end()
        else if (onClick != null) Text("›", style = SntchType.RowTitle.copy(fontSize = 20.sp))
    }
}

@Composable
internal fun TeacherConnectionHero(
    connected: Boolean,
    title: String,
    description: String,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    GlassSurface(padding = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.size(18.dp)
                        .background(if (connected) Sn.Emerald.copy(alpha = 0.20f) else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(10.dp).background(if (connected) Sn.Emerald else Color(0xFF7C8F89), CircleShape))
                }
                Text(title, style = SntchType.RowTitle.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold))
            }
            Text(description, style = SntchType.Secondary)
            PrimaryButton(buttonLabel, onClick = onClick)
        }
    }
}

@Composable
internal fun RowScope.TeacherQuickAction(label: String, icon: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.weight(1f).clip(shape).background(Color.White).border(1.dp, Sn.Pale, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TeacherOutline(icon)
        Text(label, style = SntchType.Secondary.copy(fontWeight = FontWeight.Medium, color = Sn.Forest), textAlign = TextAlign.Center)
    }
}

@Composable
internal fun TeacherOutline(pathData: String, modifier: Modifier = Modifier) {
    val path = remember(pathData) { PathParser().parsePathString(pathData).toPath() }
    Canvas(modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, Sn.Forest, style = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
