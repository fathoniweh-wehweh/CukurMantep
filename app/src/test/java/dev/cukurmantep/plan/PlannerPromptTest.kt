package dev.cukurmantep.plan

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Menjaga `PlannerPrompt.SYSTEM` tetap sama dengan blok kode di docs/PLANNER_PROMPT.md. */
class PlannerPromptTest {

    @Test
    fun samaDenganDokumentasi() {
        val md = File("../docs/PLANNER_PROMPT.md").readText().replace("\r\n", "\n")
        val m = Regex("## System prompt\n\n```\n(.*?)\n```", RegexOption.DOT_MATCHES_ALL).find(md)
        assertNotNull("blok System prompt tidak ditemukan di docs/PLANNER_PROMPT.md", m)
        assertEquals(m!!.groupValues[1].trim(), PlannerPrompt.SYSTEM.trim())
    }
}
