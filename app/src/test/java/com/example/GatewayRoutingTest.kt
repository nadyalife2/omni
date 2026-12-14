package com.example

import com.example.gateway.GatewayConfigRepository
import com.example.gateway.ProviderEndpoint
import com.example.gateway.constantTimeTokenEquals
import com.example.gateway.generateSecureToken
import com.example.gateway.sanitizeHeaderLabel
import com.example.gateway.selectCandidateProviders
import com.example.ui.QrCodeGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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
    fun zeroTrustTokenVerificationAndSanitization() {
        val tokenA = generateSecureToken("omni_tok_")
        val tokenB = generateSecureToken("omni_tok_")
        assertTrue(tokenA.startsWith("omni_tok_"))
        assertTrue(tokenA.length >= 40)
        assertNotEquals(tokenA, tokenB)

        assertTrue(constantTimeTokenEquals(tokenA, tokenA))
        assertFalse(constantTimeTokenEquals(tokenA, tokenB))
        assertFalse(constantTimeTokenEquals("", ""))
        assertFalse(constantTimeTokenEquals(tokenA, ""))

        assertEquals("Workstation-1", sanitizeHeaderLabel("  Workstation-1\r\n", "Unknown"))
        assertEquals("Unknown", sanitizeHeaderLabel("   ", "Unknown"))
    }

    @Test
    fun csvParsingUrlNormalizationAndQrPayload() {
        val models = GatewayConfigRepository.parseModelsCsv(" auto/best-fast, deepseek-chat , auto/best-fast , ")
        assertEquals(listOf("auto/best-fast", "deepseek-chat"), models)
        assertTrue(GatewayConfigRepository.isValidHttpUrl("http://192.168.31.123:20128/v1/models"))
        assertEquals(
            "http://192.168.31.123:20128/v1/models",
            com.example.gateway.GatewayConfig.DEFAULT_MASTER_HEALTH_URL
        )
        val p = ProviderEndpoint(name = "Test", baseUrl = "http://192.168.1.2:8080/v1///", apiKey = "secret12345678")
        assertEquals("http://192.168.1.2:8080/v1", p.normalizedBaseUrl())

        val payload = QrCodeGenerator.buildPairingPayload(
            endpointUrl = "http://192.168.31.50:20129/v1",
            token = "omni_tok_abc123",
            clientIp = "192.168.31.123",
            deviceName = "Main PC"
        )
        assertTrue(payload.contains("192.168.31.50:20129"))
        assertTrue(payload.contains("omni_tok_abc123"))
        assertTrue(payload.contains("galaxy-a02-reserve"))
    }

    @Test
    fun gatewayModeParsingAndPersistenceWork() {
        assertEquals(com.example.gateway.GatewayMode.AUTO, com.example.gateway.GatewayMode.fromPref("AUTO"))
        assertEquals(com.example.gateway.GatewayMode.ALWAYS_LOCAL, com.example.gateway.GatewayMode.fromPref("ALWAYS_LOCAL"))
        assertEquals(com.example.gateway.GatewayMode.STANDBY_ONLY, com.example.gateway.GatewayMode.fromPref("STANDBY_ONLY"))
        assertEquals(com.example.gateway.GatewayMode.AUTO, com.example.gateway.GatewayMode.fromPref(null))
        assertEquals(com.example.gateway.GatewayMode.AUTO, com.example.gateway.GatewayMode.fromPref("unknown"))

        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val repo = GatewayConfigRepository(context)
        assertEquals(com.example.gateway.GatewayMode.AUTO, repo.loadConfig().gatewayMode)

        repo.saveGatewayMode(com.example.gateway.GatewayMode.ALWAYS_LOCAL)
        assertEquals(com.example.gateway.GatewayMode.ALWAYS_LOCAL, repo.loadConfig().gatewayMode)

        repo.saveGatewayMode(com.example.gateway.GatewayMode.STANDBY_ONLY)
        assertEquals(com.example.gateway.GatewayMode.STANDBY_ONLY, repo.loadConfig().gatewayMode)
    }
}
