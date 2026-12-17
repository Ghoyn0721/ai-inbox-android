package com.aiinbox.core.contract

data class StatusPreset(val id: String, val label: String, val description: String)

object StatusKeywordPresets {
    val presets = listOf(
        StatusPreset("intern", "大三备考 + 找实习", "大三，准备期末考试和课程作业，同时关注实习招聘与面试安排。"),
        StatusPreset("research", "研究生 / 实验室", "研究生，在实验室做科研，关注导师组会、实验排期和论文投稿。"),
        StatusPreset("club", "社团 / 班委 / 竞赛", "担任班委，负责社团活动和竞赛报名、材料提交与现场协调。"),
        StatusPreset("team", "职场 / 项目协作", "参与产品研发，负责项目交付、客户沟通、需求评审与上线。")
    )

    private data class Domain(val cues: List<String>, val group: KeywordSuggestionGroup)

    private fun domain(category: String, cues: String, keywords: String) =
        Domain(cues.split(" "), KeywordSuggestionGroup(category, keywords.split(" ")))

    private val domains = listOf(
        domain("课程与考试", "考试 备考 期末 考研 作业 课程 上课 复习",
            "考试 考场 准考证 补考 调课 作业 实验报告 选课 签到 成绩复核 复试 调剂"),
        domain("求职与实习", "实习 秋招 春招 校招 面试 求职 招聘",
            "实习 内推 网申 简历筛选 笔试 测评 面试 复面 offer 录用 签约 入职"),
        domain("科研与实验室", "研究生 科研 论文 实验室 导师 组会 读研",
            "导师 组会 开题 中期检查 答辩 实验排期 仪器预约 论文 投稿 返修 审稿意见 结题"),
        domain("组织与竞赛", "社团 班委 竞赛 活动 比赛",
            "班会 团支书 活动报名 志愿时长 经费报销 场地申请 竞赛 组队 初赛 决赛 材料提交 签到"),
        domain("项目协作", "职场 上班 项目 客户 研发 产品 工作",
            "需求评审 排期 里程碑 联调 提测 上线 回滚 故障 客户反馈 验收 交付 会议变更"),
        domain("生活与账单", "租房 快递 生活 账单 房租",
            "房租 续租 退租 押金 报修 停水 停电 水电费 快递 取件码 账单 还款日")
    )

    fun generateOffline(statusText: String): KeywordGenerationResult {
        val matched = domains.filter { it.cues.any(statusText::contains) }.map { it.group }
        val groups = matched.ifEmpty {
            listOf(domains.first().group, KeywordSuggestionGroup("日常事务",
                listOf("截止", "需回复", "缴费", "面试", "会议变更", "材料提交", "账单", "快递")))
        }
        val seen = mutableSetOf<String>()
        return KeywordGenerationResult(groups.map { group ->
            group.copy(keywords = group.keywords.map(String::trim).filter { it.isNotEmpty() && seen.add(it.lowercase()) })
        }, fromAi = false, note = "本地模板")
    }
}
