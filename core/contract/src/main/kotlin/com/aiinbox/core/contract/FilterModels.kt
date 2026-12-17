package com.aiinbox.core.contract

enum class AiOutboundPolicy { ALL_EXCEPT_BLACKLIST, WHITELIST_ONLY }
enum class RuleAction { WHITELIST, BLACKLIST }
enum class RuleMatchTarget { CONVERSATION, SENDER, GROUP, ANY }

data class ChatRule(
    val value: String,
    val action: RuleAction,
    val target: RuleMatchTarget = RuleMatchTarget.ANY,
    val sourceType: SourceType? = null,
    val enabled: Boolean = true
)

data class KeywordRule(val keyword: String, val enabled: Boolean = true)

object DefaultCampusKeywords {
    val words = listOf("考试", "补考", "缓考", "作业", "实验报告", "截止", "DDL", "签到", "考勤", "请假",
        "填表", "问卷", "奖学金", "竞赛", "实习", "通知", "班会", "学分", "缴费", "核对")
}

data class FilterContext(
    val policy: AiOutboundPolicy = AiOutboundPolicy.ALL_EXCEPT_BLACKLIST,
    val chatRules: List<ChatRule> = emptyList(),
    val keywordRules: List<KeywordRule> = emptyList()
)

data class FilterDecision(
    val sendToAi: Boolean,
    val skipReason: String? = null,
    val matchedWhitelist: Boolean = false,
    val matchedKeywords: List<String> = emptyList(),
    val isUrgentFastTrack: Boolean = false
)
