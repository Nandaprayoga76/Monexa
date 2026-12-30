/**
 * Pemutar storyboard animasi Academy (L02) dengan takarir, transkrip, Reduce Motion, dan latihan koin F01.
 */
package com.cashflow.app.ui.screens.academy

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cashflow.app.R
import com.cashflow.app.ui.components.LagoonDetailRow
import com.cashflow.app.ui.components.LagoonNoticeBanner
import com.cashflow.app.ui.components.LagoonPrimaryButton
import com.cashflow.app.ui.components.LagoonSecondaryButton
import com.cashflow.app.ui.preview.PreviewLesson
import com.cashflow.app.ui.theme.LagoonColors
import kotlinx.coroutines.delay

private const val SECONDS_PER_FRAME = 4
private const val F01_CORRECT_ANSWER = 50_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AcademyPlayerSheet(
    lesson: PreviewLesson,
    onMarkCompleted: (Int) -> Unit,
    onPracticeWithAgent: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val systemReduceMotion = remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        }.getOrDefault(1f)
        scale == 0f
    }
    val totalSeconds = (lesson.frames.size * SECONDS_PER_FRAME).coerceAtLeast(SECONDS_PER_FRAME)
    var positionSec by remember(lesson.id) { mutableIntStateOf(0) }
    var isPlaying by remember(lesson.id) { mutableStateOf(false) }
    var showCaptions by remember(lesson.id) { mutableStateOf(true) }
    var showTranscript by remember(lesson.id) { mutableStateOf(false) }
    var reduceMotion by remember(lesson.id) { mutableStateOf(systemReduceMotion) }
    var selectedAnswerRp by remember(lesson.id) { mutableStateOf<Long?>(null) }

    LaunchedEffect(isPlaying, positionSec, totalSeconds) {
        if (!isPlaying) return@LaunchedEffect
        if (positionSec >= totalSeconds) {
            isPlaying = false
            onMarkCompleted(lesson.id)
            return@LaunchedEffect
        }
        delay(1_000L)
        positionSec = (positionSec + 1).coerceAtMost(totalSeconds)
        if (positionSec >= totalSeconds) {
            isPlaying = false
            onMarkCompleted(lesson.id)
        }
    }

    val frameIdx = (positionSec / SECONDS_PER_FRAME).coerceIn(0, (lesson.frames.size - 1).coerceAtLeast(0))
    val currentFrame = lesson.frames.getOrNull(frameIdx)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = LagoonColors.ElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
            Text(
                text = lesson.title,
                style = MaterialTheme.typography.headlineSmall,
                color = LagoonColors.Ink
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(lesson.backgroundColor)
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                if (currentFrame != null) {
                    val frameContent: @Composable (Int) -> Unit = { idx ->
                        val f = lesson.frames.getOrNull(idx) ?: currentFrame
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Adegan ${idx + 1}/${lesson.frames.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = LagoonColors.NavActiveIcon
                            )
                            Text(
                                text = f.headline,
                                style = MaterialTheme.typography.headlineSmall,
                                color = LagoonColors.Ink
                            )
                            if (showCaptions) {
                                Text(
                                    text = f.body,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LagoonColors.Ink
                                )
                            }
                        }
                    }
                    if (reduceMotion) {
                        frameContent(frameIdx)
                    } else {
                        AnimatedContent(
                            targetState = frameIdx,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "academy_frame"
                        ) { idx ->
                            frameContent(idx)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = {
                            if (positionSec >= totalSeconds) positionSec = 0
                            isPlaying = !isPlaying
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (isPlaying) "Jeda" else "Putar",
                            tint = LagoonColors.Primary
                        )
                    }
                    IconButton(
                        onClick = {
                            positionSec = 0
                            isPlaying = true
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Replay,
                            contentDescription = "Ulangi",
                            tint = LagoonColors.Ink
                        )
                    }
                    IconButton(
                        onClick = { showCaptions = !showCaptions },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ClosedCaption,
                            contentDescription = "Takarir",
                            tint = if (showCaptions) LagoonColors.Primary else LagoonColors.Muted
                        )
                    }
                }
                Text(
                    text = "${formatDuration(positionSec)} / ${formatDuration(totalSeconds)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = LagoonColors.Muted
                )
            }

            Slider(
                value = positionSec.toFloat(),
                onValueChange = { positionSec = it.toInt().coerceIn(0, totalSeconds) },
                valueRange = 0f..totalSeconds.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = LagoonColors.Primary,
                    activeTrackColor = LagoonColors.Primary
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.academy_reduce_motion),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LagoonColors.Ink
                )
                Switch(
                    checked = reduceMotion,
                    onCheckedChange = { reduceMotion = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = LagoonColors.Primary)
                )
            }

            Text(
                text = if (showTranscript) "Sembunyikan transkrip" else stringResource(R.string.academy_transcript_title),
                style = MaterialTheme.typography.labelLarge,
                color = LagoonColors.LinkText,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = { showTranscript = !showTranscript })
                    .padding(vertical = 4.dp)
            )
            if (showTranscript) {
                lesson.frames.forEachIndexed { idx, frame ->
                    LagoonDetailRow("${idx + 1}. ${frame.headline}", frame.body)
                }
            }

            if (lesson.id == 0) {
                Spacer(modifier = Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LagoonColors.CardWhite)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.academy_exercise_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = LagoonColors.Ink
                    )
                    Text(
                        text = "Saldo awal Rp500.000 → Sewa besok Rp350.000 + Cadangan Rp100.000.",
                        style = MaterialTheme.typography.bodySmall,
                        color = LagoonColors.Muted
                    )
                    Text(
                        text = stringResource(R.string.academy_exercise_question),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = LagoonColors.Ink
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(200_000L, 150_000L, 50_000L).forEach { optRp ->
                            val label = when (optRp) {
                                200_000L -> "Rp200rb"
                                150_000L -> "Rp150rb"
                                else -> "Rp50rb"
                            }
                            val picked = selectedAnswerRp == optRp
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (picked) LagoonColors.Primary else LagoonColors.ChipSurface)
                                    .clickable(
                                        role = Role.Button,
                                        onClick = {
                                            selectedAnswerRp = optRp
                                            if (optRp == F01_CORRECT_ANSWER) onMarkCompleted(lesson.id)
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (picked) Color.White else LagoonColors.Ink
                                )
                            }
                        }
                    }
                    selectedAnswerRp?.let { ans ->
                        val isCorrect = ans == F01_CORRECT_ANSWER
                        LagoonNoticeBanner(
                            text = stringResource(
                                if (isCorrect) R.string.academy_exercise_correct
                                else R.string.academy_exercise_wrong
                            ),
                            isDanger = !isCorrect
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            LagoonPrimaryButton(
                text = stringResource(R.string.academy_try_with_agent),
                onClick = onPracticeWithAgent
            )
            LagoonSecondaryButton(
                text = stringResource(R.string.action_close),
                onClick = onDismiss
            )
        }
    }
}

private fun formatDuration(totalSeconds: Int): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "%02d:%02d".format(mins, secs)
}
