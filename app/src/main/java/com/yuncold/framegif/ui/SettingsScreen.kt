// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.yuncold.framegif.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    updates: UpdateChecks,
    focusProject: Boolean,
    onFocused: () -> Unit,
    onAppearance: (Appearance) -> Unit,
    onDynamic: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val themeReveal = rememberThemeReveal(bars)
    val themeSource = ThemeSource(appearance, dynamic, systemDark)
    var document by rememberSaveable { mutableStateOf<Document?>(null) }
    var settingsError by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val flash = remember { Animatable(0f) }
    LaunchedEffect(focusProject, document) {
        flash.snapTo(0f)
        if (focusProject && document == null) {
            try {
                // The project card is the last item. Start only once the circular reveal is complete.
                list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
                repeat(2) {
                    flash.animateTo(1f, tween(155))
                    flash.animateTo(0f, tween(245))
                }
            } finally {
                onFocused()
            }
        }
    }
    val back: () -> Unit = { if (document != null) document = null else onBack() }
    BackHandler(enabled = active, onBack = back)
    Box(
        Modifier.fillMaxSize().then(themeReveal.modifier).background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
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
                state = list,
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
                item { SectionTitle("项目与更新") }
                item(key = "project") {
                    ProjectCard(updates.state, flash.value, updates::checkNow, updates::setAutomatic)
                }
            }
        }
    }
}

@Composable
private fun ProjectCard(
    state: UpdateState, flash: Float, onCheck: () -> Unit, onAutomatic: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var failed by remember { mutableStateOf(false) }
    val version = state.available
    Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().background(lerp(colors.surfaceContainer, colors.primaryContainer, flash))
                    .clickable(role = Role.Button, onClickLabel = if (version == null) "打开 GitHub 仓库" else "查看最新发布") {
                        failed = runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, state.projectTarget.toUri()))
                        }.isFailure
                    }.padding(start = 18.dp, end = 14.dp).heightIn(min = 76.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(36.dp).background(colors.tertiaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Info, null, Modifier.size(21.dp), tint = colors.onTertiaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    "关于 FrameGIF", Modifier.weight(1f).padding(vertical = 12.dp, horizontal = 2.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (version == null) {
                    FilledTonalButton(
                        onClick = { failed = false; onCheck() },
                        enabled = !state.checking,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) { Text(if (state.checking) "检测中…" else "检测更新", maxLines = 1) }
                } else {
                    Text(
                        version.removePrefix("v"), Modifier.widthIn(max = 120.dp),
                        style = MaterialTheme.typography.titleMedium, color = colors.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Canvas(Modifier.size(18.dp)) {
                    val mid = Offset(size.width * .7f, size.height * .5f)
                    val color = colors.onSurfaceVariant.copy(alpha = .7f)
                    drawLine(color, Offset(size.width * .35f, size.height * .15f), mid, 1.8.dp.toPx(), StrokeCap.Round)
                    drawLine(color, mid, Offset(size.width * .35f, size.height * .85f), 1.8.dp.toPx(), StrokeCap.Round)
                }
            }
            val feedback = if (failed) "未能打开链接，请检查浏览器" else state.feedback
            if (feedback != null) {
                Text(
                    feedback, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = if (failed) colors.error else colors.onSurfaceVariant,
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = colors.outlineVariant)
            Row(
                Modifier.fillMaxWidth().toggleable(
                    value = state.automatic, role = Role.Switch, onValueChange = onAutomatic,
                ).padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("启动时检测更新", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (state.automatic) "联网查询 GitHub 上的最新版本" else "仅在手动检测时联网查询版本",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    )
                }
                Switch(checked = state.automatic, onCheckedChange = null)
            }
        }
    }
    Text(
        "当前版本 ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
    )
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
                        "项目源码\nhttps://github.com/yuncold/FrameGIF",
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
