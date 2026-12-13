package app.codex

import app.codex.models.ChannelBApiProtocol
import app.codex.models.ChannelBCatalog
import app.codex.models.ChannelBEndpointProber
import app.codex.models.ChannelBProviderForm
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelBProviderFormTest {

    @Test
    fun losslessFormPreservesUnknownFieldsAndThinkingLevelMap() {
        val raw = buildJsonObject {
            put("name", "Custom Gateway")
            put("baseUrl", "https://proxy.example.com/v1")
            put("api", "openai-completions")
            put("apiKey", "sk-secret")
            put("samplingParams", buildJsonObject { put("top_p", 0.9) })
            put("compat", buildJsonObject {
                put("thinkingFormat", "qwen")
                put("openRouterRouting", buildJsonObject { put("order", "throughput") })
            })
        }

        val form = ChannelBProviderForm.fromJson("custom_gw", raw)
        assertEquals("Custom Gateway", form.name)
        assertEquals("qwen", form.compat.thinkingFormat)
        assertTrue(form.extra.containsKey("samplingParams"))
        assertTrue(form.compat.extra.containsKey("openRouterRouting"))

        val updated = form.copy(
            models = listOf(
                ChannelBProviderForm.ModelForm(
                    id = "claude-sonnet-4-6",
                    reasoning = true,
                    thinkingLevelMap = ChannelBProviderForm.toggleThinkingLevel(emptyMap(), "max"),
                    acceptsImages = true,
                    contextWindow = "1000000",
                    maxTokens = "64000",
                    costInput = "3",
                    costOutput = "15",
                ),
            ),
        )
        val result = updated.toJson()
        assertTrue(result is ChannelBProviderForm.SaveResult.Ok)
        val jsonOut = (result as ChannelBProviderForm.SaveResult.Ok).json
        assertTrue(jsonOut.containsKey("samplingParams"))
        assertTrue((jsonOut["compat"] as JsonObject).containsKey("openRouterRouting"))
    }

    @Test
    fun fourTierCatalogMatchesNamespacesAndDatesWithoutCrossMatchingMini() {
        val index = ChannelBCatalog.defaultIndex

        // Exact + namespace + dot/hyphen + date suffix
        assertEquals("claude-sonnet-4-5", index.find("anthropic/claude-sonnet-4.5-20250929")?.id)
        assertEquals("deepseek-v3.2", index.find("global:deepseek/deepseek-v3-2:thinking")?.id)
        assertEquals("gemini-2.5-pro", index.find("models/gemini-2.5-pro")?.id)

        // Never cross-match gpt-4o-mini to gpt-4o
        assertEquals("gpt-4o-mini", index.find("gpt-4o-mini")?.id)
        assertEquals("gpt-4o", index.find("gpt-4o")?.id)
        assertNull(index.find("completely-unknown-custom-model-xyz"))
    }

    @Test
    fun endpointProberBuildsProtocolSpecificFallbackPlansAndParsesMultiVendorPayloads() {
        val anthPlan = ChannelBEndpointProber.buildProbePlan(
            baseUrl = "https://api.anthropic.com",
            api = ChannelBApiProtocol.AnthropicMessages.wireId,
            apiKey = "sk-ant-1",
        )
        assertEquals(listOf("https://api.anthropic.com/v1/models", "https://api.anthropic.com/models"), anthPlan.urls)
        assertEquals("sk-ant-1", anthPlan.headers["x-api-key"])
        assertEquals("2023-06-01", anthPlan.headers["anthropic-version"])

        val gemPlan = ChannelBEndpointProber.buildProbePlan(
            baseUrl = "https://generativelanguage.googleapis.com",
            api = ChannelBApiProtocol.GoogleGenerativeAI.wireId,
            apiKey = "gem-1",
        )
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models", gemPlan.urls.first())
        assertEquals("gem-1", gemPlan.headers["x-goog-api-key"])

        // Multi-vendor /models payload (OpenRouter pricing per token + modalities + reasoning_levels)
        val rawJson = Json.parseToJsonElement(
            """
            {
              "data": [
                {
                  "id": "anthropic/claude-sonnet-4.5",
                  "name": "Claude Sonnet 4.5",
                  "context_length": 200000,
                  "top_provider": { "max_completion_tokens": 64000 },
                  "architecture": { "modality": "text+image->text" },
                  "supported_parameters": ["reasoning"],
                  "pricing": { "prompt": "0.000003", "completion": "0.000015" }
                },
                {
                  "id": "deepseek-reasoner"
                }
              ]
            }
            """.trimIndent(),
        )
        val parsed = ChannelBEndpointProber.parseProbedModels(rawJson)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertEquals(200000, parsed[0].contextWindow)
        assertEquals(true, parsed[0].acceptsImages)
        assertEquals(true, parsed[0].reasoning)
        assertEquals(3.0, parsed[0].costInput ?: 0.0, 0.001)
        assertEquals(15.0, parsed[0].costOutput ?: 0.0, 0.001)

        // Silent catalog enrichment fills deepseek-reasoner automatically without touching upstream values
        val enriched = ChannelBCatalog.enrichProbedModels(parsed, providerId = "deepseek")
        assertEquals(128_000, enriched[1].contextWindow)
        assertEquals(true, enriched[1].reasoning)
        assertEquals("builtin", enriched[1].metadataSource)
        assertFalse(enriched[1].acceptsImages ?: true)
    }
}
