package com.example

import com.example.gateway.GatewayConfigRepository
import com.example.gateway.ProviderEndpoint
import com.example.gateway.selectCandidateProviders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayRoutingTest {

    @Test
    fun portValidationEnforcesRange1024To65535() {
        assertEquals(20129, GatewayConfigRepository.validatePort("20129"))
        assertEquals(1024, GatewayConfigRepository.validatePort("1024"))
        assertEquals(65535, GatewayConfigRepository.validatePort("65535"))
        assertNull(GatewayConfigRepository.validatePort("1023"))
        assertNull(GatewayConfigRepository.validatePort("80"))
        assertNull(GatewayConfigRepository.validatePort("65536"))
        assertNull(GatewayConfigRepository.validatePort("abc"))
        assertNull(GatewayConfigRepository.validatePort(""))
    }

    @Test
    fun routingPrioritizesModelMatchThenUniversalFallback() {
        val deepseek = ProviderEndpoint(
            id = "ds",
            name = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1/",
            apiKey = "sk-ds",
            models = listOf("deepseek-chat", "deepseek-reasoner"),
            enabled = true
        )
        val omni = ProviderEndpoint(
            id = "omni",
            name = "OmniRoute PC",
            baseUrl = "http://192.168.31.123:20128/v1",
            apiKey = "local",
            models = emptyList(),
            enabled = true
        )
        val disabled = ProviderEndpoint(
            id = "off",
            name = "Disabled",
            baseUrl = "https://example.com/v1",
            apiKey = "k",
            models = listOf("deepseek-chat"),
            enabled = false
        )

        val candidates = selectCandidateProviders(listOf(omni, deepseek, disabled), "deepseek-chat")
        assertEquals(listOf("ds", "omni"), candidates.map { it.id })
    }

    @Test
    fun routingFallsBackToUniversalWhenModelUnknown() {
        val specific = ProviderEndpoint(
            id = "sp",
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            apiKey = "sk-1",
            models = listOf("gpt-4o"),
            enabled = true
        )
        val universal = ProviderEndpoint(
            id = "uni",
            name = "OmniRoute",
            baseUrl = "http://192.168.31.123:20128/v1",
            apiKey = "local",
            models = emptyList(),
            enabled = true
        )

        val candidates = selectCandidateProviders(listOf(specific, universal), "auto/best-fast")
        assertEquals(listOf("uni"), candidates.map { it.id })
    }

    @Test
    fun csvParsingAndUrlNormalizationWorkCleanly() {
        val models = GatewayConfigRepository.parseModelsCsv(" auto/best-fast, deepseek-chat , auto/best-fast , ")
        assertEquals(listOf("auto/best-fast", "deepseek-chat"), models)
        assertTrue(GatewayConfigRepository.isValidHttpUrl("http://192.168.31.123:20128/v1"))
        val p = ProviderEndpoint(name = "Test", baseUrl = "http://192.168.1.2:8080/v1///", apiKey = "secret12345678")
        assertEquals("http://192.168.1.2:8080/v1", p.normalizedBaseUrl())
        assertEquals("secr••••5678", p.maskedApiKey())
    }
}
