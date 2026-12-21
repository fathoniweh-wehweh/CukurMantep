package dev.cukurmantep.plan

/** Ringkasan Plan yang diterima, untuk ditampilkan ke pengguna. Kotlin murni. */
object PlanSummary {

    fun describe(plan: Plan): String {
        val totalMs = plan.clips.sumOf { it.endMs - it.startMs }
        val subtitles = plan.clips.sumOf { it.subtitles.size }
        val sb = StringBuilder()
        sb.append("${plan.clips.size} klip, total ${clock(totalMs)}, $subtitles subtitle\n")
        for (c in plan.clips.sortedBy { it.startMs }) {
            sb.append("  klip ${c.id}: ${clock(c.startMs)} - ${clock(c.endMs)}, ${c.subtitles.size} subtitle\n")
        }
        val t = plan.thumbnail
        sb.append("Thumbnail: klip ${t.clipId} @ ${clock(t.atMs)}, \"${t.title}\" (${t.titlePosition}, ")
        sb.append("${t.width}x${t.height} ${t.format})")
        return sb.toString()
    }

    /** m:ss, atau h:mm:ss bila lebih dari satu jam. */
    fun clock(ms: Long): String {
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
