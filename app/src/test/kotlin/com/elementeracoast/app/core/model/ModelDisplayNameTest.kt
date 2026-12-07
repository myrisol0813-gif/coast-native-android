package com.elementeracoast.app.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelDisplayNameTest {
    @Test
    fun stripsProviderAndGptPrefixWithoutChangingOtherModelNames() {
        assertEquals("5.6", modelDisplayName("openai/gpt-5.6"))
        assertEquals("5.5-thinking", modelDisplayName("openai/gpt-5.5-thinking"))
        assertEquals("o3", modelDisplayName("openai/o3"))
        assertEquals("claude-sonnet", modelDisplayName("anthropic/claude-sonnet"))
        assertEquals("", modelDisplayName("   "))
    }

    @Test
    fun orbitKeepsRealModelAndProviderForDisplayAndPicker() {
        assertEquals("demo/示例-123", orbitModelLabel("demo/示例-123", false))
        assertEquals("vendor/model-123 · 自定义", orbitModelLabel("local:abc/vendor/model-123", true, "自定义"))
        assertEquals("vendor/model-123 · abc", orbitModelLabel("local:abc/vendor/model-123", true))
        assertEquals("官端 GPT · o3", orbitModelLabel("chatgpt-plan:o3", true))
        assertEquals("未选模型", orbitModelLabel("", false))
        assertEquals("本机模式 · 未选模型", orbitModelLabel("", true))
    }
}
