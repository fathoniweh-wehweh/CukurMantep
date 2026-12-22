package dev.cukurmantep.plan

/** Teks posting dari syarat kampanye. Kotlin murni. */
object CaptionText {

    /** Caption, tag, lalu hashtag; siap ditempel ke aplikasi video. */
    fun post(campaign: Campaign): String {
        val hashtags = campaign.hashtags.map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString(" ") { if (it.startsWith("#")) it else "#$it" }
        val tags = campaign.tags.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
        return listOf(campaign.caption.trim(), tags, hashtags).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    /** Isi caption.txt: teks posting, daftar yang perlu dikerjakan, dan judul tiap klip. */
    fun file(plan: Plan): String {
        val campaign = plan.campaign ?: return ""
        val sb = StringBuilder(post(campaign)).append('\n')
        if (campaign.aiBan.isNotBlank()) {
            sb.append("\nPERHATIAN, syarat melarang: ").append(campaign.aiBan.trim()).append('\n')
        }
        if (campaign.todo.isNotEmpty()) {
            sb.append("\nPERLU KAMU LAKUKAN:\n")
            for (item in campaign.todo) sb.append("[ ] ").append(item.trim()).append('\n')
        }
        sb.append("\nKLIP:\n")
        for (c in plan.clips.sortedBy { it.startMs }) {
            sb.append("klip ${c.id}: ").append(c.contextText).append('\n')
        }
        return sb.toString()
    }
}
