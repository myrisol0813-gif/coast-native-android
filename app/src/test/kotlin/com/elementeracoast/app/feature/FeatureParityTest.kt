package com.elementeracoast.app.feature

import com.elementeracoast.app.core.model.FeatureDestination
import com.elementeracoast.app.feature.daily.dailyLandingItems
import com.elementeracoast.app.feature.memory.memoryLandingItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FeatureParityTest {
    @Test
    fun featureDestinationsMatchCurrentSurfaceWithoutRetiredRoutes() {
        assertEquals(
            listOf(
                FeatureDestination.Memory,
                FeatureDestination.Daily,
                FeatureDestination.Wolf,
                FeatureDestination.ActionLog,
                FeatureDestination.IslandLetter
            ),
            FeatureDestination.entries
        )
        assertEquals("Serpent Desk / 小蛇书桌", FeatureDestination.ActionLog.title)
        assertEquals("登岛信", FeatureDestination.IslandLetter.title)
        val labels = FeatureDestination.entries.joinToString(" ") { "${it.name} ${it.title} ${it.subtitle}" }
        listOf("Calendar", "今日一瞥", "一日总结", "相册", "Serpent Action Log").forEach { retired ->
            assertFalse(labels.contains(retired, ignoreCase = true))
        }
    }

    @Test fun dailyLandingIncludesCalendarAndTidalLibrary() = assertEquals(
        listOf("碳硅圈", "日记", "文件库", "海岸日历", "潮中书房", "休憩箱"), dailyLandingItems().map { it.title }
    )

    @Test fun memoryLandingKeepsMemoryV2AndPortraitEntrances() = assertEquals(
        listOf("记忆库", "种子库", "用户画像", "自我画像", "世界书", "自定义指令"),
        memoryLandingItems(notebookAvailable=false).map { it.title }
    )

    @Test fun localMemoryLandingAddsOnlyIndependentNotebookInOrder() {
        val online=memoryLandingItems(notebookAvailable=false)
        val local=memoryLandingItems(notebookAvailable=true)
        assertEquals(listOf("记忆库", "种子库", "用户画像", "自我画像", "全局摘录", "世界书", "自定义指令"),local.map{it.title})
        assertEquals(online,local.filter{it.title!="全局摘录"})
        assertEquals("独立近期纸条",local.single{it.title=="全局摘录"}.subtitle)
        assertEquals(online,memoryLandingItems())
    }
}
