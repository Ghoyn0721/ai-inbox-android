package com.aiinbox.core.contract

object MessageFilterEngine {
    private fun ChatRule.matches(m: NormalizedMessage): Boolean {
        if (!enabled || value.isBlank() || (sourceType != null && sourceType != m.sourceType)) return false
        fun exact(field: String?) = value.trim().equals(field?.trim(), ignoreCase = true)
        return when (target) {
            RuleMatchTarget.CONVERSATION -> exact(m.conversationLabel)
            RuleMatchTarget.SENDER -> exact(m.sender)
            RuleMatchTarget.GROUP -> exact(m.groupName)
            RuleMatchTarget.ANY -> exact(m.conversationLabel) || exact(m.groupName) || exact(m.sender)
        }
    }

    fun evaluate(message: NormalizedMessage, context: FilterContext): FilterDecision {
        val matches = context.chatRules.filter { it.matches(message) }
        if (matches.any { it.action == RuleAction.BLACKLIST }) return FilterDecision(false, "命中黑名单")
        val body = message.body
        if (body.isNullOrBlank() || message.contentKind in listOf(ContentKind.EMPTY,
                ContentKind.HIDDEN_OR_REDACTED, ContentKind.MEDIA_PLACEHOLDER)) {
            return FilterDecision(false, "正文不可用或仅媒体占位")
        }
        val allowed = matches.any { it.action == RuleAction.WHITELIST }
        if (context.policy == AiOutboundPolicy.WHITELIST_ONLY && !allowed) {
            return FilterDecision(false, "未命中白名单（仅白名单模式）")
        }
        val keywords = context.keywordRules.filter { it.enabled }.map { it.keyword.trim() }
            .filter { it.isNotEmpty() && body.contains(it, ignoreCase = true) }.distinctBy { it.lowercase() }
        return FilterDecision(true, matchedWhitelist = allowed, matchedKeywords = keywords,
            isUrgentFastTrack = allowed || keywords.isNotEmpty() || message.chatType == ChatType.DIRECT)
    }

    fun localFallbackAnalysis(message: NormalizedMessage, matchedKeywords: List<String>, reasonPrefix: String,
        corrections: List<UserCorrectionHint> = emptyList()): AiAnalysisResult {
        val text = message.body.orEmpty().trim()
        val hint = corrections.firstOrNull { it.matches(message) }
        val (priority, reason) = when {
            hint != null -> hint.newPriority to "参考最近会话纠错"
            matchedKeywords.isNotEmpty() -> PriorityLevel.P1 to "命中重要关键词"
            message.chatType == ChatType.DIRECT -> {
                val email = message.sourceType == SourceType.QQ_MAIL || message.sourceType == SourceType.GMAIL
                PriorityLevel.P1 to if (email) "单封邮件" else "私聊消息"
            }
            text.length <= 4 -> PriorityLevel.P3 to "简短消息"
            else -> PriorityLevel.P2 to "一般消息"
        }
        return AiAnalysisResult(priority, text.take(80), "$reasonPrefix · $reason", false, null,
            deadline = null, originalQuote = text.take(120), confidence = 0.4, isFallback = true)
    }
}
