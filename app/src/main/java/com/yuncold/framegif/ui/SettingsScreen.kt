// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.net.toUri
import com.yuncold.framegif.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val ProjectUrl = "https://github.com/yuncold/FrameGIF"
private const val AboutTitle = "关于 FrameGIF"

private data class AboutAnchor(val visible: Rect, val rowSize: Size, val clippedTop: Float)
private class AboutRowCoordinates(var value: LayoutCoordinates? = null)

private enum class Document(val title: String, val asset: String) {
    Project("FrameGIF 项目 · GPL-3.0-only", "GPL-3.0.txt"),
    Notice("第三方组件与版权声明", "NOTICE.txt"),
    Lgpl("GNU LGPL 第 3 版", "LGPL-3.0.txt"),
    Bsd("BSD 三条款许可", "BSD-3-Clause.txt"),
}

@Composable
internal fun SettingsScreen(
    appearance: Appearance,
    dynamic: Boolean,
    bars: ThemeBars,
    active: Boolean,
    onAppearance: (Appearance) -> Unit,
    onDynamic: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val themeReveal = rememberThemeReveal(bars)
    val themeSource = ThemeSource(appearance, dynamic, systemDark)
    var document by rememberSaveable { mutableStateOf<Document?>(null) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    // Keep the overlay and keep blocking the settings list until the reverse animation ends.
    var aboutMounted by remember { mutableStateOf(aboutOpen) }
    var aboutAnchor by remember { mutableStateOf<AboutAnchor?>(null) }
    var aboutHost by remember { mutableStateOf<Offset?>(null) }
    val focusManager = LocalFocusManager.current
    val settingsList = rememberLazyListState()
    var settingsError by remember { mutableStateOf(false) }
    val back: () -> Unit = {
        when {
            aboutMounted -> aboutOpen = false
            document != null -> document = null
            else -> onBack()
        }
    }
    BackHandler(enabled = active, onBack = back)
    Box(
        Modifier.fillMaxSize().then(themeReveal.modifier).background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()
            .focusProperties { canFocus = !aboutMounted }.activeDuringTransition(!aboutMounted)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                Spacer(Modifier.width(6.dp))
                Text(document?.title ?: "设置", style = MaterialTheme.typography.titleLarge)
            }
            val chosen = document
            if (chosen != null) {
                key(chosen) { DocumentView(chosen) }
            } else LazyColumn(
                state = settingsList,
                userScrollEnabled = !aboutMounted,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { SectionTitle("外观") }
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 6.dp)) {
                            Appearance.entries.forEach { mode ->
                                var center by remember { mutableStateOf(Offset.Unspecified) }
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 54.dp)
                                        .selectable(appearance == mode, role = Role.RadioButton) {
                                            if (mode.isDark(systemDark) != appearance.isDark(systemDark)) {
                                                themeReveal.change(center, themeSource) { onAppearance(mode) }
                                            } else if (mode != appearance) {
                                                onAppearance(mode)
                                            }
                                        }
                                        .padding(horizontal = 20.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(mode.label, Modifier.weight(1f))
                                    RadioButton(
                                        selected = appearance == mode, onClick = null,
                                        modifier = Modifier.onGloballyPositioned { center = it.boundsInRoot().center },
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    val supported = Build.VERSION.SDK_INT >= 31
                    var center by remember { mutableStateOf(Offset.Unspecified) }
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(
                            Modifier.fillMaxWidth().toggleable(
                                value = supported && dynamic,
                                enabled = supported,
                                role = Role.Switch,
                                onValueChange = { enabled -> themeReveal.change(center, themeSource) { onDynamic(enabled) } },
                            ).padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("动态取色", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    when {
                                        !supported -> "需 Android 12 或更新版本"
                                        dynamic -> "使用系统壁纸配色"
                                        else -> "使用帧影默认配色"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = supported && dynamic, enabled = supported, onCheckedChange = null,
                                modifier = Modifier.onGloballyPositioned { center = it.boundsInRoot().center },
                            )
                        }
                    }
                }
                item { SectionTitle("转换与保存") }
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("相册 / Pictures / FrameGIF", style = MaterialTheme.typography.titleMedium)
                            Text("素材仅在本机处理。删除作品记录会保留相册中的 GIF。", style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = {
                                settingsError = runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                    )
                                }.isFailure
                            }) { Text("管理转换通知") }
                            if (settingsError) Text("请在系统的应用设置中管理通知", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                item { SectionTitle("开源许可") }
                item {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Document.entries.forEach { doc ->
                                Text(
                                    doc.title,
                                    Modifier.fillMaxWidth().clickable(role = Role.Button) { document = doc }
                                        .padding(horizontal = 20.dp, vertical = 16.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
                item(key = "about") {
                    AboutRow(hidden = aboutMounted) { anchor ->
                        if (!aboutMounted) {
                            focusManager.clearFocus(force = true)
                            aboutAnchor = anchor
                            aboutOpen = true
                            aboutMounted = true
                        }
                    }
                }
            }
        }
        // Measure the host before the first tap so the overlay can draw at the row on frame one.
        Box(Modifier.matchParentSize().onGloballyPositioned { aboutHost = it.positionInRoot() }) {
            if (aboutMounted) {
                AboutPopup(
                    aboutOpen, aboutAnchor, aboutHost,
                    dismiss = { aboutOpen = false },
                    onClosed = { aboutMounted = false; aboutAnchor = null },
                )
            }
        }
    }
}

@Composable
private fun AboutRow(hidden: Boolean, onClick: (AboutAnchor?) -> Unit) {
    val coordinates = remember { AboutRowCoordinates() }
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.onGloballyPositioned { coordinates.value = it }
            .graphicsLayer { alpha = if (hidden) 0f else 1f }
            .clickable(enabled = !hidden, role = Role.Button, onClickLabel = "查看关于 FrameGIF") {
                val anchor = coordinates.value?.takeIf { it.isAttached }?.let {
                    val visible = it.boundsInRoot()
                    if (visible.isEmpty) null
                    else AboutAnchor(visible, it.size.toSize(), visible.top - it.positionInRoot().y)
                }
                onClick(anchor)
            },
        shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer,
    ) { AboutRowContent() }
}

@Composable
private fun AboutRowContent() {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AboutIcon()
        Text(
            "FrameGIF", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 136.dp)) {
            Text("关于", style = MaterialTheme.typography.labelLarge)
            Text(
                BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ForwardChevron()
    }
}

@Composable
private fun AboutIcon() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(36.dp).background(colors.tertiaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Info, null, Modifier.size(21.dp), tint = colors.onTertiaryContainer)
    }
}

@Composable
private fun ForwardChevron() {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.size(18.dp)) {
        val from = size.width * if (layoutDirection == LayoutDirection.Ltr) .35f else .65f
        val tip = Offset(size.width - from, size.height * .5f)
        drawLine(color, Offset(from, size.height * .18f), tip, 1.8.dp.toPx(), StrokeCap.Round)
        drawLine(color, tip, Offset(from, size.height * .82f), 1.8.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun AboutPopup(
    open: Boolean,
    anchor: AboutAnchor?,
    hostPosition: Offset?,
    dismiss: () -> Unit,
    onClosed: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    val scrimSource = remember { MutableInteractionSource() }
    val ready = hostPosition != null
    LaunchedEffect(open, ready) {
        when {
            !open -> {
                if (progress.value > 0f) progress.animateTo(0f, ResultCloseSpec)
                onClosed()
            }
            ready -> progress.animateTo(1f, ResultOpenSpec)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize()
                .drawBehind { drawRect(colors.scrim.copy(alpha = .44f * progress.value)) }
                .focusProperties { canFocus = false }
                .clickable(interactionSource = scrimSource, indication = null, onClick = dismiss)
                .clearAndSetSemantics {},
        )
        val host = hostPosition ?: return@BoxWithConstraints
        val viewport = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        if (viewport.isEmpty()) return@BoxWithConstraints
        val target = with(density) {
            aboutPopupTarget(viewport, 20.dp.toPx(), Size(400.dp.toPx(), 248.dp.toPx()))
        }
        val visibleRow = anchor?.visible?.translate(-host.x, -host.y)
            ?.intersect(Rect(Offset.Zero, viewport))?.takeUnless { it.isEmpty }
        val source = visibleRow ?: with(density) {
            val size = Size(minOf(target.width, 240.dp.toPx()), minOf(target.height, 76.dp.toPx()))
            Rect(target.center - Offset(size.width / 2f, size.height / 2f), size)
        }
        val phase = progress.value
        val bounds = resultBounds(source, target, phase)
        val interactive = open && phase >= 1f
        Surface(
            modifier = Modifier.absoluteOffset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                .size(with(density) { bounds.width.toDp() }, with(density) { bounds.height.toDp() })
                // The panel's empty space should never close it as an outside tap.
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
            shape = MaterialTheme.shapes.extraLarge,
            color = lerp(colors.surfaceContainer, colors.surfaceContainerHigh, phase),
            shadowElevation = 10.dp * phase,
        ) {
            Box(Modifier.fillMaxSize()) {
                if (anchor != null && visibleRow != null && phase < .40f) {
                    Box(
                        Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true)
                            .requiredSize(with(density) { anchor.rowSize.width.toDp() }, with(density) { anchor.rowSize.height.toDp() })
                            .graphicsLayer {
                                alpha = (1f - progress.value / .40f).coerceIn(0f, 1f)
                                translationY = -anchor.clippedTop
                            }.clearAndSetSemantics {},
                    ) { AboutRowContent() }
                }
                if (phase > .18f) {
                    // Measure the final layout once at its destination size. The rounded surface
                    // reveals it progressively without reflowing text during the expansion.
                    AboutContent(
                        Modifier.align(Alignment.TopCenter).wrapContentSize(Alignment.TopCenter, unbounded = true)
                            .requiredSize(with(density) { target.width.toDp() }, with(density) { target.height.toDp() })
                            .graphicsLayer { alpha = ((progress.value - .18f) / .56f).coerceIn(0f, 1f) }
                            .focusProperties { canFocus = interactive }.activeDuringTransition(interactive),
                        interactive = interactive, dismiss = dismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutContent(modifier: Modifier, interactive: Boolean, dismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var failed by remember { mutableStateOf(false) }
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(interactive) { if (interactive) closeFocus.requestFocus() }
    Column(modifier.then(if (interactive) Modifier.semantics { paneTitle = AboutTitle } else Modifier)
        .padding(vertical = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AboutIcon()
            Text(AboutTitle, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = dismiss, modifier = Modifier.focusRequester(closeFocus), enabled = interactive) {
                Icon(Icons.Filled.Close, "关闭关于")
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState(), enabled = interactive)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("当前版本", style = MaterialTheme.typography.titleMedium)
                Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = colors.outlineVariant)
            Row(
                Modifier.fillMaxWidth().clickable(
                    enabled = interactive, role = Role.Button, onClickLabel = "在浏览器打开 GitHub 项目",
                ) {
                    failed = runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, ProjectUrl.toUri()))
                    }.isFailure
                }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("项目地址", style = MaterialTheme.typography.titleMedium)
                    Text(ProjectUrl.removePrefix("https://"), style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                }
                ForwardChevron()
            }
            if (failed) {
                Text(
                    "未能打开链接，请检查浏览器", Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.error,
                )
            }
        }
    }
}

@Composable
private fun DocumentView(document: Document) {
    val assets = LocalContext.current.assets
    val paragraphs by produceState<List<String>?>(initialValue = null, document) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val text = assets.open(document.asset).bufferedReader().use { it.readText() }
                    .replace("\r\n", "\n").split("\n\n")
                if (document == Document.Project) {
                    listOf(
                        "FrameGIF · 帧影 GIF\nCopyright © 2026 yuncold",
                        "本项目采用 GNU 通用公共许可证第 3 版（GPL-3.0-only）。" +
                            "第三方组件按各自的许可证分发。",
                        "项目源码\n$ProjectUrl",
                    ) + text
                } else text
            }.getOrElse { listOf("无法读取许可文本") }
        }
    }
    if (paragraphs == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Busy() }
    else SelectionContainer {
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(paragraphs.orEmpty()) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
