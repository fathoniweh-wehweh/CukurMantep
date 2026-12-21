package dev.cukurmantep

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.cukurmantep.plan.PlanJson
import dev.cukurmantep.plan.PlanRequest
import dev.cukurmantep.plan.PlanRequestBuilder
import dev.cukurmantep.plan.PlanSession
import dev.cukurmantep.plan.PlanSummary
import dev.cukurmantep.plan.PlannerInputStore
import dev.cukurmantep.plan.SavedSession
import java.io.File

/**
 * Layar M4. Tanpa jaringan dan tanpa API key: pengguna menyalin paket permintaan ke chatbot
 * pilihannya (atau membagikannya ke aplikasinya), lalu menempel jawabannya di sini.
 *
 *  M4a: bangun paket permintaan (instruksi + skema + transkrip), tombol Salin/Bagikan.
 *  M4b: tempel jawaban -> ekstrak JSON -> validasi -> terima, atau pesan koreksi (maks 3 kali).
 */
class PlannerActivity : Activity() {

    private var saved: SavedSession? = null
    private var request: PlanRequest? = null
    private var session: PlanSession? = null

    private lateinit var requestInfo: TextView
    private lateinit var answerInput: EditText
    private lateinit var resultView: TextView
    private lateinit var correctionView: TextView
    private lateinit var correctionButtons: LinearLayout
    private var lastCorrection: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        saved = PlannerInputStore.loadInput(File(filesDir, PlannerInputStore.INPUT_FILE))
        val data = saved

        requestInfo = TextView(this).apply { textSize = 14f }
        val copyButton = Button(this).apply {
            text = "Salin paket permintaan"
            setOnClickListener { request?.let { copyText(it.text, "Paket permintaan", it.tooLargeToCopy) } }
        }
        val shareButton = Button(this).apply {
            text = "Bagikan paket permintaan"
            setOnClickListener {
                request?.let {
                    if (it.tooLargeToShare) toast("Terlalu panjang untuk Bagikan; pakai Salin.")
                    else shareText(it.text)
                }
            }
        }

        answerInput = EditText(this).apply {
            hint = "Tempel jawaban AI di sini"
            minLines = 6
            maxLines = 12
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val pasteButton = Button(this).apply {
            text = "Tempel dari clipboard"
            setOnClickListener { answerInput.setText(readClipboard()) }
        }
        val checkButton = Button(this).apply {
            text = "Periksa jawaban"
            setOnClickListener { check() }
        }
        val resetButton = Button(this).apply {
            text = "Mulai ulang sesi"
            setOnClickListener { resetSession() }
        }

        resultView = TextView(this).apply {
            textSize = 15f
            setPadding(0, 24, 0, 0)
            setTextIsSelectable(true)
        }
        correctionView = TextView(this).apply {
            textSize = 14f
            setPadding(0, 16, 0, 0)
            setTextIsSelectable(true)
            visibility = View.GONE
        }
        correctionButtons = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(Button(context).apply {
                text = "Salin pesan koreksi"
                setOnClickListener { copyText(lastCorrection, "Pesan koreksi", false) }
            })
            addView(Button(context).apply {
                text = "Bagikan pesan koreksi"
                setOnClickListener { shareText(lastCorrection) }
            })
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(TextView(context).apply {
                text = "M4a. Kirim ke AI perencana"
                textSize = 18f
            })
            addView(requestInfo)
            addView(copyButton)
            addView(shareButton)
            addView(TextView(context).apply {
                text = "\nM4b. Tempel jawaban AI"
                textSize = 18f
            })
            addView(answerInput)
            addView(pasteButton)
            addView(checkButton)
            addView(resetButton)
            addView(resultView)
            addView(correctionView)
            addView(correctionButtons)
        }
        setContentView(ScrollView(this).apply { addView(root) })

        if (data == null) {
            requestInfo.text = "Belum ada transkrip. Jalankan uji M3 (transkripsi) sampai " +
                "\"Validasi: OK\" di layar utama, lalu buka layar ini lagi."
            copyButton.isEnabled = false
            shareButton.isEnabled = false
            pasteButton.isEnabled = false
            checkButton.isEnabled = false
            return
        }

        val schema = assets.open(SCHEMA_ASSET).bufferedReader().use { it.readText() }
        val req = PlanRequestBuilder.build(data.transcript, data.videoDurationMs, data.glossary, schema)
        request = req
        session = PlanSession(data.videoDurationMs)
        requestInfo.text = buildString {
            append("${req.segmentCount} segmen, ${req.chars} karakter (sekitar ${req.approxTokens} token).\n")
            append("Tempel ke chatbot (Gemini, ChatGPT, Claude, dll.), lalu salin jawabannya.")
            if (req.isLong) {
                append("\nPeringatan: panjang. Chatbot gratis bisa menolak atau memotong jawaban.")
            }
            if (req.tooLargeToCopy) {
                append("\nTerlalu panjang untuk satu permintaan; pakai video yang lebih pendek.")
            }
        }
    }

    private fun check() {
        val s = session ?: return
        if (s.isFinished) {
            resultView.text = "Sesi sudah selesai. Tekan \"Mulai ulang sesi\" untuk mencoba lagi."
            return
        }
        when (val o = s.submit(answerInput.text.toString())) {
            PlanSession.Outcome.Empty -> {
                resultView.text = "Tempel jawaban AI dulu."
            }
            is PlanSession.Outcome.Accepted -> {
                hideCorrection()
                val ok = PlannerInputStore.writeAtomic(
                    File(filesDir, PlannerInputStore.PLAN_FILE),
                    PlanJson.encode(o.plan),
                )
                resultView.text = "Plan DITERIMA" + (if (ok) " dan disimpan." else ", tetapi gagal menyimpan.") +
                    "\n\n" + PlanSummary.describe(o.plan)
            }
            is PlanSession.Outcome.NeedsCorrection -> {
                lastCorrection = o.message
                resultView.text = "Plan DITOLAK (koreksi ${o.number}/${o.max}):\n" +
                    o.errors.take(MAX_ERRORS_ON_SCREEN).joinToString("\n") { "- $it" } +
                    (if (o.errors.size > MAX_ERRORS_ON_SCREEN) "\n- ...dan ${o.errors.size - MAX_ERRORS_ON_SCREEN} lainnya" else "") +
                    "\n\nKirim pesan koreksi di bawah ke chat AI yang sama, lalu tempel jawaban barunya."
                correctionView.text = o.message
                correctionView.visibility = View.VISIBLE
                correctionButtons.visibility = View.VISIBLE
                answerInput.setText("")
            }
            is PlanSession.Outcome.Failed -> {
                hideCorrection()
                resultView.text = "GAGAL setelah ${o.correctionsUsed} koreksi. Kesalahan terakhir:\n" +
                    o.errors.take(MAX_ERRORS_ON_SCREEN).joinToString("\n") { "- $it" } +
                    "\n\nCoba chat AI baru (atau AI lain) dengan paket permintaan yang sama, " +
                    "lalu tekan \"Mulai ulang sesi\"."
            }
        }
    }

    private fun resetSession() {
        val data = saved ?: return
        session = PlanSession(data.videoDurationMs)
        answerInput.setText("")
        resultView.text = ""
        hideCorrection()
    }

    private fun hideCorrection() {
        correctionView.visibility = View.GONE
        correctionButtons.visibility = View.GONE
        lastCorrection = ""
    }

    private fun clipboard() = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun copyText(text: String, label: String, tooLarge: Boolean) {
        if (tooLarge) return toast("Terlalu panjang untuk clipboard.")
        clipboard().setPrimaryClip(ClipData.newPlainText(label, text))
        toast("$label disalin (${text.length} karakter)")
    }

    private fun readClipboard(): String {
        val clip = clipboard().primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(this)?.toString() ?: ""
    }

    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Bagikan ke AI"))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private companion object {
        const val SCHEMA_ASSET = "plan.schema.json"
        const val MAX_ERRORS_ON_SCREEN = 12
    }
}
