/**
 * Tab Academy (L01): katalog literasi keuangan dengan lencana Pratinjau animasi dan progres dinamis.
 */
package com.cashflow.app.ui.screens.academy

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.ui.components.AcademyCoverIllustration
import com.cashflow.app.ui.components.AppWaveLogo
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonProgressTrack
import com.cashflow.app.ui.preview.LessonIconKind
import com.cashflow.app.ui.preview.PreviewLesson
import com.cashflow.app.ui.theme.LagoonColors

@Composable
fun AcademyTabScreen(
    lessons: List<PreviewLesson>,
    completedLessonIds: Set<Int>,
    scrollState: ScrollState = rememberScrollState(),
    onLessonClick: (PreviewLesson) -> Unit,
    onPracticeWithAgent: () -> Unit,
    modifier: Modifier = Modifier
) {
    val completedCount = lessons.count { it.id in completedLessonIds }
    val totalCount = lessons.size.coerceAtLeast(1)
    val progressPercent = (completedCount * 100) / totalCount
    val leadLesson = lessons.firstOrNull()
    val nextLessons = if (lessons.size > 1) lessons.drop(1) else emptyList()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LagoonColors.Background)
            .verticalScroll(scrollState)
            .padding(horizontal = 22.dp, vertical = 8.dp)
    ) {
        if (leadLesson != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.8f)
                    .clip(RoundedCornerShape(21.dp))
                    .background(LagoonColors.LessonBgBlue)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Putar ${leadLesson.title}",
                        onClick = { onLessonClick(leadLesson) }
                    )
            ) {
                AcademyCoverIllustration(modifier = Modifier.matchParentSize())
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(58.dp)
                        .shadow(elevation = 6.dp, shape = CircleShape)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        tint = LagoonColors.Ink,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(LagoonColors.DurationBackdrop)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = leadLesson.durationLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(17.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(LagoonColors.NavActivePill)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = stringResource(R.string.academy_animation_preview_badge),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = LagoonColors.NavActiveIcon
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = leadLesson.title,
                style = MaterialTheme.typography.headlineSmall,
                color = LagoonColors.Ink
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "$completedCount dari $totalCount pelajaran",
                style = MaterialTheme.typography.bodySmall,
                color = LagoonColors.Muted
            )
            Spacer(modifier = Modifier.height(11.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                LagoonProgressTrack(
                    progressFraction = progressPercent / 100f,
                    height = 8.dp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$progressPercent%",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = LagoonColors.Muted
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            LagoonPrimaryButton(
                text = stringResource(R.string.academy_try_with_agent),
                onClick = onPracticeWithAgent,
                leadingContent = {
                    AppWaveLogo(color = Color.White, width = 28.dp, strokeWidthFactor = 5.4f)
                }
            )
        }

        if (nextLessons.isNotEmpty()) {
            Spacer(modifier = Modifier.height(27.dp))
            Text(
                text = "Berikutnya",
                style = MaterialTheme.typography.titleMedium,
                color = LagoonColors.Ink
            )
            Spacer(modifier = Modifier.height(13.dp))
            HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)

            nextLessons.forEach { lesson ->
                val done = lesson.id in completedLessonIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 76.dp)
                        .clickable(role = Role.Button, onClick = { onLessonClick(lesson) })
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(66.dp)
                            .height(55.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(lesson.backgroundColor),
                        contentAlignment = Alignment.Center
                    ) {
                        when (lesson.iconKind) {
                            LessonIconKind.MONEY -> Icon(
                                imageVector = Icons.Outlined.Payments,
                                contentDescription = null,
                                tint = LagoonColors.NavActiveIcon,
                                modifier = Modifier.size(28.dp)
                            )
                            LessonIconKind.SHIELD -> Icon(
                                imageVector = Icons.Outlined.Shield,
                                contentDescription = null,
                                tint = LagoonColors.NavActiveIcon,
                                modifier = Modifier.size(28.dp)
                            )
                            LessonIconKind.CART -> Icon(
                                imageVector = Icons.Outlined.ShoppingCart,
                                contentDescription = null,
                                tint = LagoonColors.NavActiveIcon,
                                modifier = Modifier.size(28.dp)
                            )
                            LessonIconKind.AGENT -> AppWaveLogo(
                                color = LagoonColors.NavActiveIcon,
                                width = 34.dp
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = lesson.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = LagoonColors.Ink
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (done) "Selesai" else lesson.durationLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = LagoonColors.Muted
                        )
                    }

                    Icon(
                        imageVector = if (done) Icons.Outlined.Check else Icons.Outlined.PlayCircle,
                        contentDescription = null,
                        tint = if (done) LagoonColors.Primary else LagoonColors.Ink,
                        modifier = Modifier.size(22.dp)
                    )
                }
                HorizontalDivider(color = LagoonColors.Line, thickness = 1.dp)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
