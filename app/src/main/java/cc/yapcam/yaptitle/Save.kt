package cc.yapcam.yaptitle

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.metrics.LogSessionId
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.Clock
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Writes the captions into a new video. The original is not touched. */
@androidx.annotation.OptIn(UnstableApi::class)
object Save {
    /** The drawings of [Artist], laid over the frames. A drawing goes to the graphics chip only when another word lights up. */
    private class Overlay(private val artist: Artist) : BitmapOverlay() {
        private var width = 0
        private var height = 0
        private var now: Artist.Placed? = null
        private val nothing: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        override fun configure(videoSize: Size) { super.configure(videoSize); width = videoSize.width; height = videoSize.height }
        override fun getBitmap(presentationTimeUs: Long): Bitmap { now = artist.at(presentationTimeUs / 1e6, width, height); return now?.bitmap ?: nothing }
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            val p = artist.at(presentationTimeUs / 1e6, width, height) ?: return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
            return StaticOverlaySettings.Builder().setBackgroundFrameAnchor(p.x / width * 2 - 1, 1 - p.y / height * 2).setScale(p.scale, p.scale).setAlphaScale(p.alpha).build()
        }
    }

    /** What to give the new video: as much as the old one had and a little for the letters' edges, within what phones make. */
    private fun bitrate(video: File, width: Int, height: Int): Int {
        val had = MediaMetadataRetriever().run { try { setDataSource(video.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L } catch (_: Exception) { 0L } finally { release() } }
        val least = width.toLong() * height * 4
        return (had * 11 / 10).coerceIn(least.coerceIn(2_500_000, 40_000_000), 60_000_000).toInt()
    }

    /** High dynamic range is brought to standard range, so white captions look the same everywhere. Phones differ in what they can do it with. */
    private val RANGES = listOf(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL, Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC, Composition.HDR_MODE_EXPERIMENTAL_FORCE_INTERPRET_HDR_AS_SDR)

    suspend fun write(context: Context, video: File, artist: Artist, width: Int, height: Int, to: File, progress: (Double) -> Unit) {
        val high = MediaMetadataRetriever().run { try { setDataSource(video.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull() in listOf(MediaFormat.COLOR_TRANSFER_ST2084, MediaFormat.COLOR_TRANSFER_HLG) } catch (_: Exception) { false } finally { release() } }
        // 4K stays 4K in HEVC, where the phone can write that; anything smaller takes H.264, which every app and editor opens.
        val large = maxOf(width, height) > 1930 && MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { it.isEncoder && it.supportedTypes.any { t -> t.equals(MimeTypes.VIDEO_H265, true) } }
        val types = if (large) listOf(MimeTypes.VIDEO_H265, MimeTypes.VIDEO_H264) else listOf(MimeTypes.VIDEO_H264)
        val ways = types.flatMap { type -> (if (high) RANGES else RANGES.take(1)).map { type to it } }
        for ((i, way) in ways.withIndex()) try { return write(context, video, artist, width, height, to, way.first, way.second, progress) } catch (e: ExportException) {
            if (i == ways.size - 1) throw e
            android.util.Log.w(CaptionJob.TAG, "${way.first}, range ${way.second}: ${e.errorCodeName}")
        }
    }

    private suspend fun write(context: Context, video: File, artist: Artist, width: Int, height: Int, to: File, type: String, range: Int, progress: (Double) -> Unit): Unit = withContext(Dispatchers.Main) {
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(video))).setEffects(Effects(emptyList(), listOf(OverlayEffect(listOf(Overlay(artist)))))).build()
        val composition = Composition.Builder(listOf(EditedMediaItemSequence.withAudioAndVideoFrom(listOf(item)))).setHdrMode(range).build()
        val encoder = DefaultEncoderFactory.Builder(context).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate(video, width, height)).build()).build()
        // A phone whose first choice of decoder will not start has another one, usually Android's own.
        val loader = DefaultAssetLoaderFactory(context, DefaultDecoderFactory.Builder(context).setEnableDecoderFallback(true).build(), Clock.DEFAULT, null as LogSessionId?)
        suspendCancellableCoroutine { done ->
            val main = Handler(Looper.getMainLooper())
            val transformer = Transformer.Builder(context).setVideoMimeType(type).setAudioMimeType(MimeTypes.AUDIO_AAC).setAssetLoaderFactory(loader).setEncoderFactory(encoder).addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) { main.removeCallbacksAndMessages(null); if (done.isActive) done.resume(Unit) }
                override fun onError(composition: Composition, result: ExportResult, exception: ExportException) { main.removeCallbacksAndMessages(null); if (done.isActive) done.resumeWithException(exception) }
            }).build()
            val holder = ProgressHolder()
            fun look() { if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100.0); main.postDelayed(::look, 200) }
            transformer.start(composition, to.path)
            look()
            done.invokeOnCancellation { main.removeCallbacksAndMessages(null); main.post { transformer.cancel() } }
        }
    }

    /** Puts the finished file among the phone's own videos, where every app finds it. */
    fun publish(context: Context, file: File, name: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + context.getString(R.string.app_name)); put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val at = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("no place for the video")
        try {
            resolver.openOutputStream(at)!!.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 18) } }
            resolver.update(at, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) { resolver.delete(at, null, null); throw e }
        return at
    }
}
