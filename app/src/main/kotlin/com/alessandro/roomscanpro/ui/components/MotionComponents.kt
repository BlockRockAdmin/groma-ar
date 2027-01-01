package com.alessandro.roomscanpro.ui.components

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.alessandro.roomscanpro.ui.theme.SpatialColors
import com.alessandro.roomscanpro.ui.viewmodel.AppTab
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Apple-style tactile spring bounce on press.
 * Smoothly compresses on touch down and rebounds with organic spring physics.
 */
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
                    onClick()
                }
            } else {
                mod
            }
        }
}

/**
 * Staggered smooth spring entrance for cards and sections (Apple Health / Home feel).
 */
@Composable
fun StaggeredSpringEntrance(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index * 48L).coerceAtMost(260L))
        visible = true
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(animationSpec = tween(durationMillis = 360)) +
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

/**
 * Smoothly rolling animated numeric counter (e.g. "73.8 m²", "37.0 L").
 */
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
 * Apple iOS-style Floating Liquid-Glass Segmented Control Pill.
 */
@Composable
fun SpatialSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    darkGlass: Boolean = false
) {
    val haptics = LocalHapticFeedback.current
    val containerColor = if (darkGlass) Color(0x88141821) else SpatialColors.SurfaceSoft
    val thumbColor = if (darkGlass) Color(0xF0FFFFFF) else SpatialColors.SurfacePure
    val activeText = if (darkGlass) SpatialColors.InkPrimary else SpatialColors.InkPrimary
    val inactiveText = if (darkGlass) Color(0xFFD1D5DB) else SpatialColors.InkSecondary

    Surface(
        modifier = modifier.height(38.dp),
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(0.8.dp, if (darkGlass) Color.White.copy(alpha = 0.16f) else SpatialColors.Hairline)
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

            // Sliding elevated white pill
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(segWidth)
                    .fillMaxHeight()
                    .shadow(
                        elevation = 4.dp,
                        shape = RoundedCornerShape(999.dp),
                        ambientColor = SpatialColors.ShadowTint,
                        spotColor = SpatialColors.ShadowTint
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
 * Apple-style Floating Frosted Glass Navigation Dock with spring-sliding active capsule.
 */
@Composable
fun FloatingGlassNavigationBar(
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    darkGlass: Boolean = false,
    modifier: Modifier = Modifier
) {
    val tabs = AppTab.entries
    val selectedIdx = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val haptics = LocalHapticFeedback.current

    val dockBg = if (darkGlass) Color(0xD91A1D24) else Color(0xF5FFFFFF)
    val dockBorder = if (darkGlass) Color.White.copy(alpha = 0.14f) else Color(0xFFE5E7EC)
    val activePillBg = if (darkGlass) SpatialColors.SpatialBlue.copy(alpha = 0.28f) else SpatialColors.SurfaceTinted
    val activeTint = if (darkGlass) Color(0xFF60B2FF) else SpatialColors.SpatialBlue
    val inactiveTint = if (darkGlass) Color(0xFF9EA4B0) else SpatialColors.InkSecondary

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
                    elevation = 16.dp,
                    shape = RoundedCornerShape(33.dp),
                    ambientColor = Color(0x22000000),
                    spotColor = Color(0x22000000)
                ),
            shape = RoundedCornerShape(33.dp),
            color = dockBg,
            border = BorderStroke(1.dp, dockBorder)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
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

                // Gliding translucent pill behind active tab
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
                            targetValue = if (selected) 1.08f else 0.96f,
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

/**
 * Reusable organic spring value helper for 0f -> 1f entrance progress (e.g. 3D wall-rise animation).
 */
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
