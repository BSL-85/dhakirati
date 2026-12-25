package com.dhakirati.app.web

import android.webkit.JavascriptInterface
import com.dhakirati.app.data.db.MemoryEntity
import com.dhakirati.app.data.db.PersonaEntity
import com.dhakirati.app.data.db.ProjectEntity
import com.dhakirati.app.data.prefs.AppSettings
import org.json.JSONArray
import org.json.JSONObject

data class InjectionEvent(
    val timestamp: Long,
    val url: String,
    val memoryCount: Int,
    val hasInstructions: Boolean,
    val projectName: String,
    val personaName: String,
    val payloadType: String,
    val preview: String,
    val count: Int
)

object InjectionPayloadBuilder {

    fun buildConfigJson(
        settings: AppSettings,
        memories: List<MemoryEntity>,
        activeProject: ProjectEntity?,
        activePersona: PersonaEntity?
    ): String {
        val linkedIds = activeProject?.parsedMemoryIds().orEmpty()
        val hasProjectFilter = activeProject != null && linkedIds.isNotEmpty()

        val memoriesArray = JSONArray()
        memories
            .filter { it.enabled }
            .forEach { mem ->
                val isProjectLinked = hasProjectFilter && linkedIds.contains(mem.id)
                // عند تفعيل مشروع له ذاكرات محددة، نضمّن الذاكرات المرتبطة فقط؛ وإلا نضمّن جميع الذاكرات المفعّلة
                if (!hasProjectFilter || isProjectLinked) {
                    memoriesArray.put(
                        JSONObject().apply {
                            put("id", mem.id)
                            put("text", mem.text)
                            put("tags", mem.tags)
                            put("enabled", mem.enabled)
                            put("projectLinked", isProjectLinked)
                        }
                    )
                }
            }

        return JSONObject().apply {
            put("memoryEnabled", settings.memoryEnabled)
            put("autoInject", settings.autoInject)
            put("injectOnlyFirstTurn", settings.injectOnlyFirstTurn)
            put("instructions", settings.instructions)
            put("projectName", activeProject?.name.orEmpty())
            put("projectInstructions", activeProject?.instructions.orEmpty())
            put("personaName", activePersona?.name.orEmpty())
            put("personaInstructions", activePersona?.instructions.orEmpty())
            put("memories", memoriesArray)
        }.toString()
    }

    fun buildReadablePreview(
        settings: AppSettings,
        memories: List<MemoryEntity>,
        activeProject: ProjectEntity?,
        activePersona: PersonaEntity?
    ): String {
        if (!settings.autoInject) {
            return "الحقن التلقائي متوقف حالياً، لن يُضاف أي سياق إلى الطلبات الصادرة."
        }

        val linkedIds = activeProject?.parsedMemoryIds().orEmpty()
        val hasProjectFilter = activeProject != null && linkedIds.isNotEmpty()
        val effectiveMemories = if (!settings.memoryEnabled) {
            emptyList()
        } else {
            memories.filter { it.enabled && (!hasProjectFilter || linkedIds.contains(it.id)) }
        }

        val sections = mutableListOf<String>()
        if (activePersona != null && activePersona.instructions.isNotBlank()) {
            sections += "الشخصية النشطة (${activePersona.name}):\n${activePersona.instructions}"
        }
        if (settings.instructions.isNotBlank()) {
            sections += "تعليمات دائمة:\n${settings.instructions.trim()}"
        }
        if (activeProject != null && activeProject.instructions.isNotBlank()) {
            sections += "تعليمات المشروع (${activeProject.name}):\n${activeProject.instructions.trim()}"
        }
        if (effectiveMemories.isNotEmpty()) {
            val memLines = effectiveMemories.take(20).joinToString("\n") { m ->
                val tag = if (m.tags.isNotBlank()) " [الوسوم: ${m.tags.trim()}]" else ""
                "- ${m.text.trim()}$tag"
            }
            sections += "ذاكرة المستخدم (${effectiveMemories.size}):\n$memLines"
        }

        return if (sections.isEmpty()) {
            "لا توجد تعليمات أو ذاكرات مفعّلة للحقن حالياً."
        } else {
            "【سياق ذاكرتي — تعليمات دائمة】\n\n" +
                sections.joinToString("\n\n") +
                "\n\n【نهاية سياق ذاكرتي】"
        }
    }

    fun parseInjectionEvent(json: String): InjectionEvent? {
        return try {
            val obj = JSONObject(json)
            InjectionEvent(
                timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
                url = obj.optString("url", ""),
                memoryCount = obj.optInt("memoryCount", 0),
                hasInstructions = obj.optBoolean("hasInstructions", false),
                projectName = obj.optString("projectName", ""),
                personaName = obj.optString("personaName", ""),
                payloadType = obj.optString("payloadType", ""),
                preview = obj.optString("preview", ""),
                count = obj.optInt("count", 0)
            )
        } catch (_: Exception) {
            null
        }
    }
}

class DeepSeekWebBridge(
    private val configProvider: () -> String,
    private val onEvent: (InjectionEvent) -> Unit
) {
    @JavascriptInterface
    fun getConfigJson(): String = configProvider()

    @JavascriptInterface
    fun onInjectionEvent(eventJson: String) {
        InjectionPayloadBuilder.parseInjectionEvent(eventJson)?.let(onEvent)
    }
}
