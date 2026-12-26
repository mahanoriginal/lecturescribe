package com.mahanoriginal.lecturescribe.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.coroutineContext

data class MediaFileInfo(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val fileDateIso: String,
    val needsExtractionOrTranscode: Boolean
)

data class PreparedAudioFile(
    val file: File,
    val mimeType: String,
    val durationMs: Long,
    val sizeBytes: Long
)

class AudioPreprocessor(private val context: Context) {

    suspend fun inspectUri(uri: Uri): MediaFileInfo = withContext(Dispatchers.IO) {
        var displayName = "lecture_audio"
        var sizeBytes = 0L
        var lastModifiedMs: Long? = null

        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0) {
                    cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    sizeBytes = cursor.getLong(sizeIdx)
                }
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                    val m = cursor.getLong(modIdx)
                    if (m > 0L) lastModifiedMs = m
                }
            }
        }

        val resolverMime = context.contentResolver.getType(uri)
        val mimeType = normalizeMimeType(resolverMime, displayName)

        val durationMs = runCatching {
            MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(context, uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            }
        }.getOrDefault(0L)

        val fileDateIso = if (lastModifiedMs != null) {
            Instant.ofEpochMilli(lastModifiedMs!!).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        } else {
            LocalDate.now().toString()
        }

        val needsProcessing = needsAudioExtraction(mimeType, displayName) || needsAmrTranscode(mimeType, displayName)

        MediaFileInfo(
            uri = uri,
            displayName = displayName,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            fileDateIso = fileDateIso,
            needsExtractionOrTranscode = needsProcessing
        )
    }

    /**
     * Prepares a temporary upload-ready audio file in cache without ever modifying the user's original file.
     * - MP4/MOV/WebM video: extracts AAC audio track directly with MediaExtractor+MediaMuxer (no re-encode),
     *   or transcodes non-AAC track via MediaCodec to M4A.
     * - AMR: transcodes on-device to AAC/M4A via MediaCodec.
     * - OPUS/OGG and other supported audio: copies as-is with verified MIME type.
     */
    suspend fun prepareForUpload(
        uri: Uri,
        sourceMime: String,
        displayName: String,
        durationMs: Long,
        sessionId: Long,
        onProgress: suspend (fraction: Float?, message: String) -> Unit
    ): PreparedAudioFile = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "audio_work").apply { mkdirs() }
        val mime = normalizeMimeType(sourceMime, displayName)

        when {
            needsAudioExtraction(mime, displayName) -> {
                val outFile = File(workDir, "session_${sessionId}_extracted.m4a")
                onProgress(0f, "Extracting audio…")
                extractAudioFromContainer(uri, outFile, durationMs, onProgress)
                PreparedAudioFile(outFile, "audio/mp4", durationMs, outFile.length())
            }
            needsAmrTranscode(mime, displayName) -> {
                val outFile = File(workDir, "session_${sessionId}_transcoded.m4a")
                onProgress(0f, "Converting AMR to M4A…")
                transcodeToAacM4a(uri, outFile, durationMs, onProgress)
                PreparedAudioFile(outFile, "audio/mp4", durationMs, outFile.length())
            }
            else -> {
                val ext = extensionForMime(mime, displayName)
                val outFile = File(workDir, "session_${sessionId}_copy.$ext")
                onProgress(null, "Preparing audio file…")
                copyUriToFile(uri, outFile)
                val uploadMime = when {
                    displayName.endsWith(".opus", ignoreCase = true) -> "audio/opus"
                    displayName.endsWith(".ogg", ignoreCase = true) -> "audio/ogg"
                    else -> mime
                }
                PreparedAudioFile(outFile, uploadMime, durationMs, outFile.length())
            }
        }
    }

    private suspend fun extractAudioFromContainer(
        uri: Uri,
        outputFile: File,
        durationMs: Long,
        onProgress: suspend (Float?, String) -> Unit
    ) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (trackMime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                throw IllegalStateException("No audio track found in this video file.")
            }

            val trackMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            if (trackMime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                // Fast lossless remux: copy AAC track directly into .m4a without re-encoding
                extractor.selectTrack(audioTrackIndex)
                val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    val muxerTrack = muxer.addTrack(audioFormat)
                    muxer.start()
                    val maxInput = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
                    } else {
                        512 * 1024
                    }
                    val buffer = ByteBuffer.allocate(maxInput)
                    val bufferInfo = MediaCodec.BufferInfo()
                    val totalUs = durationMs * 1000L

                    while (true) {
                        coroutineContext.ensureActive()
                        val sampleSize = extractor.readSampleData(buffer, 0)
                        if (sampleSize < 0) break
                        bufferInfo.offset = 0
                        bufferInfo.size = sampleSize
                        bufferInfo.presentationTimeUs = extractor.sampleTime
                        bufferInfo.flags = extractor.sampleFlags
                        muxer.writeSampleData(muxerTrack, buffer, bufferInfo)
                        if (totalUs > 0L) {
                            val frac = (bufferInfo.presentationTimeUs.toFloat() / totalUs.toFloat()).coerceIn(0f, 1f)
                            onProgress(frac, "Extracting audio… ${(frac * 100).toInt()}%")
                        }
                        extractor.advance()
                    }
                    muxer.stop()
                } finally {
                    muxer.release()
                }
            } else {
                // Non-AAC audio inside video container (e.g., WebM Vorbis/Opus or MP4 MP3): transcode to AAC
                extractor.release()
                transcodeToAacM4a(uri, outputFile, durationMs, onProgress)
                return
            }
        } finally {
            runCatching { extractor.release() }
        }
    }

    private suspend fun transcodeToAacM4a(
        uri: Uri,
        outputFile: File,
        durationMs: Long,
        onProgress: suspend (Float?, String) -> Unit
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val m = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (m.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IllegalStateException("No decodable audio track found.")
            }

            extractor.selectTrack(audioTrackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 16000
            val channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else 1

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val outputFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                channelCount
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 256 * 1024)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrack = -1
            var muxerStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            val totalUs = durationMs * 1000L

            while (!encoderDone) {
                coroutineContext.ensureActive()

                // 1. Feed extractor -> decoder
                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            val pts = extractor.sampleTime
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                // 2. Drain decoder -> feed encoder
                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 10_000)
                    if (outIdx >= 0) {
                        val decodedBuf = decoder.getOutputBuffer(outIdx)!!
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        if (decInfo.size > 0) {
                            decodedBuf.position(decInfo.offset)
                            decodedBuf.limit(decInfo.offset + decInfo.size)
                            val pcmBytes = ByteArray(decInfo.size)
                            decodedBuf.get(pcmBytes)

                            var pcmOffset = 0
                            while (pcmOffset < pcmBytes.size) {
                                val encInIdx = encoder.dequeueInputBuffer(10_000)
                                if (encInIdx >= 0) {
                                    val encInBuf = encoder.getInputBuffer(encInIdx)!!
                                    encInBuf.clear()
                                    val toWrite = minOf(encInBuf.remaining(), pcmBytes.size - pcmOffset)
                                    encInBuf.put(pcmBytes, pcmOffset, toWrite)
                                    encoder.queueInputBuffer(encInIdx, 0, toWrite, decInfo.presentationTimeUs, 0)
                                    pcmOffset += toWrite
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            decoderDone = true
                            val encInIdx = encoder.dequeueInputBuffer(20_000)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, decInfo.presentationTimeUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                        }
                    }
                }

                // 3. Drain encoder -> muxer
                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 10_000)
                when {
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        muxerTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    encOutIdx >= 0 -> {
                        val encBuf = encoder.getOutputBuffer(encOutIdx)!!
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                            encBuf.position(encInfo.offset)
                            encBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxerTrack, encBuf, encInfo)
                            if (totalUs > 0L) {
                                val frac = (encInfo.presentationTimeUs.toFloat() / totalUs.toFloat()).coerceIn(0f, 1f)
                                onProgress(frac, "Converting audio… ${(frac * 100).toInt()}%")
                            }
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoderDone = true
                        }
                    }
                }
            }

            if (muxerStarted) {
                muxer.stop()
            }
        } finally {
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private suspend fun copyUriToFile(uri: Uri, target: File) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
        } ?: throw IllegalStateException("Cannot open selected audio file. Please pick the file again.")
    }

    companion object {
        fun needsAudioExtraction(mimeType: String, fileName: String): Boolean {
            val lower = fileName.lowercase()
            return mimeType.startsWith("video/") ||
                lower.endsWith(".mp4") || lower.endsWith(".mov") ||
                lower.endsWith(".webm") || lower.endsWith(".m4v")
        }

        fun needsAmrTranscode(mimeType: String, fileName: String): Boolean {
            val lower = fileName.lowercase()
            return mimeType.contains("amr", ignoreCase = true) ||
                lower.endsWith(".amr") || lower.endsWith(".3gp")
        }

        fun normalizeMimeType(rawMime: String?, fileName: String): String {
            if (!rawMime.isNullOrBlank() && rawMime != "application/octet-stream") {
                return rawMime
            }
            val lower = fileName.lowercase()
            return when {
                lower.endsWith(".mp3") -> "audio/mp3"
                lower.endsWith(".m4a") -> "audio/mp4"
                lower.endsWith(".aac") -> "audio/aac"
                lower.endsWith(".wav") -> "audio/wav"
                lower.endsWith(".flac") -> "audio/flac"
                lower.endsWith(".ogg") -> "audio/ogg"
                lower.endsWith(".opus") -> "audio/opus"
                lower.endsWith(".amr") -> "audio/amr"
                lower.endsWith(".mp4") -> "video/mp4"
                lower.endsWith(".mov") -> "video/quicktime"
                lower.endsWith(".webm") -> "video/webm"
                else -> "audio/mpeg"
            }
        }

        private fun extensionForMime(mime: String, displayName: String): String {
            val dot = displayName.lastIndexOf('.')
            if (dot in 1 until displayName.length - 1) {
                return displayName.substring(dot + 1).lowercase().take(6)
            }
            return when {
                mime.contains("mp3") || mime.contains("mpeg") -> "mp3"
                mime.contains("wav") -> "wav"
                mime.contains("ogg") -> "ogg"
                mime.contains("opus") -> "opus"
                mime.contains("flac") -> "flac"
                mime.contains("aac") -> "aac"
                else -> "m4a"
            }
        }
    }
}
