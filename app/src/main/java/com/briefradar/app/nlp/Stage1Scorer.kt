package com.briefradar.app.nlp

import com.briefradar.app.data.db.BriefBucket
import com.briefradar.app.data.db.SelfProfileEntity
import com.briefradar.app.flow.TaskExtractor

data class Stage1Result(
    val keepForAi: Boolean,
    val totalScore: Float,
    val assignedScore: Float,
    val planScore: Float,
    val deadlineScore: Float,
    val hintBucket: BriefBucket?,
    val chronoMatch: ChronoMatch?,
    val userAddressed: Boolean
)

/**
 * Stage 1 burst filter + deterministic Hinglish/English scorer.
 *
 * When a local LLM (Qwen2.5-1.5B or SmolLM2-135M) is active, Stage 1 acts strictly as a
 * noise blocklist so all meaningful 3+ word Hinglish/casual messages reach Stage 2.
 * When no LLM is active, it uses upgraded Indian SMS/Hinglish shorthand rules to score bursts.
 */
object Stage1Scorer {

    private val PLACEHOLDER_NOISE_RX = Regex(
        """^(?:(?:\d+\s+)?new\s+messages?|checking\s+for\s+(?:new\s+)?messages?\.{0,3}|tap\s+(?:to|here\s+to)\s+(?:view|open|read).*|you\s+have\s+(?:\d+\s+)?(?:new|unread)\s+messages?)$""",
        RegexOption.IGNORE_CASE
    )

    private val PURE_GREETING_NOISE_RX = Regex(
        """^(?:good\s+(?:morning|afternoon|evening|night)|happy\s+birthday)[!.,?\s]*$""",
        RegexOption.IGNORE_CASE
    )

    private val PURE_CHATTER_WORDS = setOf(
        "ok", "okay", "k", "kk", "hmm", "hmmm", "lol", "lmao", "rofl", "haha", "hahaha",
        "haan", "hn", "ha", "ji", "nice", "great", "cool", "thanks", "thank", "you", "thx", "ty",
        "welcome", "wc", "gm", "gn", "good", "morning", "night", "happy", "birthday", "bye", "gnite",
        "same", "true", "yep", "yup", "nope", "nah", "achha", "accha", "theek", "thik", "sahi",
        "bro", "bhai", "yaar", "pic", "here"
    )

    private val DEADLINE_PATTERNS = listOf(
        Regex("""\b(deadline|last\s+date|last\s+call|final\s+call|due\s+(?:date|by|on)|submit|submission|portal\s+closes|closing\s+soon|exam|test|viva|quiz|assignment|lab\s+file|report\s+due|mandatory|compulsory|must\s+(?:visit|submit|complete|fill|register|attend|log\s*in))\b"""),
        Regex("""\b(baje\s+tak|aaj\s+raat(?:\s+tak)?|kal\s+tak|before\s+night|by\s+tonight|by\s+eod|eod|abhi\s+bhej|asap|urgent|sharp\s+\d)\b""")
    )

    private val PLAN_PATTERNS = listOf(
        Regex("""\b(rescheduled?|postponed?|preponed?|cancel(?:led)?|shifted|shift\s+(?:kar|ho\s+gaya)|moved\s+to|venue|location|room\s+no|meet(?:ing)?\s+at|meet\s+the|visit\s+the|report\s+to|plan\s+change|timing|holiday|orientation|workshop|seminar|between\s+\d{1,2}(?::\d{2})?\s*(?:am|pm|noon)|bhabha\s+block|admission\s+cell)\b"""),
        Regex("""\b(milte(?:\s+hain)?|chalte(?:\s+hain)?|aa\s+jana|milna|chalega\s+kya|confirm\s+karo|batao|in\s+or\s+out|aa\s+raha|aa\s+rha|kitne\s+baje|ki\s+jagah)\b"""),
        Regex("""\b(lab|class|meeting|call|viva|exam|test)\s+(?:hogi|hoga|cancel)\b""")
    )

    private val ASSIGNED_PATTERNS = listOf(
        Regex("""\b(can\s+you|could\s+you|please\s+send|please\s+do|your\s+turn|assigned\s+to\s+you|handle\s+this|take\s+care\s+of)\b"""),
        Regex("""\b((?:bana|bna|bhej|kar|kr|dekh|bhar)\s+(?:de(?:ga|gi|na)?|di[y]?o|le(?:na)?)|karna\s+hai|tu\s+kar|puch\s+lena)\b"""),
        Regex("""\b(?:mam|ma'am|sir|prof)\s+ne\s+(?:bola|bole)\b""")
    )

    private val REMINDER_PATTERNS = listOf(
        Regex("""\b(remind(?:\s+me)?|reminder|remember\s+to|don'?t\s+forget|dont\s+forget|yaad\s+(?:se|rakhna|dilana)|bhulna\s+mat|bhoolna\s+mat|mat\s+bhulna)\b"""),
        Regex("""\b(bring|carry|pack|pick\s*up|pickup|buy|purchase|get|pay|recharge|renew|drop\s+off|collect)\b"""),
        Regex("""\b(leke\s+(?:aana?|aaio|aao|aa|jana|ja)|le\s+(?:aana?|aaio|aao|aa|jana|ja)|rakh\s+lena|le\s+lena|karwa\s+lena|laana)\b""")
    )

    private val DIRECT_SECOND_PERSON = Regex("""\b(tu|tum|aap|tere\s+ko|tujhe|you|your)\b""")
    private val OTHER_PERSON_TARGET_RX = Regex("""^(?:@)?([a-z]{2,18})[\s,:]+(?:tu|tum|aap|please|pls|plz)\b""")
    private val AT_MENTION_RX = Regex("""@([a-z0-9_]{2,20})\b""")
    private val NON_NAME_TARGETS = setOf(
        "bhai", "yaar", "bro", "guys", "team", "everyone", "all", "sab", "sabko",
        "sir", "mam", "maam", "prof", "pls", "please", "plz", "hey", "hi", "hello", "sun", "listen"
    )

    fun isTargetedAtOtherPerson(
        canon: String,
        aliases: List<String>
    ): Boolean {
        val aliasSet = aliases.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        OTHER_PERSON_TARGET_RX.find(canon.trim())?.let { m ->
            val target = m.groupValues[1].lowercase()
            if (target !in NON_NAME_TARGETS && target !in aliasSet) {
                return true
            }
        }
        val atMentions = AT_MENTION_RX.findAll(canon).map { it.groupValues[1].lowercase() }.toList()
        if (atMentions.isNotEmpty() && atMentions.none { it in aliasSet || it in NON_NAME_TARGETS }) {
            return true
        }
        return false
    }

    fun isObviousNoise(rawText: String, hasChronoOrSignal: Boolean = false): Boolean {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return true
        if (PLACEHOLDER_NOISE_RX.matches(trimmed)) return true
        if (PURE_GREETING_NOISE_RX.matches(trimmed)) return true

        val signals = TaskExtractor.analyzeHinglishSignals(trimmed)
        if (signals.words.isEmpty()) return true // Emoji-only or punctuation-only

        val hasDigit = trimmed.any { it.isDigit() }
        val meaningfulSignal = hasChronoOrSignal ||
            signals.hasTimeToken ||
            signals.hasActionToken ||
            signals.hasWorkNoun ||
            signals.hasReminderAction ||
            signals.hasReminderNoun

        if (signals.words.size <= 2 && !hasDigit && !meaningfulSignal) {
            return true
        }

        // Exact short 1-2 word chatter check even if tokenized slightly differently
        val cleaned = trimmed.lowercase().replace(Regex("""[!.,?]+$"""), "").trim()
        val splitWords = cleaned.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (splitWords.size <= 2 && !hasDigit && !meaningfulSignal && splitWords.all { it in PURE_CHATTER_WORDS }) {
            return true
        }

        return false
    }

    fun score(
        burst: MessageBurst,
        profile: SelfProfileEntity?,
        localLlmActive: Boolean = false
    ): Stage1Result {
        val combinedRaw = burst.messages.joinToString(" ") { it.text }
        val canon = HinglishCanonicalizer.canonicalize(combinedRaw)
        val signals = TaskExtractor.analyzeHinglishSignals(combinedRaw, canon)

        val aliases = buildList {
            profile?.displayName?.trim()?.takeIf { it.isNotBlank() }?.let { add(it.lowercase()) }
            profile?.aliasesCsv?.split(',')
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotEmpty() }
                ?.let { addAll(it) }
        }

        val explicitlyMentioned = aliases.any { alias ->
            Regex("""(?:^|\s|@)${Regex.escape(alias)}\b""").containsMatchIn(canon)
        }
        val secondPerson = DIRECT_SECOND_PERSON.containsMatchIn(canon)
        val targetedAtOther = burst.isGroup && isTargetedAtOtherPerson(canon, aliases)
        val userAddressed = explicitlyMentioned ||
            !burst.isGroup ||
            (secondPerson && signals.hasDelegationVerb && !targetedAtOther)

        val chronoMatch = HinglishChronoParser.parse(combinedRaw, burst.latestPostedAt)

        var deadlineScore = 0f
        var planScore = 0f
        var assignedScore = 0f
        var reminderScore = 0f

        DEADLINE_PATTERNS.forEach { if (it.containsMatchIn(canon)) deadlineScore += 0.45f }
        PLAN_PATTERNS.forEach { if (it.containsMatchIn(canon)) planScore += 0.42f }
        ASSIGNED_PATTERNS.forEach { if (it.containsMatchIn(canon)) assignedScore += 0.42f }
        REMINDER_PATTERNS.forEach { if (it.containsMatchIn(canon)) reminderScore += 0.46f }

        // Standalone event nouns + time words (or DM event nouns) trigger DEADLINE/PLAN even without an action verb
        if (signals.hasWorkNoun && (signals.hasTimeToken || !burst.isGroup || chronoMatch != null)) {
            if (signals.hasDeadlineNoun) deadlineScore += 0.36f
            if (signals.hasPlanEventWord) planScore += 0.36f
        }
        // Everyday personal reminders: carry/bring/errand verb + personal item or time anchor
        if (signals.hasReminderAction && (signals.hasReminderNoun || signals.hasTimeToken || chronoMatch != null || !burst.isGroup)) {
            reminderScore += 0.36f
        }
        if (signals.hasReminderNoun && (signals.hasTimeToken || chronoMatch != null)) {
            reminderScore += 0.28f
        }
        // Hinglish shorthand delegation boosts
        if (signals.hasWorkNoun && signals.hasActionToken && !targetedAtOther) {
            if (signals.hasDelegationVerb) assignedScore += 0.34f
        }
        if (chronoMatch != null) {
            deadlineScore += 0.20f
            planScore += 0.22f
            reminderScore += 0.20f
        }
        if (explicitlyMentioned) {
            assignedScore += 0.45f
        } else if (!burst.isGroup && secondPerson) {
            assignedScore += 0.25f
        } else if (burst.isGroup && secondPerson && (canon.contains("?") || signals.hasDelegationVerb) && !targetedAtOther) {
            assignedScore += 0.26f
        }

        // Group relevance gate: if Group chat targets another person and has no broadcast/user alias, suppress score
        val groupAllowed = !burst.isGroup ||
            explicitlyMentioned ||
            signals.hasBroadcastToken ||
            (!targetedAtOther && (planScore >= 0.42f || reminderScore >= 0.60f))

        val maxScore = if (groupAllowed) maxOf(deadlineScore, planScore, assignedScore, reminderScore) else 0f
        val hintBucket = when {
            !groupAllowed || maxScore < 0.25f -> null
            deadlineScore >= planScore && deadlineScore >= assignedScore && deadlineScore >= reminderScore -> BriefBucket.DEADLINE
            planScore >= assignedScore && planScore >= reminderScore -> BriefBucket.PLAN_DECISION
            reminderScore >= assignedScore -> BriefBucket.REMINDER
            else -> BriefBucket.ASSIGNED
        }

        val hasAnySignal = maxScore >= 0.35f || chronoMatch != null || signals.hasTimeToken || signals.hasWorkNoun || signals.hasReminderAction || signals.hasReminderNoun
        val obviousNoise = isObviousNoise(combinedRaw, hasChronoOrSignal = hasAnySignal)

        // Blocklist mode when Local LLM is active: drop ONLY obvious system placeholders/<=2-word chatter.
        // All 3+ word messages pass straight to Stage 2 (Qwen2.5 / SmolLM2).
        val keep = if (obviousNoise) {
            false
        } else if (localLlmActive) {
            true
        } else {
            groupAllowed && (
                maxScore >= 0.35f ||
                    (signals.hasWorkNoun && (signals.hasTimeToken || signals.hasActionToken || !burst.isGroup)) ||
                    (signals.hasReminderAction && (signals.hasReminderNoun || signals.hasTimeToken || chronoMatch != null)) ||
                    (explicitlyMentioned && (chronoMatch != null || canon.contains("?")))
                )
        }

        return Stage1Result(
            keepForAi = keep,
            totalScore = maxScore.coerceAtMost(1f),
            assignedScore = assignedScore.coerceAtMost(1f),
            planScore = planScore.coerceAtMost(1f),
            deadlineScore = deadlineScore.coerceAtMost(1f),
            hintBucket = hintBucket,
            chronoMatch = chronoMatch,
            userAddressed = userAddressed
        )
    }
}
