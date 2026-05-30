package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class GeminiRepository {
    private val apiKey = com.example.BuildConfig.GEMINI_API_KEY
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun auditIntent(intentStr: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val schema = buildJsonObject {
            put("type", "OBJECT")
            putJsonObject("properties") {
                putJsonObject("passed") {
                    put("type", "BOOLEAN")
                    put("description", "Whether the intent is a specific, actionable academic study goal.")
                }
                putJsonObject("suggestion") {
                    put("type", "STRING")
                    put("description", "A structural recommendation to make the goal specific and actionable, if vague/distracting. Empty if passed.")
                }
            }
        }

        val request = GenerateContentRequest(
            contents = listOf(Content(parts = listOf(Part(text = "Analyze this study intent: \"$intentStr\"")))),
            systemInstruction = Content(parts = listOf(Part(text = "You are an AI Intent Auditor for a strict study app. Pass specific academic activities (like 'Reading Chapter 4', 'Calculus'). Reject vague/distracting activities (like 'surfing the web', 'checking things', 'doing stuff'). Return JSON with 'passed' and 'suggestion'."))),
            generationConfig = GenerationConfig(
                responseFormat = ResponseFormat(
                    text = ResponseFormatText(
                        mimeType = "application/json",
                        schema = schema
                    )
                ),
                temperature = 0.1f
            )
        )

        try {
            val response = RetrofitClient.service.generateContent(apiKey, request)
            val jsonText = response.candidates.firstOrNull()?.content?.parts?.firstOrNull()?.text ?: "{}"
            val jsonObj = json.parseToJsonElement(jsonText).jsonObject
            val passed = jsonObj["passed"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
            val suggestion = jsonObj["suggestion"]?.jsonPrimitive?.content ?: ""
            Pair(passed, suggestion)
        } catch (e: Exception) {
            Pair(true, "Error occurred: skipped audit.")
        }
    }

    suspend fun parseReflection(intentStr: String, reflection: String, faceDownCount: Int, totalTime: Long): ReflectionResult = withContext(Dispatchers.IO) {
        val schema = buildJsonObject {
            put("type", "OBJECT")
            putJsonObject("properties") {
                putJsonObject("intentAuditPassed") { put("type", "BOOLEAN") }
                putJsonObject("adjustedGoalSuggestion") { put("type", "STRING") }
                putJsonObject("isDeviceFaceDown") { put("type", "BOOLEAN") }
                putJsonObject("cognitiveObstacleIdentified") { put("type", "STRING") }
                putJsonObject("aiUnstuckTip") { put("type", "STRING") }
            }
        }
        
        val promptText = """
            Original Goal: $intentStr
            User Reflection: $reflection
            Face-down percentage: ${if(totalTime > 0) faceDownCount * 100 / totalTime else 0}%

            Provide the summary following the JSON schema. 'isDeviceFaceDown' is true if percentage is high.
            'aiUnstuckTip' should be a 2-sentence micro-coaching tip tailored to fix their reported study bottleneck.
        """.trimIndent()

        val request = GenerateContentRequest(
            contents = listOf(Content(parts = listOf(Part(text = promptText)))),
            generationConfig = GenerationConfig(
                responseFormat = ResponseFormat(
                    text = ResponseFormatText(
                        mimeType = "application/json",
                        schema = schema
                    )
                ),
                temperature = 0.5f
            )
        )

        try {
            val response = RetrofitClient.service.generateContent(apiKey, request)
            val jsonText = response.candidates.firstOrNull()?.content?.parts?.firstOrNull()?.text ?: "{}"
            val jsonObj = json.parseToJsonElement(jsonText).jsonObject
            ReflectionResult(
                intentAuditPassed = jsonObj["intentAuditPassed"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true,
                adjustedGoalSuggestion = jsonObj["adjustedGoalSuggestion"]?.jsonPrimitive?.content ?: "",
                isDeviceFaceDown = jsonObj["isDeviceFaceDown"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false,
                cognitiveObstacleIdentified = jsonObj["cognitiveObstacleIdentified"]?.jsonPrimitive?.content ?: "None",
                aiUnstuckTip = jsonObj["aiUnstuckTip"]?.jsonPrimitive?.content ?: "Keep going!"
            )
        } catch (e: Exception) {
            ReflectionResult(true, "", true, "Error parsing", "Keep trying!")
        }
    }
}

data class ReflectionResult(
    val intentAuditPassed: Boolean,
    val adjustedGoalSuggestion: String,
    val isDeviceFaceDown: Boolean,
    val cognitiveObstacleIdentified: String,
    val aiUnstuckTip: String
)
