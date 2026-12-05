package be.nostu.android.ui.components

import androidx.compose.ui.res.stringResource
import be.nostu.android.R

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import be.nostu.android.core.nostr.TrustScoreDetail
import java.text.DateFormat
import java.util.Date

private val TrustGreen = Color(0xFF22C55E)   // tailwind green-500 (>= 70%)
private val TrustYellow = Color(0xFFEAB308)  // tailwind yellow-500 (>= 40%)
private val TrustRed = Color(0xFFEF4444)     // tailwind red-500 (< 40%)

private val LevelPurple = Color(0xFFA855F7)  // Grandmaster (>= 90%)
private val LevelAmber = Color(0xFFF59E0B)   // Master (>= 75%)
private val LevelBlue = Color(0xFF3B82F6)    // Adept (>= 50%)

private data class TrustVisual(val label: Int, val color: Color)
private data class UserLevelVisual(val name: Int, val color: Color)

private fun trustVisual(score: Double): TrustVisual = when {
    score >= 0.7 -> TrustVisual(R.string.trust_high, TrustGreen)
    score >= 0.4 -> TrustVisual(R.string.trust_medium, TrustYellow)
    else -> TrustVisual(R.string.trust_low, TrustRed)
}

private fun userLevelVisual(globalScore: Double, mutedColor: Color): UserLevelVisual = when {
    globalScore >= 0.9 -> UserLevelVisual(R.string.trust_grandmaster, LevelPurple)
    globalScore >= 0.75 -> UserLevelVisual(R.string.trust_master, LevelAmber)
    globalScore >= 0.5 -> UserLevelVisual(R.string.trust_adept, LevelBlue)
    globalScore >= 0.2 -> UserLevelVisual(R.string.trust_apprentice, TrustGreen)
    else -> UserLevelVisual(R.string.trust_novice, mutedColor)
}

/**
 * Clickable Trust Score Shield badge matching NosTube Web's `TrustBadgeDisplay`.
 * Green (>= 70%), Yellow (>= 40%), Red + "Low" (< 40%). Tapping opens [TrustScoreDialog].
 */
@Composable
fun TrustBadge(
    detail: TrustScoreDetail?,
    scorePercent: Int? = detail?.percentage,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val resolvedScore = detail?.score ?: scorePercent?.let { it / 100.0 } ?: return
    val resolvedDetail = detail ?: TrustScoreDetail(score = resolvedScore)
    val trust = trustVisual(resolvedScore)
    val isLow = trust.label == R.string.trust_low
    var dialogOpen by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { dialogOpen = true }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Shield,
            contentDescription = stringResource(R.string.trust_accessibility, stringResource(trust.label), resolvedDetail.percentage),
            tint = trust.color,
            modifier = Modifier.size(14.dp),
        )
        if (isLow && !compact) {
            Text(
                text = stringResource(R.string.trust_low),
                style = MaterialTheme.typography.labelSmall,
                color = trust.color,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    if (dialogOpen) {
        TrustScoreDialog(
            detail = resolvedDetail,
            onDismiss = { dialogOpen = false },
        )
    }
}

/**
 * Detailed Trust Score breakdown dialog matching NosTube Web's `TrustScoreDialog`:
 * Overall score + label, explanation, NosTube User Level card with 5-tier bar,
 * and expandable Details (social distance metrics + validator bars).
 */
@Composable
fun TrustScoreDialog(
    detail: TrustScoreDetail,
    onDismiss: () -> Unit,
) {
    val trust = trustVisual(detail.score)
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    var detailsExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = trust.color, modifier = Modifier.size(22.dp))
                Text(stringResource(R.string.trust_score_details), style = MaterialTheme.typography.titleMedium)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Overall score header
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = trust.color, modifier = Modifier.size(28.dp))
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${detail.percentage}%",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.trust_label, stringResource(trust.label)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = trust.color,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.trust_explanation),
                    style = MaterialTheme.typography.bodySmall,
                    color = mutedColor,
                )

                // NosTube User Level card
                val globalScore = detail.globalScore
                if (globalScore != null) {
                    val level = userLevelVisual(globalScore, mutedColor)
                    val globalPct = (globalScore * 100.0).toInt().coerceIn(0, 100)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.MilitaryTech, contentDescription = null, tint = level.color, modifier = Modifier.size(20.dp))
                                Text(stringResource(level.name), style = MaterialTheme.typography.titleSmall, color = level.color, fontWeight = FontWeight.Bold)
                            }
                            Text("$globalPct%", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = mutedColor)
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth((globalPct / 100f).coerceIn(0f, 1f))
                                    .clip(CircleShape)
                                    .background(level.color),
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf(R.string.trust_novice, R.string.trust_apprentice, R.string.trust_adept, R.string.trust_master, R.string.trust_gm).forEach { tier ->
                                Text(stringResource(tier), fontSize = 10.sp, color = mutedColor)
                            }
                        }

                        val penalty = detail.reportPenalty
                        if (penalty != null && penalty < 1.0) {
                            Text(
                                text = stringResource(R.string.trust_report_penalty, penalty),
                                style = MaterialTheme.typography.labelSmall,
                                color = TrustRed,
                            )
                        }
                    }
                }

                // Expandable Details section
                val hasExtra = detail.validators.isNotEmpty() || detail.socialDistance != null
                if (hasExtra) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { detailsExpanded = !detailsExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (detailsExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = mutedColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(stringResource(R.string.trust_details), style = MaterialTheme.typography.labelMedium, color = mutedColor)
                    }

                    if (detailsExpanded) {
                        // 2x2 metrics grid
                        if (detail.socialDistance != null || detail.distanceWeight != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    MetricCell(stringResource(R.string.trust_social_distance), detail.socialDistance?.let { formatMetric(it) } ?: "—", Modifier.weight(1f))
                                    MetricCell(stringResource(R.string.trust_distance_weight), detail.distanceWeight?.let { formatMetric(it) } ?: "—", Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    MetricCell(stringResource(R.string.trust_normalized_distance), detail.normalizedDistance?.let { formatMetric(it) } ?: "—", Modifier.weight(1f))
                                    val timeStr = detail.computedAtSeconds?.let {
                                        DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it * 1000L))
                                    } ?: "—"
                                    MetricCell(stringResource(R.string.trust_computed_at), timeStr, Modifier.weight(1f))
                                }
                            }
                        }

                        // Validators breakdown
                        if (detail.validators.isNotEmpty()) {
                            Text(stringResource(R.string.trust_validators), style = MaterialTheme.typography.labelMedium, color = mutedColor)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                val sorted = detail.validators.entries.sortedBy { it.key.substringAfter(':', it.key) }
                                sorted.forEachIndexed { idx, (rawKey, vScore) ->
                                    val shortName = rawKey.substringAfter(':', rawKey)
                                    val vPct = (vScore * 100.0).toInt().coerceIn(0, 100)
                                    val vColor = trustVisual(vScore).color
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "$vPct%",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = mutedColor,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.width(32.dp),
                                        )
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(6.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth((vPct / 100f).coerceIn(0f, 1f))
                                                    .clip(CircleShape)
                                                    .background(vColor),
                                            )
                                        }
                                        Text(
                                            text = shortName,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1.1f),
                                        )
                                    }
                                    if (idx < sorted.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.trust_close)) }
        },
    )
}

@Composable
private fun MetricCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f))
            .padding(8.dp),
    ) {
        Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
    }
}

private fun formatMetric(v: Double): String =
    if (v == v.toLong().toDouble()) v.toLong().toString() else "%.2f".format(v)
