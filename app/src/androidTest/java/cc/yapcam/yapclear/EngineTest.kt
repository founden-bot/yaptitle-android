package cc.yapcam.yapclear

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Direct on-device tests of the DeepFilterNet3 JNI engine and Cleaner pipeline. */
@RunWith(AndroidJUnit4::class)
class EngineTest {
    @Test fun splitsNoisyRecordingsAndCutsNoiseInPauses() {
        val src = Phone.asset("noisy-street.flac")
        val voice = File(Phone.context.cacheDir, "test-voice.pcm")
        val rest = File(Phone.context.cacheDir, "test-rest.pcm")
        voice.delete(); rest.delete()

        val result = Cleaner.split(
            context = Phone.context,
            source = src,
            voiceOut = voice,
            restOut = rest,
            durationSeconds = 14.5,
            cancelled = { false },
            progress = {},
        )
        assertTrue("expected non-empty voice frames", result.frames > Engine.RATE * 10L)
        assertEquals(voice.length(), rest.length())
        assertFalse("expected voice to be detected", result.levels.isSilent)
        val avgVoice = result.levels.voice.average()
        val avgRest = result.levels.rest.average()
        Phone.say("EngineTest street: frames=${result.frames} avgVoice=$avgVoice avgRest=$avgRest")
        assertTrue("expected real voice signal", avgVoice > 0.01)
        assertTrue("expected real removed noise signal", avgRest > 0.005)
    }

    @Test fun handlesMuteAndQuietFilesCleanly() {
        val mute = Phone.asset("mute.mp4")
        assertFalse("mute video should have no audio", Cleaner.hasAudio(mute))

        val quiet = Phone.asset("quiet.mp4")
        val voice = File(Phone.context.cacheDir, "quiet-voice.pcm")
        val rest = File(Phone.context.cacheDir, "quiet-rest.pcm")
        val res = Cleaner.split(Phone.context, quiet, voice, rest, 5.0, { false }, {})
        assertTrue("quiet noise-only file should flag isSilent", res.levels.isSilent)
    }
}
