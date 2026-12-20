// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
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
    val version = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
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
                            Text("视频仅在本机处理。删除作品记录会保留相册中的 GIF。", style = MaterialTheme.typography.bodyMedium)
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
                item {
                    Text(
                        "帧影 GIF ${version.orEmpty()}", Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
