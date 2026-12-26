package cc.yapcam.yapcut

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CutModelTest {
    @Test
    fun detectsInteriorPausesAndRespectsPaddingAndKeep() {
        // 5.0s envelope at 20ms buckets (250 buckets):
        // 0.0-1.5s loud (-18dB), 1.5-2.5s silent (-55dB), 2.5-3.5s loud (-16dB), 3.5-4.3s silent (-55dB), 4.3-5.0s loud (-18dB)
        val levels = FloatArray(250) { i ->
            val t = i * 0.02
            when {
                t in 1.5..2.5 -> -55f
                t in 3.5..4.3 -> -55f
                else -> -18f
            }
        }
        val env = AudioEnvelope(0.02, 5.0, levels)
        val plan = CutModel.plan(env, CutSettings.forPreset(CutPreset.Natural))
        assertEquals(2, plan.pauses.size)
        assertEquals(2, plan.cutPauseCount)
        assertEquals(3, plan.keptSegments.size)
        assertTrue(plan.savedDuration > 1.0)
        assertTrue(plan.outputDuration < 4.0)

        // Keeping pause 0 leaves only pause 1 cut
        val keptPlan = CutModel.plan(env, CutSettings.forPreset(CutPreset.Natural).copy(keptPauseIds = listOf(0)))
        assertEquals(1, keptPlan.cutPauseCount)
        assertEquals(2, keptPlan.keptSegments.size)
    }

    @Test
    fun neverProducesEmptySegmentsWhenAllSilent() {
        val env = AudioEnvelope(0.02, 4.0, FloatArray(200) { -60f })
        val plan = CutModel.plan(env, CutSettings.forPreset(CutPreset.Tight))
        assertEquals(1, plan.keptSegments.size)
        assertEquals(4.0, plan.outputDuration, 0.01)
    }
}
