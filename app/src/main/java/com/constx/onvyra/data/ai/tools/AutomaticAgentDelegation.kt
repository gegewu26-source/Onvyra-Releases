package com.constx.onvyra.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart

internal fun createAutomaticAgentDelegationTool(
    runWorkflow: suspend (List<Subtask>) -> String?,
): Tool = Tool(
    name = DELEGATE_SUBTASKS_TOOL,
    description = """
        Delegate independent parts of the user's current task when parallel work or an independent
        check would materially improve the outcome. Decide based on the task even when the user
        did not mention subagents. Answer simple questions and do tightly coupled work yourself.
        Use a single call with all useful assignments. For each worker, supply a distinct name and
        a self-contained assignment, including the facts and input that worker actually needs.
        Keep shared-state changes disjoint and defer dependent actions until the workers return.
        Use the returned evidence, verify results where needed, and give the user the final answer.
    """.trimIndent(),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("tasks", buildJsonObject {
                    put("type", "array")
                    put("minItems", 1)
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("additionalProperties", false)
                        put("properties", buildJsonObject {
                            put("name", buildJsonObject {
                                put("type", "string")
                                put("description", "Distinct short worker name in the user's language")
                            })
                            put("assignment", buildJsonObject {
                                put("type", "string")
                                put("description", "Independent assignment with relevant context and verification criteria")
                            })
                        })
                        put("required", JsonArray(listOf(JsonPrimitive("name"), JsonPrimitive("assignment"))))
                    })
                })
            },
            required = listOf("tasks"),
        )
    },
    execute = { args ->
        val tasks = runCatching { parseSubtasks(args, maximum = null) }.getOrDefault(emptyList())
        val handoff = if (tasks.isEmpty()) {
            "Supply a nonempty tasks array with distinct worker names and valid independent assignments."
        } else runWorkflow(tasks) ?: "Delegation is no longer available for this request. Continue from the latest user input."
        listOf(UIMessagePart.Text(handoff))
    },
)
