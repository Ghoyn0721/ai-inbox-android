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

    val DIRECT_IM_SOURCES = setOf(SourceType.WECHAT, SourceType.WECOM, SourceType.QQ,
        SourceType.DINGTALK, SourceType.DISCORD)
    private val mentionEveryone = Regex("""@所有人|@?全体成员|@all\b""", RegexOption.IGNORE_CASE)

    fun isDirectImChat(message: NormalizedMessage): Boolean =
        message.chatType == ChatType.DIRECT && message.sourceType in DIRECT_IM_SOURCES

    fun hasMentionAll(body: String): Boolean = mentionEveryone.containsMatchIn(body)

    fun evaluate(message: NormalizedMessage, context: FilterContext): FilterDecision {
        val matches = context.chatRules.filter { it.matches(message) }
        val noise = context.groupNoise
        val protectDirect = noise.protectDirectChats && isDirectImChat(message)
        if (!protectDirect && matches.any { it.action == RuleAction.BLACKLIST }) {
            return FilterDecision(false, "命中黑名单")
        }
        val body = message.body
        if (body.isNullOrBlank() || message.contentKind in listOf(ContentKind.EMPTY,
                ContentKind.HIDDEN_OR_REDACTED, ContentKind.MEDIA_PLACEHOLDER)) {
            return FilterDecision(false, "正文不可用或仅媒体占位")
        }
        val matchedWhitelist = matches.any { it.action == RuleAction.WHITELIST }
        val matchedKeywords = context.keywordRules.filter { it.enabled }.map { it.keyword.trim() }
            .filter { it.isNotEmpty() && body.contains(it, ignoreCase = true) }.distinctBy { it.lowercase() }
        if (!protectDirect && context.policy == AiOutboundPolicy.WHITELIST_ONLY && !matchedWhitelist) {
            return FilterDecision(false, "未命中白名单（仅白名单模式）")
        }
        val mentionAll = message.chatType == ChatType.GROUP && hasMentionAll(body)
        val important = matchedKeywords.isNotEmpty() || mentionAll
        if (message.chatType == ChatType.GROUP) {
            if (!matchedWhitelist && matches.any { it.action == RuleAction.KEYWORDS_ONLY } && !important) {
                return filtered("该群仅看关键词：未命中重要词", RuleAction.KEYWORDS_ONLY.name)
            }
            if (noise.enabled && !(noise.exemptImportantKeywordsAndMentionAll && important)) {
                val word = noise.customMuteKeywords.asSequence().map(String::trim)
                    .firstOrNull { it.isNotEmpty() && body.contains(it, ignoreCase = true) }
                if (word != null) return filtered("群聊屏蔽词：$word", "CUSTOM")
                val category = detectNoise(body.trim(), noise)
                if (category != null) return filtered("群聊注水：${category.label}", category.name)
            }
        }
        return FilterDecision(true, matchedWhitelist = matchedWhitelist, matchedKeywords = matchedKeywords,
            isUrgentFastTrack = matchedWhitelist || important || message.chatType == ChatType.DIRECT)
    }

    private fun filtered(reason: String, category: String) =
        FilterDecision(false, reason, filteredAsGroupNoise = true, matchedNoiseCategory = category)

    private val systemNotice = Regex(
        """加入了群聊|邀请.{0,60}(?:加入群聊|入群)|通过扫描.{0,60}加入群聊|退出了?群聊|被移出群聊|""" +
            """拍了拍|撤回了?(?:一条)?消息|(?:修改|更改)了?群(?:聊名称|名)|改群名"""
    )
    private val redPacketOrCheckin = Regex(
        """\[(?:微信|QQ|群)?红包]|(?:发出|领取|抢到)了?.{0,20}红包|红包提示|^红包$|打卡第\s*\d+\s*天|""" +
            """^(?:(?:每日|今日|已)?打卡(?:成功|完成)?[\s\p{P}\p{S}]*$|#接龙|接龙(?:$|[:：\s])|""" +
            """(?:今日|今天|我的|微信运动|运动)?步数\s*[:：为]?\s*\d+)"""
    )
    private val promotion = Regex(
        """砍一刀|帮.{0,6}砍价|拼单|拼团|(?:扫码|拼多多|帮.{0,5})助力|^助力$|助力一下|淘口令|领券|优惠券|出二手|广告推广"""
    )
    // Restrict the suffix to punctuation and symbols, including joined emoji. Never match an ack prefix alone.
    private const val SYMBOLS = """[\s\p{Z}\p{P}\p{S}\u200D\uFE0E\uFE0F]"""
    private val chatter = Regex(
        """(?:已?收到|好的|好滴|好哒|好嘞|ok(?:ay)?|\+1|谢谢|感谢|辛苦了?|已填|已交|了解|明白|没问题|早安|晚安|""" +
            """顶|蹲|同问|嗯嗯?|哦哦?|好|行|可以|赞|牛的?|厉害|666|加油|支持|哈哈+|呵+|嘻+|233+|www+)?$SYMBOLS*""",
        RegexOption.IGNORE_CASE
    )
    private val stickers = Regex(
        """(?:\[(?:表情|动画表情|微笑|点赞|强|玫瑰|握手|抱拳|偷笑|捂脸|破涕为笑|呲牙|笑脸|大笑|爱心|鼓掌|害羞|""" +
            """憨笑|愉快|可爱|调皮|旺柴|机智|加油|合十|比心|OK|赞|666)]\s*+)++""", RegexOption.IGNORE_CASE
    )

    private fun detectNoise(text: String, noise: GroupNoisePolicy): GroupNoiseCategory? = when {
        noise.filterSystemAndJoinLeave && systemNotice.containsMatchIn(text) -> GroupNoiseCategory.SYSTEM_AND_JOIN_LEAVE
        noise.filterRedPacketAndCheckin && redPacketOrCheckin.containsMatchIn(text) -> GroupNoiseCategory.REDPACKET_AND_CHECKIN
        noise.filterPromoAndBargain && promotion.containsMatchIn(text) -> GroupNoiseCategory.PROMO_AND_BARGAIN
        noise.filterShortAckAndChatter && (chatter.matches(text) || stickers.matches(text)) ->
            GroupNoiseCategory.SHORT_ACK_AND_CHATTER
        else -> null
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
