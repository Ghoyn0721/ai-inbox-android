package com.aiinbox.core.contract

class WeChatWeComNotificationParser : NotificationParser {
    private val fold = Regex("""^\[(\d+)(?:条|\s+messages?)\]\s*""", RegexOption.IGNORE_CASE)
    private val groupPrefix = Regex("""^([^\s:：\[\]]{1,24})\s*[:：]\s*(.+)$""", RegexOption.DOT_MATCHES_ALL)
    private val foldedPrefix = Regex("""^([^:：\r\n\[\]]{1,20})[:：]\s*(.+)$""", RegexOption.DOT_MATCHES_ALL)
    private val time = Regex("""(?:上午|下午|晚上|早上)?\s*\d+(?:点|时|[ap]m)?""", RegexOption.IGNORE_CASE)
    private val labels = setOf("时间", "地点", "提示", "通知", "主题", "标题", "会议时间", "会议地点", "日期", "内容")
    private val uriSchemes = setOf("http", "https", "ftp", "mailto", "tel", "weixin")
    private val hidden = Regex(
        """你收到(?:了)?(?:一|\d+)条(?:新)?消息|(?:企业)?微信收到\d+条消息|收到\d+条新消息|有\d+个联系人发来\d+条消息|QQ收到\d+条(?:新)?消息|You have a new message|\d+ new messages?""",
        RegexOption.IGNORE_CASE
    )
    private val media = Regex(
        """^\[(?:图片|语音|视频|文件|动画表情|表情|链接|聊天记录|小程序|位置|名片|红包|转账|合并转发|分享|戳一戳|图文消息|Photo|Voice|Video|File|Sticker|Link|Location)\]""",
        RegexOption.IGNORE_CASE
    )

    private val emailNotice = Regex(
        """(?:你)?收到(?:了)?(?:一|\d+)封新邮件|\d+ new messages?""", RegexOption.IGNORE_CASE
    )
    private val genericMailTitle = Regex("""QQ\s*邮箱|QQ Mail|Gmail|新邮件|新邮件通知|New mail""", RegexOption.IGNORE_CASE)

    override fun parse(snapshot: RawNotificationSnapshot, options: ParseOptions): ParseOutcome = with(snapshot) {
        val source = SourceType.fromPackageName(packageName, options.selfTestPackage)
        if (source !in MessageFilterEngine.DIRECT_IM_SOURCES && source !in setOf(SourceType.GITHUB,
                SourceType.QQ_MAIL, SourceType.GMAIL, SourceType.SELF_TEST)) {
            return ParseOutcome.Ignored("unsupported_package")
        }
        if (isOngoing && options.ignoreOngoing) return ParseOutcome.Ignored("ongoing_notification")
        if (isGroupSummary && options.ignoreGroupSummary) return ParseOutcome.Ignored("group_summary")

        val lines = textLines.filter(String::isNotBlank)
        val parsed = when {
            source == SourceType.QQ_MAIL || source == SourceType.GMAIL -> normalizeEmail(source, lines)
            source == SourceType.GITHUB -> listOf(normalizeGitHub(lines))
            messages.isNotEmpty() -> messages.map { normalize(source, it.text, it) }
            lines.isNotEmpty() && bigText.isNullOrBlank() ->
                lines.map { normalize(source, it, note = "inbox_style_line") }
            else -> {
                val selected = bigText?.takeIf { it.isNotBlank() && (text.isNullOrBlank() || it.length > text.length) }
                    ?: text?.takeIf(String::isNotBlank)
                val fallback = selected == null && !tickerText.isNullOrBlank()
                listOf(normalize(source, if (fallback) tickerText else selected ?: text,
                    note = if (fallback) "ticker_text_fallback" else null))
            }
        }
        ParseOutcome.Parsed(parsed, parsed.firstNotNullOfOrNull { it.parseNotes })
    }

    private fun String?.clean() = this?.trim()?.takeIf(String::isNotEmpty)

    private fun String.isRedacted() =
        contains("Sensitive notification content hidden", true) || contains("敏感通知内容已隐藏")

    private fun RawNotificationSnapshot.normalizeGitHub(lines: List<String>): NormalizedMessage {
        val rawTitle = title.clean()?.takeUnless { it.equals("GitHub", ignoreCase = true) }
            ?: titleBig.clean() ?: conversationTitle.clean() ?: title.clean()
        val cleanTitle = rawTitle?.takeUnless { it.isRedacted() }
        val raw = bigText.clean() ?: text.clean() ?: lines.joinToString("\n").clean()
        val (status, kind) = when {
            rawTitle?.isRedacted() == true || raw?.isRedacted() == true ->
                CaptureStatus.SENSITIVE_REDACTED to ContentKind.HIDDEN_OR_REDACTED
            isGroupSummary -> CaptureStatus.GROUP_SUMMARY to ContentKind.SUMMARY
            raw == null -> CaptureStatus.BODY_HIDDEN to ContentKind.EMPTY
            hidden.matches(raw) -> CaptureStatus.BODY_HIDDEN to ContentKind.HIDDEN_OR_REDACTED
            cleanTitle == null -> CaptureStatus.PARTIAL to ContentKind.TEXT
            else -> CaptureStatus.COMPLETE to ContentKind.TEXT
        }
        val group = isGroupConversation == true
        return NormalizedMessage(
            SourceType.GITHUB, packageName, notificationKey, notificationId, tag, groupKey,
            if (group) ChatType.GROUP else ChatType.UNKNOWN, cleanTitle, cleanTitle.takeIf { group },
            cleanTitle, raw.takeUnless { kind == ContentKind.HIDDEN_OR_REDACTED }, rawTitle, raw,
            postTimeMillis, null, null, status, kind, if (cleanTitle == null) "title_unavailable" else null,
            diagnosticMetaJson
        )
    }

    private fun RawNotificationSnapshot.normalizeEmail(
        source: SourceType, lines: List<String>
    ): List<NormalizedMessage> {
        val rawTitle = title?.takeIf(String::isNotBlank) ?: titleBig
        val titles = listOfNotNull(title.clean(), titleBig.clean())
        val cleanTitle = titles.firstOrNull {
            !genericMailTitle.matches(it) && !emailNotice.matches(it) && !it.isRedacted()
        }
        val inbox = lines.isNotEmpty() && bigText.isNullOrBlank()
        val sender = cleanTitle.takeUnless { inbox || isGroupSummary }
        val subject = text.clean()
        val big = bigText.clean()
        val entries = if (inbox) lines else listOf(when {
            big == null -> subject
            subject == null || big.startsWith(subject) -> big
            else -> "$subject\n$big"
        })
        return entries.map { raw ->
            val body = raw.clean()
            val noticeOnly = if (body == null) titles.any(emailNotice::matches) else emailNotice.matches(body)
            val (status, kind) = when {
                body?.isRedacted() == true || titles.any { it.isRedacted() } ->
                    CaptureStatus.SENSITIVE_REDACTED to ContentKind.HIDDEN_OR_REDACTED
                noticeOnly ->
                    CaptureStatus.BODY_HIDDEN to ContentKind.HIDDEN_OR_REDACTED
                body == null -> CaptureStatus.BODY_HIDDEN to ContentKind.EMPTY
                isGroupSummary -> CaptureStatus.GROUP_SUMMARY to ContentKind.SUMMARY
                sender == null -> CaptureStatus.PARTIAL to ContentKind.TEXT
                else -> CaptureStatus.COMPLETE to ContentKind.TEXT
            }
            NormalizedMessage(
                source, packageName, notificationKey, notificationId, tag, groupKey,
                if (sender == null) ChatType.UNKNOWN else ChatType.DIRECT,
                cleanTitle ?: subText.clean(), null, sender, body.takeUnless { kind == ContentKind.HIDDEN_OR_REDACTED },
                rawTitle, raw, postTimeMillis, null, null, status, kind,
                when {
                    inbox -> "email_inbox_line"
                    sender == null -> "sender_unavailable"
                    else -> null
                }, diagnosticMetaJson
            )
        }
    }

    private fun RawNotificationSnapshot.normalize(
        source: SourceType,
        raw: String?,
        item: RawMessagingItem? = null,
        note: String? = null
    ): NormalizedMessage {
        val notes = mutableListOf<String>()
        if (note != null) notes += note
        val originalTitle = title?.takeIf(String::isNotBlank) ?: titleBig
        val cleanTitle = originalTitle.clean()
        val conversation = conversationTitle.clean()
        var sender = item?.sender.clean()
        val chat = when {
            isGroupConversation == true -> ChatType.GROUP
            isGroupConversation == false -> ChatType.DIRECT
            item != null && conversation != null && sender != null && conversation != sender -> ChatType.GROUP
            else -> ChatType.UNKNOWN
        }
        val label = if (item != null) conversation ?: cleanTitle else cleanTitle
        var body = raw.orEmpty().trim()
        val prefix = fold.find(body)
        val count = prefix?.groupValues?.get(1)?.toIntOrNull()
        if (prefix != null && count != null) body = body.drop(prefix.value.length).trim()
        var partial = (count ?: 0) > 1
        if (partial) notes += "earlier_folded_messages_may_be_missing"

        if (chat == ChatType.DIRECT && sender == null) {
            sender = if (item == null) cleanTitle else title.clean()
        }
        if (item == null && chat != ChatType.DIRECT) {
            val match = when {
                chat == ChatType.GROUP -> groupPrefix.matchEntire(body)
                count != null -> foldedPrefix.matchEntire(body)
                else -> null
            }
            val token = match?.groupValues?.get(1).clean()
            val bodyCandidate = match?.groupValues?.get(2).clean()
            if (token != null && bodyCandidate != null && !time.matches(token) &&
                !bodyCandidate.startsWith("//") && token.lowercase() !in uriSchemes &&
                (chat == ChatType.GROUP || token !in labels)
            ) {
                sender = token
                body = bodyCandidate
                if (chat == ChatType.UNKNOWN) notes += "sender_inferred_from_folded_prefix"
            }
        }
        if (sender == null) {
            notes += if (chat == ChatType.UNKNOWN) "chat_type_and_sender_unconfirmed" else "sender_unavailable"
        } else if (chat == ChatType.UNKNOWN && item != null) {
            notes += "chat_type_unconfirmed"
        }
        partial = partial || sender == null || chat == ChatType.UNKNOWN
        val (status, kind) = when {
            isGroupSummary -> CaptureStatus.GROUP_SUMMARY to ContentKind.SUMMARY
            body.isBlank() -> CaptureStatus.BODY_HIDDEN to ContentKind.EMPTY
            body.isRedacted() ->
                CaptureStatus.SENSITIVE_REDACTED to ContentKind.HIDDEN_OR_REDACTED
            hidden.matches(body) -> CaptureStatus.BODY_HIDDEN to ContentKind.HIDDEN_OR_REDACTED
            media.containsMatchIn(body) -> {
                notes += "binary_content_unavailable"
                CaptureStatus.MEDIA_PLACEHOLDER to ContentKind.MEDIA_PLACEHOLDER
            }
            partial -> CaptureStatus.PARTIAL to ContentKind.TEXT
            else -> CaptureStatus.COMPLETE to ContentKind.TEXT
        }
        val visible = body.takeUnless { it.isBlank() || kind == ContentKind.HIDDEN_OR_REDACTED }
        val group = when {
            chat != ChatType.GROUP -> null
            item == null -> cleanTitle
            else -> conversation ?: cleanTitle.takeIf { isGroupConversation == true }
        }
        return NormalizedMessage(
            source, packageName, notificationKey, notificationId, tag, groupKey, chat, label,
            group, sender, visible, originalTitle, raw, postTimeMillis, item?.timestampMillis,
            count, status, kind, notes.joinToString("; ").clean(), diagnosticMetaJson
        )
    }
}
