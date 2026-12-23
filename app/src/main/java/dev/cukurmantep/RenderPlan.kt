package dev.cukurmantep

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.widget.Toast
import dev.cukurmantep.plan.Cut
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.DecodeResult
import dev.cukurmantep.plan.ManualPlan
import dev.cukurmantep.plan.Plan
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlanValidator
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SavedSession
import dev.cukurmantep.plan.TranscriptMerge
import dev.cukurmantep.plan.ValidationResult
import dev.cukurmantep.transcribe.Transcript
import java.io.File

/**
 * Rencana render dipakai bersama layar Transkrip dan Render. Dibuat ulang hanya bila video,
 * potongan, atau teks transkrip berubah, supaya hasil edit subtitle tidak hilang.
 */
object RenderPlan {
    const val KEY_RANGES = "cut_ranges"
    private const val KEY_SOURCE = "plan_source"

    fun session(context: Context, videoUri: String): SavedSession? =
        PlannerInputStore.loadInput(File(context.filesDir, PlannerInputStore.INPUT_FILE))
            ?.takeIf { it.videoUri == videoUri }

    /** true bila klip sudah punya teks (ranges kosong + ada teks = transkripsi penuh versi lama). */
    fun transcribed(session: SavedSession?, cut: Cut) =
        session != null && session.transcript.segments.isNotEmpty() &&
            (session.ranges.isEmpty() || TranscriptMerge.covered(session.ranges, cut.startMs, cut.endMs))

    fun load(context: Context, videoMs: Long): Plan? {
        val file = File(context.filesDir, PlannerInputStore.PLAN_FILE)
        if (!file.isFile) return null
        val plan = (PlanJson.decode(file.readText()) as? DecodeResult.Ok)?.plan ?: return null
        return plan.takeIf { PlanValidator.validate(it, videoMs) == ValidationResult.Ok }
    }

    private fun sourceKey(context: Context): String {
        val prefs = ProjectFiles.prefs(context)
        val video = prefs.getString(ProjectFiles.KEY_VIDEO, "").orEmpty()
        val text = session(context, video)?.transcript?.segments.orEmpty()
        return "$video|${prefs.getString(KEY_RANGES, "")}|${text.hashCode()}"
    }

    /** Tandai bahwa rencana tersimpan cocok dengan potongan dan teks saat ini. */
    fun remember(context: Context) {
        ProjectFiles.prefs(context).edit().putString(KEY_SOURCE, sourceKey(context)).apply()
    }

    /** Pastikan rencana tersimpan sesuai dengan potongan sekarang, lalu jalankan [then]. */
    fun ensure(activity: Activity, videoMs: Long, language: String, confirmed: Boolean = false, then: () -> Unit) {
        val prefs = ProjectFiles.prefs(activity)
        val video = prefs.getString(ProjectFiles.KEY_VIDEO, "").orEmpty()
        val cuts = CutList.parse(prefs.getString(KEY_RANGES, "").orEmpty()).orEmpty()
        val old = session(activity, video)
        if (prefs.getString(KEY_SOURCE, null) == sourceKey(activity) && load(activity, videoMs) != null) return then()
        if (ExportState.running) return toast(activity, "Tunggu render selesai dulu.")

        val plan = when (val r = ManualPlan.build(cuts, videoMs, old?.transcript?.segments.orEmpty())) {
            is ManualPlan.Result.Ok -> r.plan
            is ManualPlan.Result.Error -> {
                AlertDialog.Builder(activity)
                    .setTitle("Potongan belum pas")
                    .setMessage(r.errors.take(8).joinToString("\n") { "- $it" })
                    .setPositiveButton("Perbaiki", null)
                    .show()
                return
            }
        }

        // Jangan diam-diam membuang hasil edit, atau membuat subtitle bolong.
        val planFile = File(activity.filesDir, PlannerInputStore.PLAN_FILE)
        val warnings = ArrayList<String>()
        if (planFile.isFile) warnings += "Potongan atau teks berubah. Rencana dan hasil edit subtitle lama akan diganti."
        val missing = cuts.indices.filterNot { transcribed(old, cuts[it]) }
        if (missing.isNotEmpty() && missing.size < cuts.size) {
            warnings += "Klip ${missing.joinToString { "${it + 1}" }} belum ditranskrip, jadi subtitlenya tidak lengkap."
        }
        if (!confirmed && warnings.isNotEmpty()) {
            AlertDialog.Builder(activity)
                .setMessage(warnings.joinToString("\n\n"))
                .setPositiveButton("Lanjutkan") { _, _ -> ensure(activity, videoMs, language, true, then) }
                .setNegativeButton("Batal", null)
                .show()
            return
        }

        val session = old ?: SavedSession(
            videoDurationMs = videoMs,
            glossary = emptyList(),
            transcript = Transcript(language, "manual", emptyList()),
            videoUri = video,
        )
        val saved = PlannerInputStore.saveInput(File(activity.filesDir, PlannerInputStore.INPUT_FILE), session) &&
            PlannerInputStore.writeAtomic(planFile, PlanJson.encode(plan))
        if (!saved) return toast(activity, "Gagal menyimpan. Cek ruang penyimpanan.")
        remember(activity)
        ExportState.text = ""

        // Teks wajib dari kampanye sebelumnya tidak boleh ikut tertempel tanpa sengaja.
        if (prefs.getBoolean(PlannerActivity.KEY_TEXT_FROM_CAMPAIGN, false)) {
            HeaderText.save(activity, "")
            prefs.edit().putBoolean(PlannerActivity.KEY_TEXT_FROM_CAMPAIGN, false).apply()
        }
        then()
    }

    private fun toast(activity: Activity, message: String) =
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}
