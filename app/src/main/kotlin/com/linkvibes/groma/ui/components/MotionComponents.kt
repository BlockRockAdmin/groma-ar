package com.linkvibes.groma.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.HomeWork
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.linkvibes.groma.ui.theme.SpatialColors
import com.linkvibes.groma.ui.viewmodel.AppTab
import kotlinx.coroutines.delay
import java.util.Locale

fun Modifier.springBounce(
    pressedScale: Float = 0.965f,
    onClick: (() -> Unit)? = null
): Modifier = composed {
    var isPressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "spring_scale"
    )
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val currentOnClick by rememberUpdatedState(onClick)

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .pointerInput(Unit) {
            while (true) {
                awaitPointerEventScope {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    waitForUpOrCancellation()
                    isPressed = false
                }
            }
        }
        .let { mod ->
            if (onClick != null) {
                mod.clickable(
                    interactionSource = interactionSource,
                    indication = null
                ) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnClick?.invoke()
                }
            } else {
                mod
            }
        }
}

@Composable
fun StaggeredSpringEntrance(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index * 45L).coerceAtMost(240L))
        visible = true
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(animationSpec = tween(durationMillis = 340)) +
            slideInVertically(
                initialOffsetY = { it / 6 },
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessLow
                )
            )
    ) {
        content()
    }
}

@Composable
fun AnimatedMetricText(
    targetValue: Float,
    suffix: String,
    decimals: Int = 1,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier
) {
    val animated by animateFloatAsState(
        targetValue = targetValue,
        animationSpec = spring(
            dampingRatio = 0.88f,
            stiffness = Spring.StiffnessVeryLow
        ),
        label = "metric_roll"
    )
    val formatted = String.format(Locale.US, "%.${decimals}f %s", animated, suffix)
    Text(text = formatted, style = style, color = color, modifier = modifier)
}

/**
 * Apple iOS Liquid-Glass Segmented Control with specular highlight sheen & spring-sliding pill.
 */
@Composable
fun SpatialSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    forceDarkGlass: Boolean = false
) {
    val palette = SpatialColors.current
    val haptics = LocalHapticFeedback.current
    val isDarkGlass = forceDarkGlass || palette.isDark

    val containerColor = when {
        forceDarkGlass -> Color(0x8A141821)
        palette.isDark -> palette.surfaceSoft
        else -> palette.surfaceSoft
    }
    val thumbColor = when {
        forceDarkGlass -> Color(0xF2FFFFFF)
        palette.isDark -> Color(0xFF343844)
        else -> Color.White
    }
    val activeText = when {
        forceDarkGlass -> Color(0xFF1D1D1F)
        else -> palette.inkPrimary
    }
    val inactiveText = when {
        forceDarkGlass -> Color(0xFFD1D5DB)
        else -> palette.inkSecondary
    }
    val borderBrush = Brush.verticalGradient(
        listOf(
            if (isDarkGlass) Color.White.copy(alpha = 0.18f) else Color.White,
            if (isDarkGlass) Color.White.copy(alpha = 0.06f) else palette.hairline
        )
    )

    Surface(
        modifier = modifier.height(38.dp),
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(0.9.dp, borderBrush)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(3.dp)) {
            val count = options.size.coerceAtLeast(1)
            val segWidth = maxWidth / count
            val thumbOffset by animateDpAsState(
                targetValue = segWidth * selectedIndex.coerceIn(0, count - 1),
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "seg_thumb"
            )

            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(segWidth)
                    .fillMaxHeight()
                    .shadow(
                        elevation = 4.dp,
                        shape = RoundedCornerShape(999.dp),
                        ambientColor = palette.shadowTint,
                        spotColor = palette.shadowTint
                    )
                    .clip(RoundedCornerShape(999.dp))
                    .background(thumbColor)
            )

            Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                options.forEachIndexed { idx, label ->
                    val selected = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (!selected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(idx)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) activeText else inactiveText,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Apple Liquid-Glass Floating Navigation Dock with subtle specular glass rim & spring active pill.
 */
@Composable
fun FloatingGlassNavigationBar(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    forceDarkGlass: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = SpatialColors.current
    val tabs = AppTab.entries
    val selectedIdx = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val haptics = LocalHapticFeedback.current
    val dark = forceDarkGlass || palette.isDark

    val dockBg = if (forceDarkGlass) Color(0xDC0E1017) else palette.dockGlassBg
    val borderBrush = Brush.verticalGradient(
        listOf(
            if (dark) Color.White.copy(alpha = 0.22f) else Color.White,
            if (dark) Color.White.copy(alpha = 0.06f) else palette.dockBorder
        )
    )
    val activePillBg = when {
        palette.isDark -> palette.surfaceTinted
        forceDarkGlass -> Color(0x3338BDF8)
        else -> palette.surfaceTinted
    }
    val activeTint = when {
        palette.isDark -> palette.spatialBlue
        forceDarkGlass -> Color(0xFF38BDF8)
        else -> palette.spatialBlue
    }
    val inactiveTint = if (dark) Color(0xFF98A2B3) else palette.inkSecondary

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .shadow(
                    elevation = 18.dp,
                    shape = RoundedCornerShape(33.dp),
                    ambientColor = Color(0x28000000),
                    spotColor = Color(0x28000000)
                ),
            shape = RoundedCornerShape(33.dp),
            color = dockBg,
            border = BorderStroke(1.dp, borderBrush)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                if (dark) Color.White.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.45f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                val tabWidth: Dp = maxWidth / tabs.size
                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * selectedIdx,
                    animationSpec = spring(
                        dampingRatio = 0.74f,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "dock_pill"
                )

                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(27.dp))
                        .background(activePillBg)
                )

                Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                    tabs.forEach { tab ->
                        val selected = tab == selectedTab
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.09f else 0.95f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMedium
                            ),
                            label = "tab_icon_scale"
                        )
                        val icon = when (tab) {
                            AppTab.PROJECTS -> if (selected) Icons.Rounded.HomeWork else Icons.Outlined.HomeWork
                            AppTab.SCANNER -> if (selected) Icons.Rounded.CameraAlt else Icons.Outlined.CameraAlt
                            AppTab.FLOORPLAN -> if (selected) Icons.Rounded.Map else Icons.Outlined.Map
                            AppTab.VIEWER_3D -> if (selected) Icons.Rounded.ViewInAr else Icons.Outlined.ViewInAr
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(27.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (!selected) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelectTab(tab)
                                    }
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = tab.labelIt,
                                tint = if (selected) activeTint else inactiveTint,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tab.labelIt,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) activeTint else inactiveTint,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun rememberSpringEntranceProgress(key: Any?): Float {
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = Spring.StiffnessVeryLow
            )
        )
    }
    return progress.value
}
