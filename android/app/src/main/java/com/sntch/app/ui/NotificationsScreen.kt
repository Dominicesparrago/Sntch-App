package com.sntch.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sntch.app.data.NotificationEntity
import com.sntch.app.design.EmptyState
import com.sntch.app.design.ScreenColumn
import com.sntch.app.design.ScreenHeading
import com.sntch.app.design.SmallButton
import com.sntch.app.design.SntchType
import com.sntch.app.design.Sn
import com.sntch.app.design.TopBar

/**
 * The approved reference's notification centre: back, a "Notifications" heading
 * with an unread summary, "Mark all as read", and one row per notification with
 * an unread dot and relative time. Records are Room-backed and derived from
 * controller state, so an empty list means no academic events, not a missing
 * feature.
 */
@Composable
fun NotificationCenterScreen(
    notifications: List<NotificationEntity>,
    unread: Int,
    onBack: () -> Unit,
    onOpen: (NotificationEntity) -> Unit,
    onMarkAllRead: () -> Unit,
) {
    ScreenColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TopBar("", onBack)
        ScreenHeading(
            "Notifications",
            if (unread > 0) "$unread unread" else "You are up to date",
        )
        if (notifications.isEmpty()) {
            EmptyState(
                "No notifications yet",
                "Join requests, approvals, assignments, submissions and results show up here.",
            )
        } else {
            if (unread > 0) {
                SmallButton("Mark all as read", onClick = onMarkAllRead)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Sn.Card)
                    .border(1.dp, Sn.Pale, RoundedCornerShape(12.dp)),
            ) {
                notifications.forEachIndexed { index, note ->
                    NotificationRow(note, divider = index > 0) { onOpen(note) }
                }
            }
            Text(
                "Notifications are kept on this device and checked again the next time the controller is reachable.",
                style = SntchType.Secondary.copy(fontSize = 12.sp),
            )
        }
    }
}

@Composable
private fun NotificationRow(note: NotificationEntity, divider: Boolean, onClick: () -> Unit) {
    if (divider) Box(Modifier.fillMaxWidth().height(1.dp).background(Sn.Pale))
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = buildString {
                    if (!note.read) append("Unread. ")
                    append(note.text)
                    append(". ")
                    append(relativeTime(note.atMs))
                }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (!note.read) {
            Box(
                Modifier.padding(top = 6.dp).size(8.dp).background(Sn.Emerald, CircleShape),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                note.text,
                style = SntchType.Field.copy(
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    color = Sn.Ink,
                    fontWeight = if (note.read) androidx.compose.ui.text.font.FontWeight.Normal
                    else androidx.compose.ui.text.font.FontWeight.Medium,
                ),
            )
            Text(
                relativeTime(note.atMs),
                style = SntchType.Secondary.copy(fontSize = 12.sp, textAlign = TextAlign.Start),
            )
        }
    }
}
