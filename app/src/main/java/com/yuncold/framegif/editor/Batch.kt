// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuncold.framegif.queue.ImportedVideo

@Composable
internal fun VideoPicker(
    videos: List<ImportedVideo>,
    drafts: Map<String, Draft>,
    current: ImportedVideo,
    onPick: (String) -> Unit,
    onInclude: (Boolean) -> Unit,
    onSync: () -> Unit,
) {
    Column {
        val row = rememberLazyListState(initialFirstVisibleItemIndex = videos.indexOf(current).coerceAtLeast(0))
        LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(videos, key = { _, video -> video.id }) { index, item ->
                val draft = drafts[item.id] ?: Draft()
                val skipped = !draft.included
                val flagged = !skipped && draft.settings.validationError(item.info) != null
                val prefix = when {
                    skipped -> "已跳过"
                    flagged -> "待调整"
                    else -> "${index + 1} / ${videos.size}"
                }
                FilterChip(
                    selected = current.id == item.id,
                    onClick = { onPick(item.id) },
                    shape = RoundedCornerShape(16.dp),
                    label = {
                        Text(
                            "$prefix  ${item.name}",
                            modifier = Modifier.widthIn(max = 190.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CheckRow("导出此视频", drafts[current.id]?.included != false, Modifier.weight(1f), onInclude)
            TextButton(onClick = onSync) { Text("同步到全部") }
        }
    }
}

@Composable
internal fun SyncDialog(count: Int, onClose: () -> Unit, onSync: (Boolean, Boolean) -> Unit) {
    var trim by rememberSaveable { mutableStateOf(false) }
    var crop by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("同步到其余 $count 个视频？") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("将覆盖其他素材的输出尺寸、帧率、播放设置与画质参数。默认保留各自的截取与裁剪，导出勾选状态不变。")
                CheckRow("按时长比例同步截取区间", trim) { trim = it }
                CheckRow("同步裁剪位置和画面比例", crop) { crop = it }
                Hint("同步后仍可逐个调整。建议检查横竖屏混合素材。")
            }
        },
        confirmButton = { Button(onClick = { onSync(trim, crop) }) { Text("同步") } },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

@Composable
private fun CheckRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
