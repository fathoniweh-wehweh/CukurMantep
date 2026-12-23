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
import dev.cukurmantep.plan.PlanCarry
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
    private const val KEY_PLAN_VIDEO = "plan_video"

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
        return "$video|${CutList.format(ClipStore.cuts(context))}|${text.hashCode()}"
    }

    /** Tandai bahwa rencana tersimpan cocok dengan potongan dan teks saat ini. */
    fun remember(context: Context) {
        val prefs = ProjectFiles.prefs(context)
        prefs.edit().putString(KEY_SOURCE, sourceKey(context))
            .putString(KEY_PLAN_VIDEO, prefs.getString(ProjectFiles.KEY_VIDEO, "")).apply()
    }

    /** Klip yang baru ditranskrip ulang disusun lagi dari teks barunya; klip lain tetap. */
    fun forget(context: Context, range: LongRange) {
        val file = File(context.filesDir, PlannerInputStore.PLAN_FILE)
        if (!file.isFile) return
        val plan = (PlanJson.decode(file.readText()) as? DecodeResult.Ok)?.plan ?: return
        val kept = plan.clips.filterNot { it.startMs >= range.first && it.endMs <= range.last }
        if (kept.size == plan.clips.size) return
        if (kept.isEmpty() && plan.campaign == null) file.delete()
        else PlannerInputStore.writeAtomic(file, PlanJson.encode(plan.copy(clips = kept)))
        ProjectFiles.prefs(context).edit().remove(KEY_SOURCE).apply()
    }

    /** Pastikan rencana tersimpan sesuai dengan potongan sekarang, lalu jalankan [then]. */
    fun ensure(activity: Activity, videoMs: Long, language: String, confirmed: Boolean = false, then: () -> Unit) {
        val prefs = ProjectFiles.prefs(activity)
        val video = prefs.getString(ProjectFiles.KEY_VIDEO, "").orEmpty()
        val cuts = ClipStore.cuts(activity)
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

        val planFile = File(activity.filesDir, PlannerInputStore.PLAN_FILE)
        // Hasil edit klip lama dari video yang sama dipertahankan.
        val before = if (planFile.isFile && prefs.getString(KEY_PLAN_VIDEO, null) == video) {
            (PlanJson.decode(planFile.readText()) as? DecodeResult.Ok)?.plan
        } else {
            null
        }
        val merged = PlanCarry.merge(plan, before)
        val warnings = ArrayList<String>()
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
            PlannerInputStore.writeAtomic(planFile, PlanJson.encode(merged))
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
