package com.aiinbox.core.contract

enum class AiOutboundPolicy { ALL_EXCEPT_BLACKLIST, WHITELIST_ONLY }
enum class RuleAction { WHITELIST, KEYWORDS_ONLY, BLACKLIST }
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

enum class GroupNoiseCategory(val label: String, val examples: String) {
    SHORT_ACK_AND_CHATTER("水群短句与附和", "收到、+1、好的、哈哈、纯表情等"),
    PROMO_AND_BARGAIN("砍价拼单与广告推广", "砍一刀、助力、淘口令、领券、出二手等"),
    REDPACKET_AND_CHECKIN("红包打卡与接龙刷屏", "红包提示、每日打卡、步数、刷屏接龙等"),
    SYSTEM_AND_JOIN_LEAVE("进退群与系统杂项", "邀请入群、拍了拍、撤回消息、改群名等")
}

data class GroupNoiseLifePack(val id: String, val label: String, val keywords: List<String>)

object GroupNoisePresets {
    val packs = listOf(
        GroupNoiseLifePack("food", "外卖与拼单", listOf("拼单", "外卖红包", "点外卖", "凑单", "拼团")),
        GroupNoiseLifePack("gaming", "游戏开黑", listOf("开黑", "上号", "打游戏", "王者", "吃鸡", "五排", "排位")),
        GroupNoiseLifePack("campus", "校园闲置与跑腿", listOf("出二手", "出闲置", "代拿", "代取", "拼车", "求购", "转卖", "转租")),
        GroupNoiseLifePack("vote", "转发助力与投票", listOf("帮投票", "投一票", "集赞", "帮助力", "砍一刀", "扫码助力"))
    )
}

data class GroupNoisePolicy(
    val protectDirectChats: Boolean = true,
    val enabled: Boolean = true,
    val filterShortAckAndChatter: Boolean = true,
    val filterPromoAndBargain: Boolean = true,
    val filterRedPacketAndCheckin: Boolean = true,
    val filterSystemAndJoinLeave: Boolean = true,
    val exemptImportantKeywordsAndMentionAll: Boolean = true,
    val customMuteKeywords: List<String> = emptyList()
) {
    fun filters(category: GroupNoiseCategory): Boolean = when (category) {
        GroupNoiseCategory.SHORT_ACK_AND_CHATTER -> filterShortAckAndChatter
        GroupNoiseCategory.PROMO_AND_BARGAIN -> filterPromoAndBargain
        GroupNoiseCategory.REDPACKET_AND_CHECKIN -> filterRedPacketAndCheckin
        GroupNoiseCategory.SYSTEM_AND_JOIN_LEAVE -> filterSystemAndJoinLeave
    }
}

data class FilterContext(
    val policy: AiOutboundPolicy = AiOutboundPolicy.ALL_EXCEPT_BLACKLIST,
    val chatRules: List<ChatRule> = emptyList(),
    val keywordRules: List<KeywordRule> = emptyList(),
    val groupNoise: GroupNoisePolicy = GroupNoisePolicy()
)

data class FilterDecision(
    val sendToAi: Boolean,
    val skipReason: String? = null,
    val matchedWhitelist: Boolean = false,
    val matchedKeywords: List<String> = emptyList(),
    val isUrgentFastTrack: Boolean = false,
    val filteredAsGroupNoise: Boolean = false,
    val matchedNoiseCategory: String? = null
)
