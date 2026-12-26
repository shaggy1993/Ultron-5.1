package com.ultron.ai

data class UltronAiResult(
    val spokenReply: String,
    val action: String? = null,
    val arg1: String? = null,
    val arg2: String? = null,
    val modelUsed: String? = null
)
