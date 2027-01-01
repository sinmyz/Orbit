package com.mobiinfer.demo.tools

import com.mobiinfer.demo.LocalServerChatClient

/**
 * Lets the model pause and ask the foreground user a single focused question.
 * The answer is returned as the tool result; the model then continues the turn.
 */
fun interface AskUserPrompter {
    suspend fun ask(question: String, options: List<String>, allowFreeText: Boolean): String?
}

class AskUserTool(
    private val prompter: AskUserPrompter,
) : ToolHandler {

    companion object {
        const val NAME: String = "ask_user"
        private const val MAX_QUESTION_CHARS = 1_000
        private const val MAX_OPTIONS = 6
        private const val MAX_OPTION_CHARS = 160
        private const val MAX_ANSWER_CHARS = 4_000
    }

    override suspend fun execute(
        request: ToolCallRequest,
        context: ToolExecutionContext,
    ): ToolExecutionResult {
        val parsed = runCatching {
            LocalServerChatClient.MinimalJson.parse(request.argumentsJson) as? Map<*, *>
        }.getOrNull()

        val question = (parsed?.get("question") as? String)?.trim().orEmpty()
        if (question.isEmpty()) {
            return failure(request, "ask_user requires a non-empty question.")
        }
        if (question.length > MAX_QUESTION_CHARS) {
            return failure(request, "ask_user question is too long.")
        }

        val rawOptions = parsed?.get("options") as? List<*>
        val options = rawOptions
            ?.mapNotNull { it as? String }
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.take(MAX_OPTIONS)
            ?.map { it.take(MAX_OPTION_CHARS) }
            .orEmpty()
        // The UI always offers a custom-answer field; allow_free_text is
        // advisory and kept for schema compatibility.
        val allowFreeText = parsed?.get("allow_free_text") as? Boolean ?: true

        val answer = prompter.ask(question, options, allowFreeText)
        if (answer == null) {
            return failure(request, "User dismissed the question.")
        }
        val trimmed = answer.trim().take(MAX_ANSWER_CHARS)
        return ToolExecutionResult(
            callId = request.callId,
            toolName = NAME,
            content = if (trimmed.isEmpty()) {
                "User answered with an empty response."
            } else {
                "User answer: $trimmed"
            },
            isError = false,
        )
    }

    private fun failure(request: ToolCallRequest, message: String): ToolExecutionResult =
        ToolExecutionResult(
            callId = request.callId,
            toolName = NAME,
            content = message,
            isError = true,
        )
}
