package dev.cukurmantep.plan

/** Mengambil teks polos dari word/document.xml di dalam file .docx. Kotlin murni. */
object DocText {
    private val TAG = Regex("<[^>]*>")

    fun fromXml(xml: String): String =
        xml.replace("</w:p>", "\n").replace("<w:br/>", "\n").replace("<w:tab/>", " ")
            .replace(TAG, "")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&amp;", "&")
}
