package com.elementeracoast.app.feature.memory

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.elementeracoast.app.feature.shell.FeaturePageTopBar

internal data class MemoryLandingItem(val title: String, val subtitle: String)

@Composable
fun MemoryLanding(
    repository: MemoryRepository,
    conversationId: String,
    openPendingInitially: Boolean,
    onPendingOpenConsumed: () -> Unit,
    onBackToChat: () -> Unit,
    onActionLogged: (String, String, String) -> Unit,
    onSnackbar: (String) -> Unit,
    onOpenSource:(com.elementeracoast.app.core.model.ChatSearchHit)->Unit={},
    notebookAvailable:Boolean=false
) {
    var tab by remember(notebookAvailable) { mutableStateOf(MemoryTab.Memory) }
    var pendingCreate by remember { mutableStateOf<MemoryTab?>(null) }
    var pendingOpen by remember { mutableStateOf(false) }

    LaunchedEffect(conversationId) {
        runCatching { repository.refresh(conversationId) }
            .onFailure { onSnackbar(it.message ?: "轨迹记忆刷新失败") }
    }
    LaunchedEffect(openPendingInitially) {
        if (openPendingInitially) {
            if (conversationId.isBlank()) {
                onSnackbar("当前还没有聊天窗口，待确认袋需要先进入一个窗口。")
            } else {
                pendingOpen = true
            }
            onPendingOpenConsumed()
        }
    }

    if (pendingOpen) {
        Column(Modifier.fillMaxSize()) {
            FeaturePageTopBar(
                title = "待确认袋",
                subtitle = "当前窗口 · 只有确认后才进入记忆库或种子库",
                onBack = { pendingOpen = false },
                actionLabel = null,
                onAction = null
            )
            Box(Modifier.weight(1f)) {
                PendingPocketsScreen(repository = repository, onSnackbar = onSnackbar)
            }
        }
        return
    }

    val subtitle = when (tab) {
        MemoryTab.Memory -> "记忆库 · 已经确认的长期纸条"
        MemoryTab.Seed -> "种子库 · 未完成但有生长性的意象，不是已确认事实"
        MemoryTab.UserPortrait -> "用户画像 · 你如何认识小寒"
        MemoryTab.GlobalExcerpt -> "自我画像 · 你如何认识自己"
        MemoryTab.Notebook -> "全局摘录 · 独立近期纸条"
        MemoryTab.Worldbook -> "世界书 · 专有名词按关键词出现，不和记忆库混放"
        MemoryTab.Instructions -> "自定义指令 · 独立的单份 active 文档"
    }
    val action = when (tab) {
        MemoryTab.Memory, MemoryTab.Seed, MemoryTab.Worldbook -> "新增"
        MemoryTab.UserPortrait, MemoryTab.GlobalExcerpt, MemoryTab.Instructions, MemoryTab.Notebook -> null
    }
    val consumeCreate: () -> Unit = { if (pendingCreate == tab) pendingCreate = null }
    val selectTab: (MemoryTab) -> Unit = { next ->
        pendingCreate = null
        tab = next
    }

    Column(Modifier.fillMaxSize()) {
        FeaturePageTopBar(
            title = "轨迹记忆",
            subtitle = subtitle,
            onBack = {
                pendingCreate = null
                onBackToChat()
            },
            actionLabel = action,
            onAction = action?.let { { pendingCreate = tab } }
        )

        Box(Modifier.weight(1f)) {
            when (tab) {
                MemoryTab.Memory -> Column(Modifier.fillMaxSize()) {
                    MemoryTabs(tab, selectTab, notebookAvailable)
                    MemoryLibraryScreen(
                        repository = repository,
                        createRequested = pendingCreate == MemoryTab.Memory,
                        onCreateConsumed = consumeCreate,
                        onOpenPending = {
                            if (conversationId.isBlank()) onSnackbar("当前还没有聊天窗口，待确认袋需要先进入一个窗口。")
                            else pendingOpen = true
                        },
                        onActionLogged = onActionLogged,
                        onSnackbar = onSnackbar
                    )
                }
                MemoryTab.Seed -> Column(Modifier.fillMaxSize()) {
                    MemoryTabs(tab, selectTab, notebookAvailable)
                    SeedLibraryScreen(
                        repository = repository,
                        createRequested = pendingCreate == MemoryTab.Seed,
                        onCreateConsumed = consumeCreate,
                        onOpenPending = {
                            if (conversationId.isBlank()) onSnackbar("当前还没有聊天窗口，待确认袋需要先进入一个窗口。")
                            else pendingOpen = true
                        },
                        onSnackbar = onSnackbar
                    )
                }
                MemoryTab.UserPortrait -> Column(Modifier.fillMaxSize()) {
                    MemoryTabs(tab, selectTab, notebookAvailable)
                    UserPortraitScreen(repository = repository, onSnackbar = onSnackbar)
                }
                MemoryTab.Worldbook -> Column(Modifier.fillMaxSize()) {
                    MemoryTabs(tab, selectTab, notebookAvailable)
                    WorldbookScreen(
                        repository = repository,
                        createRequested = pendingCreate == MemoryTab.Worldbook,
                        onCreateConsumed = consumeCreate,
                        onSnackbar = onSnackbar
                    )
                }
                MemoryTab.GlobalExcerpt -> Column(Modifier.fillMaxSize()) {
                    MemoryTabs(tab, selectTab, notebookAvailable)
                    GlobalExcerptScreen(repository = repository, onSnackbar = onSnackbar,onOpenSource=onOpenSource)
                }
                MemoryTab.Notebook -> Column(Modifier.fillMaxSize()) {
                    var sections by remember{mutableStateOf(false)}
                    androidx.compose.material3.TextButton(onClick={sections=!sections}) {
                        androidx.compose.material3.Text(if(sections)"收起记忆目录" else "切换记忆栏目 ▾")
                    }
                    if(sections)MemoryTabs(tab,selectTab,notebookAvailable)
                    NotebookScreen(repository,onSnackbar,modifier=Modifier.weight(1f))
                }
                MemoryTab.Instructions -> Column(Modifier.fillMaxSize()) {
                    MemoryTabs(tab, selectTab, notebookAvailable)
                    Spacer(Modifier.height(4.dp))
                    CustomInstructionsScreen(repository, onSnackbar)
                }
            }
        }
    }
}

internal fun memoryLandingItems(notebookAvailable:Boolean=false): List<MemoryLandingItem> =
    memoryTabRows(notebookAvailable).flatten().map { tab ->
        MemoryLandingItem(tab.title,when(tab){
            MemoryTab.Memory -> "已经确认的长期纸条"
            MemoryTab.Seed -> "未完成但有生长性的意象"
            MemoryTab.UserPortrait -> "你如何认识小寒"
            MemoryTab.GlobalExcerpt -> "你如何认识自己"
            MemoryTab.Notebook -> "独立近期纸条"
            MemoryTab.Worldbook -> "海岸词典"
            MemoryTab.Instructions -> "独立的单份 active 文档"
        })
    }
