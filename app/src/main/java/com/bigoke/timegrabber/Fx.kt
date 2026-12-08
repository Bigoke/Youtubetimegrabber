package com.bigoke.timegrabber

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// ============================== HAPTICS ==============================

enum class Haptic { TICK, CLICK, CONFIRM, HEAVY, REJECT }

class Fx(ctx: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
    else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)

    fun play(h: Haptic) {
        if (!ThemeState.haptics) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val effect = when (h) {
            Haptic.TICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            Haptic.CLICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            Haptic.CONFIRM -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
            Haptic.HEAVY -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            Haptic.REJECT -> VibrationEffect.createWaveform(longArrayOf(0, 30, 60, 30), -1)
        }
        runCatching { v.vibrate(effect) }
    }

    fun tick() = play(Haptic.TICK)
    fun click() = play(Haptic.CLICK)
    fun confirm() = play(Haptic.CONFIRM)
    fun reject() = play(Haptic.REJECT)
}

@Composable
fun rememberFx(): Fx {
    val ctx = LocalContext.current
    return remember(ctx) { Fx(ctx.applicationContext) }
}

// ============================== PRESS ANIMATION ==============================

/** Springy shrink while pressed — used on every tappable element. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource, pressedScale: Float = 0.94f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed) pressedScale else 1f,
        spring(dampingRatio = 0.45f, stiffness = 700f),
        label = "press",
    )
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

enum class BtnKind { FILLED, TONAL, OUTLINED, TEXT }

@Composable
fun PButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.FILLED,
    enabled: Boolean = true,
    haptic: Haptic = Haptic.CLICK,
    icon: ImageVector? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val fx = rememberFx()
    val src = remember { MutableInteractionSource() }
    val m = modifier.pressScale(src)
    val click = { fx.play(haptic); onClick() }
    val body: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        content()
    }
    when (kind) {
        BtnKind.FILLED -> Button(click, m, enabled = enabled, interactionSource = src, contentPadding = contentPadding, content = body)
        BtnKind.TONAL -> FilledTonalButton(click, m, enabled = enabled, interactionSource = src, contentPadding = contentPadding, content = body)
        BtnKind.OUTLINED -> OutlinedButton(click, m, enabled = enabled, interactionSource = src, contentPadding = contentPadding, content = body)
        BtnKind.TEXT -> TextButton(click, m, enabled = enabled, interactionSource = src, contentPadding = contentPadding, content = body)
    }
}

@Composable
fun PIconButton(icon: ImageVector, desc: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val fx = rememberFx()
    val src = remember { MutableInteractionSource() }
    IconButton(onClick = { fx.tick(); onClick() }, modifier = modifier.pressScale(src, 0.85f), interactionSource = src) {
        Icon(icon, desc, tint = tint)
    }
}

@Composable
fun PChip(selected: Boolean, label: String, onClick: () -> Unit, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    val fx = rememberFx()
    val src = remember { MutableInteractionSource() }
    val shown: ImageVector? = if (selected) Icons.Rounded.Check else icon
    val lead: (@Composable () -> Unit)? = if (shown != null) { { Icon(shown, null, Modifier.size(16.dp)) } } else null
    FilterChip(
        selected = selected,
        onClick = { fx.tick(); onClick() },
        label = { Text(label, maxLines = 1) },
        modifier = modifier.pressScale(src, 0.92f),
        leadingIcon = lead,
        shape = RoundedCornerShape(12.dp),
        interactionSource = src,
    )
}

// ============================== LAYOUT ==============================

/** Rounded card section with an icon badge, title and optional trailing control. */
@Composable
fun Section(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier
                .animateContentSize(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(icon)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null) Text(
                        subtitle, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
fun IconBadge(icon: ImageVector, size: Dp = 36.dp, container: Color = MaterialTheme.colorScheme.primaryContainer, tint: Color = MaterialTheme.colorScheme.onPrimaryContainer) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(container),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.55f)) }
}

/** Switch with haptic tick. */
@Composable
fun PSwitch(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val fx = rememberFx()
    Switch(checked = checked, onCheckedChange = { fx.tick(); onChange(it) }, enabled = enabled)
}

/** Full-width settings-style row: title, optional subtitle, switch. Whole row is tappable. */
@Composable
fun SwitchRow(title: String, checked: Boolean, subtitle: String? = null, enabled: Boolean = true, icon: ImageVector? = null, onChange: (Boolean) -> Unit) {
    val fx = rememberFx()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled) { fx.tick(); onChange(!checked) }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = { fx.tick(); onChange(it) }, enabled = enabled)
    }
}

/** Small coloured status pill. */
@Composable
fun Pill(text: String, color: Color, onColor: Color) {
    Box(
        Modifier.clip(CircleShape).background(color).padding(horizontal = 10.dp, vertical = 3.dp),
    ) { Text(text, style = MaterialTheme.typography.labelSmall, color = onColor) }
}

/** Animated show/hide used for every optional block. */
@Composable
fun Reveal(visible: Boolean, content: @Composable AnimatedVisibilityScope.() -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)),
        exit = fadeOut(tween(150)) + shrinkVertically(tween(220)),
        content = content,
    )
}

/** Pulsing placeholder while loading. */
@Composable
fun Shimmer(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val a by t.animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "a")
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = a)))
}
