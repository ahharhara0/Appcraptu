package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.CreatorEntity
import com.example.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale

@Composable
fun CreatorsScreen(
    creators: List<CreatorEntity>,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .testTag("creators_screen")
    ) {
        item {
            Column {
                Text(
                    text = "VERIFIED CREATOR CREDIBILITY",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "تحليل مصداقية صناع المحتوى",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "دقة حقيقية مُتحققة بشموع Binance 1m، متوسط العائد للمخاطرة، ووزن بايزي في حساب الزخم.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (creators.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(28.dp)
                    ) {
                        Icon(Icons.Default.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("لا توجد بيانات متداولين مسجلة بعد", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        } else {
            itemsIndexed(creators, key = { _, c -> c.handle }) { index, creator ->
                CreatorCredibilityCard(rank = index + 1, creator = creator)
            }
        }
    }
}

@Composable
private fun CreatorCredibilityCard(rank: Int, creator: CreatorEntity) {
    val cs = MaterialTheme.colorScheme
    val accuracy = creator.accuracyPercent
    val accColor = when {
        creator.resolvedHitMissCount == 0 -> cs.onSurfaceVariant
        accuracy >= 65 -> cs.primary
        accuracy >= 50 -> cs.tertiary
        else -> cs.error
    }
    val hasSpamFlags = creator.spamFlags > 0
    val rrSign = if (creator.avgRealizedRr >= 0) "+" else ""
    val rrColor = if (creator.avgRealizedRr >= 0) cs.primary else cs.error

    Card(
        colors = CardDefaults.cardColors(containerColor = cs.surface),
        border = BorderStroke(1.dp, if (hasSpamFlags) cs.error.copy(alpha = 0.45f) else cs.outline),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("creator_card_${creator.handle}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(accColor.copy(alpha = 0.16f))
                    ) {
                        Text(
                            text = "#$rank",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = accColor
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = creator.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (creator.isVerified) {
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.Default.Verified, contentDescription = "موثق", tint = cs.secondary, modifier = Modifier.size(16.dp))
                            }
                        }
                        Text(
                            text = "${creator.handle} • ${formatFollowers(creator.followers)} متابع",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (creator.resolvedHitMissCount == 0) "—" else "$accuracy%",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        color = accColor
                    )
                    Text(
                        text = "الدقة الحقيقية",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp
                    )
                }
            }

            // Small sample badge + Bayesian weight + Realized R:R
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (creator.isSmallSample) {
                    Surface(
                        color = cs.tertiaryContainer,
                        border = BorderStroke(1.dp, cs.tertiary.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.testTag("small_sample_badge_${creator.handle}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Science, contentDescription = null, tint = cs.onTertiaryContainer, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "عينة صغيرة (${creator.totalVerifiedCount}/10)",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onTertiaryContainer,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Surface(
                    color = cs.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "وزن الزخم: ${String.format(Locale.US, "%.2f", creator.bayesianWeight)}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = cs.secondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Surface(
                    color = cs.surfaceVariant,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "متوسط R:R: $rrSign${String.format(Locale.US, "%.2f", creator.avgRealizedRr)}R",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = rrColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { (accuracy / 100f).coerceIn(0f, 1f) },
                color = accColor,
                trackColor = cs.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                StatChip("صائب: ${creator.correctCalls}", cs.primary)
                StatChip("خاطئ: ${creator.wrongCalls}", cs.error)
                StatChip("منتهية: ${creator.expiredCalls}", cs.tertiary)
                StatChip("مفتوحة: ${creator.pendingCalls}", cs.secondary)
            }

            if (hasSpamFlags) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = cs.errorContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = cs.error, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "رُصد ${creator.spamFlags} منشور مكرر/ترويج منسق — يتم تخفيض وزنه تلقائياً",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.error,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatChip(text: String, color: Color) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun formatFollowers(count: Int): String = when {
    count >= 1000 -> "${count / 1000}.${(count % 1000) / 100}K"
    else -> count.toString()
}
