package dev.cukurmantep.plan

import dev.cukurmantep.plan.ClipFlow.Block
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipFlowTest {
    @Test fun simpanDanBacaLagi() {
        val flow = ClipFlow(500, true, ClipFlow.HOOK_TEASER, 2500, "a=b", false, 1000, "Nonton full")
        assertEquals(flow, ClipFlow.decode(flow.encode()))
        assertEquals(ClipFlow(), ClipFlow.decode(""))
    }

    @Test fun gambarMenimpaTidakMengubahDurasi() {
        val flow = ClipFlow()
        assertEquals(20_000, flow.total(20_000, true))
        assertEquals(
            listOf(
                Block(ClipFlow.THUMB, 0, 300), Block(ClipFlow.HOOK, 0, 3000),
                Block(ClipFlow.VIDEO, 0, 20_000), Block(ClipFlow.CLOSING, 17_000, 20_000),
            ),
            flow.blocks(20_000, true),
        )
    }

    @Test fun gambarDanCuplikanMenambahDurasi() {
        val flow = ClipFlow(thumbInsert = true, hook = ClipFlow.HOOK_TEASER)
        assertEquals(23_300, flow.total(20_000, true))
        assertEquals(Block(ClipFlow.HOOK, 300, 3300), flow.blocks(20_000, true)[1])
        assertEquals(Block(ClipFlow.VIDEO, 3300, 23_300), flow.blocks(20_000, true)[2])
        // Tanpa gambar, tidak ada tambahan dari gambar awal.
        assertEquals(23_000, flow.total(20_000, false))
    }

    @Test fun cuplikanTidakMelewatiUjungKlip() {
        val flow = ClipFlow(hook = ClipFlow.HOOK_TEASER)
        assertEquals(17_000, flow.teaserStart(19_000, 20_000))
        assertEquals(0, flow.teaserStart(5000, 2000))
        assertEquals(2000, flow.teaserMs(2000))
    }

    @Test fun tanpaAlurTidakAdaBagianTambahan() {
        assertEquals(listOf(Block(ClipFlow.VIDEO, 0, 9000)), ClipFlow.NONE.blocks(9000, false))
    }
}
