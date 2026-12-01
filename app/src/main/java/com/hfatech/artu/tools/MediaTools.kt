package com.hfatech.artu.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.hfatech.artu.Engine
import com.hfatech.artu.core.Files
import com.hfatech.artu.core.GifEncoder
import com.hfatech.artu.core.HttpError
import com.hfatech.artu.core.Json
import com.hfatech.artu.core.RequestContext
import com.hfatech.artu.core.T
import com.hfatech.artu.core.ToolSpec
import com.hfatech.artu.core.b
import com.hfatech.artu.core.jobj
import com.hfatech.artu.core.list
import com.hfatech.artu.core.map
import com.hfatech.artu.core.n
import com.hfatech.artu.core.s
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Pictures, video and sound (port of p_media.py): look at a picture, edit it, read what a video or recording is, cut a
 * video, make a GIF, transcribe speech, create a picture, draw a chart, render PDF pages. Edits always save a NEW file;
 * the original is never changed.
 */
@OptIn(UnstableApi::class)
class MediaTools(private val e: Engine) {
    private val ctx: Context = e.app
    private val box = e.toolbox
    private val P = setOf("phone")

    companion object {
        val IMAGES = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif")
        val VIDEOS = setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v")

        /** A picture the brain can look at (JPEG, longest side ≤ 1280). */
        fun lookAt(bmp: Bitmap, name: String): MutableMap<String, Any?> {
            val scaled = fit(bmp, 1280)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            return jobj("image" to name, "width" to bmp.width, "height" to bmp.height,
                "note" to "The picture is attached. If you cannot see pictures, say so honestly.",
                "_image_b64" to Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        }

        fun fit(bmp: Bitmap, max: Int): Bitmap {
            val side = maxOf(bmp.width, bmp.height)
            if (side <= max) return bmp
            val k = max.toFloat() / side
            return Bitmap.createScaledBitmap(bmp, maxOf(1, (bmp.width * k).toInt()), maxOf(1, (bmp.height * k).toInt()), true)
        }

        /** "90", "1:30", "00:01:30.5" -> seconds. */
        fun seconds(v: Any?): Double? {
            val t = v?.toString()?.trim() ?: return null
            if (t.isEmpty()) return null
            val parts = t.split(":").map { it.toDoubleOrNull() ?: return null }
            return parts.fold(0.0) { acc, p -> acc * 60 + p }
        }
    }

    private fun file(path: Any?): File {
        val f = e.fileEnv.resolve(path?.toString())
        if (e.fileEnv.isPrivate(f)) throw SecurityException("blocked: private app data")
        e.requireAccess(f)
        return f
    }

    /** "<name> (<what>).<ext>" next to the original, or in Artu's pictures folder when that place is read-only. */
    private fun newName(original: File, what: String, ext: String, kind: String = "pictures"): File {
        val dir = original.parentFile?.takeIf { it.canWrite() && !inCache(it) } ?: e.outDir(kind)
        return Files.freeName(File(dir, "${original.nameWithoutExtension} ($what).$ext"))
    }

    /** Attached files sit in Artu's cache: what is made from them goes to the shared folders instead. */
    private fun inCache(d: File) = d.absolutePath.startsWith(ctx.cacheDir.absolutePath) || (ctx.externalCacheDir?.let { d.absolutePath.startsWith(it.absolutePath) } == true)

    fun load(f: File, maxSide: Int = 4096): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val orientation = try {
            ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (ex: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val m = Matrix()
        when (orientation) { // phone photos: the right way up
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            else -> return bmp
        }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private fun save(bmp: Bitmap, out: File, quality: Int = 92): File {
        val fmt = when (out.extension.lowercase()) {
            "png" -> Bitmap.CompressFormat.PNG
            "webp" -> webp()
            else -> Bitmap.CompressFormat.JPEG
        }
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { bmp.compress(fmt, quality.coerceIn(1, 100), it) }
        return out
    }

    @Suppress("DEPRECATION")
    private fun webp(): Bitmap.CompressFormat = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    private fun filtered(src: Bitmap, cm: ColorMatrix): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
        return out
    }

    fun register() {
        box.add(ToolSpec("view_image", "Look at a picture file (a photo the owner attached, a screenshot, a video frame, a PDF page). " +
            "You see it if your model can see pictures.", mapOf("path" to T.S), listOf("path")), P) { a, _ ->
            val f = file(a["path"])
            if (!f.isFile) return@add jobj("error" to "I cannot find ${f.path}")
            val bmp = load(f, 2048) ?: return@add jobj("error" to "this is not a picture I can open")
            lookAt(bmp, f.name).also { it["size"] = Files.humanSize(f.length()) }
        }
        box.add(ToolSpec("image_edit", "Edit a picture; saves a NEW file next to it (the original stays). action: info | resize (width " +
            "and/or height px) | crop (box 'left,top,right,bottom' or 'square') | rotate (angle, clockwise) | flip (direction horizontal|" +
            "vertical) | grayscale (black and white) | convert (format jpg|png|webp) | compress (quality 1-95) | brightness|contrast (amount, " +
            "1 = same, 1.3 = more) | text (text, position top|bottom).",
            mapOf("path" to T.S, "action" to T.enum("info", "resize", "crop", "rotate", "flip", "grayscale", "convert", "compress", "brightness",
                "contrast", "text"), "width" to T.N, "height" to T.N, "angle" to T.N, "box" to T.S, "direction" to T.S, "format" to T.S,
                "quality" to T.N, "amount" to T.N, "text" to T.S, "position" to T.S), listOf("path", "action")), P) { a, rc -> imageEdit(a, rc) }
        box.add(ToolSpec("media_info", "What a video, sound or picture file is: length, size, resolution.", mapOf("path" to T.S), listOf("path")), P) { a, _ ->
            val f = file(a["path"])
            if (!f.isFile) return@add jobj("error" to "I cannot find ${f.path}")
            if (f.extension.lowercase() in IMAGES) {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, o)
                return@add jobj("file" to f.path, "width" to o.outWidth, "height" to o.outHeight, "size" to Files.humanSize(f.length()))
            }
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(f.path)
                fun m(k: Int) = r.extractMetadata(k)
                jobj("file" to f.path, "size" to Files.humanSize(f.length()),
                    "seconds" to (m(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000.0 }),
                    "width" to m(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), "height" to m(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                    "rotation" to m(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), "has_video" to (m(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"),
                    "has_audio" to (m(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"), "type" to m(MediaMetadataRetriever.METADATA_KEY_MIMETYPE),
                    "bitrate" to m(MediaMetadataRetriever.METADATA_KEY_BITRATE))
            } catch (ex: Exception) {
                jobj("error" to "this file cannot be read as video or sound")
            } finally {
                r.release()
            }
        }
        box.add(ToolSpec("video_edit", "Edit a video; saves NEW files (the original stays). action: trim (start, end: seconds or m:ss) | " +
            "mute | extract_audio | snapshot (one picture at 'at') | frames (pictures every N seconds, to see what happens: then view_image " +
            "them) | gif (an animated GIF of a short part: start, end, fps up to 10, width up to 480).",
            mapOf("path" to T.S, "action" to T.enum("trim", "mute", "extract_audio", "snapshot", "frames", "gif"), "start" to T.S, "end" to T.S,
                "at" to T.S, "every" to T.N, "fps" to T.N, "width" to T.N), listOf("path", "action")), P) { a, rc -> videoEdit(a, rc) }
        box.add(ToolSpec("transcribe_audio", "Write down what is said in a recording, voice note or video (saves a .txt next to it and " +
            "returns the text). Needs a Groq key (free) or an OpenAI key. language optional (en, fr…).",
            mapOf("path" to T.S, "language" to T.S), listOf("path")), P) { a, rc -> transcribe(a, rc) }
        box.add(ToolSpec("generate_image", "Create a new picture from a description (needs a Gemini or OpenAI key). Saved in Pictures/Artu.",
            mapOf("prompt" to T.S, "filename" to T.S), listOf("prompt")), P) { a, rc -> generate(a, rc) }
        box.add(ToolSpec("make_chart", "Draw a bar, line or pie chart from numbers and save it as a picture (Pictures/Artu). labels and " +
            "values: lists of the same length.", mapOf("kind" to T.enum("bar", "line", "pie"), "labels" to T.ARR_ANY, "values" to T.ARR_ANY,
            "title" to T.S, "filename" to T.S), listOf("kind", "labels", "values")), P) { a, rc -> chart(a, rc) }
        box.add(ToolSpec("render_pdf", "Turn a PDF page into a picture (to look at scanned PDFs with view_image, or to share a page). " +
            "page: 1 = first. look=true gives you the picture directly.", mapOf("path" to T.S, "page" to T.N, "look" to T.B),
            listOf("path")), P) { a, rc -> renderPdf(a, rc) }
    }

    // ------------------------------------------------------------------------------------------- pictures
    private fun imageEdit(a: Map<String, Any?>, rc: RequestContext): Map<String, Any?> {
        val f = file(a["path"])
        if (!f.isFile) return jobj("done" to false, "reason" to "I cannot find ${f.path}")
        val action = a.s("action").lowercase()
        var bmp = load(f) ?: return jobj("done" to false, "reason" to "this is not a picture I can open")
        if (action == "info") return jobj("file" to f.path, "width" to bmp.width, "height" to bmp.height, "size" to Files.humanSize(f.length()))
        var ext = f.extension.lowercase().let { if (it in setOf("jpg", "jpeg", "png", "webp")) it else "jpg" }
        when (action) {
            "resize" -> {
                var w = (a.n("width") ?: 0.0).toInt()
                var h = (a.n("height") ?: 0.0).toInt()
                if (w <= 0 && h <= 0) return jobj("done" to false, "reason" to "give width or height in pixels")
                if (w > 0 && h <= 0) h = Math.round(bmp.height * w.toDouble() / bmp.width).toInt()
                if (h > 0 && w <= 0) w = Math.round(bmp.width * h.toDouble() / bmp.height).toInt()
                bmp = Bitmap.createScaledBitmap(bmp, w.coerceIn(1, 8000), h.coerceIn(1, 8000), true)
            }
            "crop" -> {
                val box0 = a.s("box").lowercase()
                val r = if (box0 in setOf("square", "center", "centre", "carré", "carre")) {
                    val s = minOf(bmp.width, bmp.height)
                    intArrayOf((bmp.width - s) / 2, (bmp.height - s) / 2, (bmp.width + s) / 2, (bmp.height + s) / 2)
                } else {
                    val nums = Regex("-?\\d+").findAll(box0).map { it.value.toInt() }.toList()
                    if (nums.size != 4) return jobj("done" to false, "reason" to "give box as 'left,top,right,bottom' in pixels, or 'square'")
                    nums.toIntArray()
                }
                val l = r[0].coerceIn(0, bmp.width - 1)
                val t = r[1].coerceIn(0, bmp.height - 1)
                bmp = Bitmap.createBitmap(bmp, l, t, (r[2] - l).coerceIn(1, bmp.width - l), (r[3] - t).coerceIn(1, bmp.height - t))
            }
            "rotate" -> bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate((a.n("angle") ?: 90.0).toFloat()) }, true)
            "flip" -> {
                val v = a.s("direction").lowercase().startsWith("v")
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postScale(if (v) 1f else -1f, if (v) -1f else 1f) }, true)
            }
            "grayscale" -> bmp = filtered(bmp, ColorMatrix().apply { setSaturation(0f) })
            "brightness" -> {
                val k = (a.n("amount") ?: 1.3).toFloat().coerceIn(0f, 5f)
                bmp = filtered(bmp, ColorMatrix().apply { setScale(k, k, k, 1f) })
            }
            "contrast" -> {
                val k = (a.n("amount") ?: 1.3).toFloat().coerceIn(0f, 5f)
                val off = 128 * (1 - k)
                bmp = filtered(bmp, ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, off, 0f, k, 0f, 0f, off, 0f, 0f, k, 0f, off, 0f, 0f, 0f, 1f, 0f)))
            }
            "text" -> {
                val text = a.s("text").ifBlank { return jobj("done" to false, "reason" to "give the text to write on the picture") }
                val out = bmp.copy(Bitmap.Config.ARGB_8888, true)
                val c = Canvas(out)
                val size = maxOf(14f, out.height / 14f)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
                val y = if (a.s("position").lowercase().startsWith("t")) size * 1.3f else out.height - size * 0.7f
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = maxOf(2f, size / 10)
                paint.color = Color.BLACK
                c.drawText(text, out.width / 2f, y, paint)
                paint.style = Paint.Style.FILL
                paint.color = Color.WHITE
                c.drawText(text, out.width / 2f, y, paint)
                bmp = out
            }
            "convert" -> {
                ext = a.s("format").lowercase().removePrefix(".").replace("jpeg", "jpg")
                if (ext !in setOf("jpg", "png", "webp")) return jobj("done" to false, "reason" to "format must be jpg, png or webp")
            }
            "compress" -> if (ext == "png") ext = "jpg"
            else -> return jobj("error" to "unknown action $action")
        }
        val out = newName(f, if (action == "convert") "converted" else action, ext)
        e.checkpoints.beforeChange(rc.checkpoint, out)
        save(bmp, out, (a.n("quality") ?: if (action == "compress") 60.0 else 92.0).toInt())
        return jobj("done" to true, "saved" to out.path, "width" to bmp.width, "height" to bmp.height, "size" to Files.humanSize(out.length()),
            "original_kept" to f.path)
    }

    // ------------------------------------------------------------------------------------------- video
    /** Run a Media3 Transformer export and wait for it (Transformer must live on a thread with a Looper: the main one). */
    private fun export(item: EditedMediaItem, out: File, rc: RequestContext): String? {
        val main = Handler(Looper.getMainLooper())
        val latch = CountDownLatch(1)
        var error: String? = null
        var transformer: Transformer? = null
        main.post {
            try {
                transformer = Transformer.Builder(ctx).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) = latch.countDown()
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        error = exportException.message ?: "the video could not be processed"
                        latch.countDown()
                    }
                }).build().also { it.start(item, out.path) }
            } catch (ex: Exception) {
                error = ex.message ?: ex.javaClass.simpleName
                latch.countDown()
            }
        }
        val end = System.currentTimeMillis() + 15 * 60_000
        while (!latch.await(500, TimeUnit.MILLISECONDS)) {
            if (rc.cancelled || System.currentTimeMillis() > end) {
                main.post { transformer?.cancel() }
                out.delete()
                return if (rc.cancelled) "stopped by the owner" else "it took too long"
            }
        }
        return error
    }

    private fun videoEdit(a: Map<String, Any?>, rc: RequestContext): Map<String, Any?> {
        val f = file(a["path"])
        if (!f.isFile) return jobj("done" to false, "reason" to "I cannot find ${f.path}")
        val uri = android.net.Uri.fromFile(f)
        val action = a.s("action").lowercase()
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            val length = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
            when (action) {
                "trim" -> {
                    val s = seconds(a["start"]) ?: 0.0
                    val en = seconds(a["end"]) ?: length
                    if (en <= s) return jobj("done" to false, "reason" to "the end must be after the start")
                    val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs((s * 1000).toLong()).setEndPositionMs((en * 1000).toLong()).build()
                    val item = EditedMediaItem.Builder(MediaItem.Builder().setUri(uri).setClippingConfiguration(clip).build()).build()
                    val out = newName(f, "cut", "mp4", "videos")
                    e.checkpoints.beforeChange(rc.checkpoint, out)
                    export(item, out, rc)?.let { return jobj("done" to false, "reason" to it) }
                    return jobj("done" to true, "saved" to out.path, "seconds" to en - s)
                }
                "mute", "extract_audio" -> {
                    val audio = action == "extract_audio"
                    val item = EditedMediaItem.Builder(MediaItem.fromUri(uri)).setRemoveAudio(!audio).setRemoveVideo(audio).build()
                    val out = newName(f, if (audio) "sound" else "no sound", if (audio) "m4a" else "mp4", "videos")
                    e.checkpoints.beforeChange(rc.checkpoint, out)
                    export(item, out, rc)?.let { return jobj("done" to false, "reason" to it) }
                    return jobj("done" to true, "saved" to out.path)
                }
                "snapshot" -> {
                    val t = seconds(a["at"]) ?: 0.0
                    val bmp = r.getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: return jobj("done" to false, "reason" to "no picture at that moment")
                    val out = newName(f, "frame ${t.toInt()}s", "jpg")
                    e.checkpoints.beforeChange(rc.checkpoint, out)
                    save(bmp, out)
                    return jobj("done" to true, "saved" to out.path)
                }
                "frames" -> {
                    val every = (a.n("every") ?: maxOf(1.0, if (length > 0) length / 6 else 5.0)).coerceAtLeast(0.5)
                    val folder = Files.freeName(File(f.parentFile?.takeIf { it.canWrite() && !inCache(it) } ?: e.outDir("pictures"), "${f.nameWithoutExtension} (frames)"))
                    e.checkpoints.createdFolder(rc.checkpoint, folder)
                    folder.mkdirs()
                    val saved = ArrayList<String>()
                    var t = 0.0
                    while (t <= length && saved.size < 12 && !rc.cancelled) {
                        r.getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let {
                            saved.add(save(fit(it, 640), File(folder, String.format("frame_%02d.jpg", saved.size + 1))).path)
                        }
                        t += every
                    }
                    if (saved.isEmpty()) return jobj("done" to false, "reason" to "no frames could be read")
                    return jobj("done" to true, "folder" to folder.path, "frames" to saved, "every_seconds" to every,
                        "next" to "Look at the frames with view_image to see what happens in the video.")
                }
                "gif" -> {
                    val s = seconds(a["start"]) ?: 0.0
                    val en = minOf(seconds(a["end"]) ?: (s + 5), s + 10.0, if (length > 0) length else s + 5)
                    if (en <= s) return jobj("done" to false, "reason" to "the end must be after the start")
                    val fps = (a.n("fps") ?: 8.0).coerceIn(1.0, 10.0)
                    val width = (a.n("width") ?: 360.0).toInt().coerceIn(80, 480)
                    val out = newName(f, "gif", "gif")
                    e.checkpoints.beforeChange(rc.checkpoint, out)
                    var encoder: GifEncoder? = null
                    var w = 0
                    var h = 0
                    FileOutputStream(out).use { stream ->
                        var t = s
                        while (t < en && !rc.cancelled) {
                            val frame = r.getFrameAtTime((t * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: break
                            if (encoder == null) {
                                w = width
                                h = maxOf(1, Math.round(frame.height * width.toDouble() / frame.width).toInt())
                                encoder = GifEncoder(stream, w, h)
                            }
                            val scaled = Bitmap.createScaledBitmap(frame, w, h, true)
                            val px = IntArray(w * h)
                            scaled.getPixels(px, 0, w, 0, 0, w, h)
                            encoder!!.addFrame(px, (1000 / fps).toInt())
                            t += 1.0 / fps
                        }
                        encoder?.finish()
                    }
                    if (encoder == null || encoder!!.frames == 0) {
                        out.delete()
                        return jobj("done" to false, "reason" to "no frames could be read from the video")
                    }
                    return jobj("done" to true, "saved" to out.path, "frames" to encoder!!.frames, "size" to Files.humanSize(out.length()))
                }
                else -> return jobj("error" to "action must be trim, mute, extract_audio, snapshot, frames or gif")
            }
        } catch (ex: Exception) {
            return jobj("done" to false, "reason" to "${ex.javaClass.simpleName}: ${ex.message}".take(200))
        } finally {
            r.release()
        }
    }

    // ------------------------------------------------------------------------------------------- sound -> text
    private fun multipart(fields: Map<String, String>, file: File): Pair<String, ByteArray> {
        val boundary = "----artu" + System.nanoTime()
        val out = ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
        for ((k, v) in fields) w("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n")
        w("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${file.name.replace("\"", "")}\"\r\nContent-Type: application/octet-stream\r\n\r\n")
        out.write(file.readBytes())
        w("\r\n--$boundary--\r\n")
        return "multipart/form-data; boundary=$boundary" to out.toByteArray()
    }

    private fun transcribe(a: Map<String, Any?>, rc: RequestContext): Map<String, Any?> {
        val f = file(a["path"])
        if (!f.isFile) return jobj("done" to false, "reason" to "I cannot find ${f.path}")
        val groq = e.vault.key("GROQ_API_KEY")
        val openai = e.vault.key("OPENAI_API_KEY")
        if (groq.isNullOrBlank() && openai.isNullOrBlank()) {
            return jobj("done" to false, "reason" to "To write down speech I need a Groq key (free at console.groq.com) or an OpenAI key: add one in Settings → Brains.")
        }
        var src = f
        var tmp: File? = null
        val ok = setOf("mp3", "m4a", "wav", "ogg", "flac", "webm", "opus", "mpeg", "mpga", "aac")
        if (f.extension.lowercase() !in ok || f.length() > 24_000_000) { // take the sound only (small file)
            tmp = File(ctx.cacheDir, "sound-${System.currentTimeMillis()}.m4a")
            val item = EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.fromFile(f))).setRemoveVideo(true).build()
            export(item, tmp, rc)?.let { return jobj("done" to false, "reason" to "I could not read the sound of this file ($it)") }
            src = tmp
        }
        try {
            if (src.length() > 24_000_000) return jobj("done" to false, "reason" to "the recording is too long (more than about 25 MB of sound)")
            val lang = a.s("language").take(2).lowercase()
            val (url, key, model) = if (!groq.isNullOrBlank()) Triple("https://api.groq.com/openai/v1/audio/transcriptions", groq, "whisper-large-v3-turbo")
            else Triple("https://api.openai.com/v1/audio/transcriptions", openai!!, "whisper-1")
            val fields = linkedMapOf("model" to model, "response_format" to "json")
            if (lang.isNotBlank()) fields["language"] = lang
            val (type, body) = multipart(fields, src)
            val r = e.http.request("POST", url, mapOf("Authorization" to "Bearer $key", "Content-Type" to type), body, 300_000)
            if (r.status >= 400) throw HttpError(r.status, "HTTP ${r.status}: ${r.body.take(200)}")
            val text = r.json()?.get("text")?.toString() ?: ""
            val out = newName(f, "transcript", "txt", "documents")
            e.checkpoints.beforeChange(rc.checkpoint, out)
            out.writeText(text)
            return jobj("done" to true, "saved" to out.path, "how" to if (!groq.isNullOrBlank()) "Groq (online)" else "OpenAI (online)",
                "words" to text.split(Regex("\\s+")).count { it.isNotEmpty() }, "text" to text.take(5000))
        } finally {
            tmp?.delete()
        }
    }

    // ------------------------------------------------------------------------------------------- creating
    private fun slug(t: String) = t.lowercase().replace(Regex("[^\\p{L}\\p{N}-]+"), "_").trim('_').take(40).ifEmpty { "picture" }

    private fun generate(a: Map<String, Any?>, rc: RequestContext): Map<String, Any?> {
        val gem = e.vault.key("GEMINI_API_KEY")
        val oai = e.vault.key("OPENAI_API_KEY")
        val prompt = a.s("prompt")
        val out = Files.freeName(File(e.outDir("pictures"), slug(a.s("filename").ifBlank { prompt }) + ".png"))
        val raw: ByteArray
        val how: String
        try {
            if (!gem.isNullOrBlank()) {
                val model = e.settings.str("IMAGE_MODEL").ifBlank { "gemini-2.5-flash-image" }
                val r = e.http.postJson("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
                    jobj("contents" to listOf(jobj("parts" to listOf(jobj("text" to prompt))))), mapOf("x-goog-api-key" to gem), 180_000)
                if (r.status >= 400) throw HttpError(r.status, "Gemini: HTTP ${r.status} ${r.body.take(200)}")
                val parts = r.json()?.list("candidates")?.flatMap { c -> Json.asMap(c)?.map("content")?.list("parts") ?: emptyList() } ?: emptyList()
                val data = parts.mapNotNull { Json.asMap(it)?.let { p -> p.map("inlineData") ?: p.map("inline_data") } }.firstOrNull()
                    ?: return jobj("done" to false, "reason" to "Gemini did not return a picture (it may have refused this description)")
                raw = Base64.decode(data["data"].toString(), Base64.DEFAULT)
                how = "Gemini ($model)"
            } else if (!oai.isNullOrBlank()) {
                val model = e.settings.str("IMAGE_MODEL").ifBlank { "gpt-image-1" }
                val r = e.http.postJson("https://api.openai.com/v1/images/generations", jobj("model" to model, "prompt" to prompt, "size" to "1024x1024"),
                    mapOf("Authorization" to "Bearer $oai"), 180_000)
                if (r.status >= 400) throw HttpError(r.status, "OpenAI: HTTP ${r.status} ${r.body.take(200)}")
                raw = Base64.decode(Json.asMap(r.json()?.list("data")?.firstOrNull())?.get("b64_json").toString(), Base64.DEFAULT)
                how = "OpenAI ($model)"
            } else {
                return jobj("done" to false, "reason" to "To create pictures I need a Gemini key (free at aistudio.google.com) or an OpenAI key: add one in Settings → Brains.")
            }
        } catch (ex: Exception) {
            return jobj("done" to false, "reason" to (ex.message ?: "the picture service failed").take(250))
        }
        e.checkpoints.beforeChange(rc.checkpoint, out)
        out.writeBytes(raw)
        return jobj("done" to true, "saved" to out.path, "how" to how, "size" to Files.humanSize(out.length()))
    }

    private fun chart(a: Map<String, Any?>, rc: RequestContext): Map<String, Any?> {
        fun items(v: Any?): List<String> = when (v) {
            is List<*> -> v.map { it.toString() }
            else -> v?.toString()?.split(",")?.map { it.trim() } ?: emptyList()
        }
        val vals = items(a["values"]).map { it.replace(" ", "").replace(",", "").toDoubleOrNull() ?: return jobj("done" to false, "reason" to "values must be numbers") }
        val labels = items(a["labels"]).map { it.take(18) }.take(vals.size)
        if (vals.isEmpty() || labels.size != vals.size) return jobj("done" to false, "reason" to "give as many labels as values")
        val kind = a.s("kind", "bar")
        val W = 1200f
        val H = 720f
        val M = 90f
        val bmp = Bitmap.createBitmap(W.toInt(), H.toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val colors = listOf("#2563eb", "#f97316", "#10b981", "#a855f7", "#ef4444", "#14b8a6", "#eab308", "#64748b").map { Color.parseColor(it) }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#111827"); textAlign = Paint.Align.CENTER }
        text.textSize = 34f
        text.typeface = Typeface.DEFAULT_BOLD
        c.drawText(a.s("title"), W / 2, 52f, text)
        text.typeface = Typeface.DEFAULT
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fun fmt(v: Double) = if (v == Math.floor(v)) String.format("%,d", v.toLong()) else String.format("%,.1f", v)
        if (kind == "pie") {
            val total = vals.filter { it > 0 }.sum().takeIf { it > 0 } ?: 1.0
            var start = -90f
            val oval = RectF(M, M + 10, H - 40, H - 40)
            vals.forEachIndexed { i, v ->
                val sweep = (360 * maxOf(v, 0.0) / total).toFloat()
                fill.color = colors[i % colors.size]
                c.drawArc(oval, start, sweep, true, fill)
                start += sweep
            }
            text.textAlign = Paint.Align.LEFT
            text.textSize = 24f
            labels.forEachIndexed { i, lab ->
                val y = M + 30 + i * 44
                fill.color = colors[i % colors.size]
                c.drawRect(H + 20, y, H + 48, y + 28, fill)
                c.drawText("$lab: ${fmt(vals[i])} (${Math.round(100 * maxOf(vals[i], 0.0) / total)}%)", H + 60, y + 22, text)
            }
        } else {
            val top = M
            val bottom = H - M
            val left = M + 40
            val right = W - 40
            val hi = maxOf(vals.max(), 0.0).takeIf { it != 0.0 } ?: 1.0
            val lo = minOf(vals.min(), 0.0)
            val span = (hi - lo).takeIf { it != 0.0 } ?: 1.0
            fun yOf(v: Double) = (bottom - (v - lo) / span * (bottom - top)).toFloat()
            val grid = Paint().apply { color = Color.parseColor("#e5e7eb"); strokeWidth = 1f }
            text.textSize = 18f
            text.textAlign = Paint.Align.RIGHT
            text.color = Color.parseColor("#6b7280")
            for (k in 0..4) {
                val v = lo + span * k / 4
                c.drawLine(left, yOf(v), right, yOf(v), grid)
                c.drawText(fmt(v), left - 10, yOf(v) + 6, text)
            }
            val slot = (right - left) / vals.size
            text.textAlign = Paint.Align.CENTER
            text.textSize = 20f
            val pts = ArrayList<Pair<Float, Float>>()
            vals.forEachIndexed { i, v ->
                val cx = left + slot * (i + 0.5f)
                if (kind == "line") pts.add(cx to yOf(v)) else {
                    fill.color = colors[i % colors.size]
                    c.drawRect(cx - slot * 0.32f, yOf(maxOf(v, 0.0)), cx + slot * 0.32f, yOf(minOf(v, 0.0)), fill)
                }
                text.color = Color.parseColor("#374151")
                c.drawText(labels[i], cx, bottom + 30, text)
                text.color = Color.parseColor("#111827")
                c.drawText(fmt(v), cx, yOf(v) - 14, text)
            }
            if (pts.isNotEmpty()) {
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors[0]; strokeWidth = 5f; style = Paint.Style.STROKE }
                for (k in 1 until pts.size) c.drawLine(pts[k - 1].first, pts[k - 1].second, pts[k].first, pts[k].second, line)
                fill.color = colors[0]
                pts.forEach { c.drawCircle(it.first, it.second, 7f, fill) }
            }
            c.drawLine(left, bottom, right, bottom, Paint().apply { color = Color.parseColor("#9ca3af"); strokeWidth = 2f })
        }
        val out = Files.freeName(File(e.outDir("pictures"), slug(a.s("filename").ifBlank { a.s("title").ifBlank { "chart" } }) + ".png"))
        e.checkpoints.beforeChange(rc.checkpoint, out)
        save(bmp, out, 100)
        return jobj("done" to true, "saved" to out.path)
    }

    private fun renderPdf(a: Map<String, Any?>, rc: RequestContext): Map<String, Any?> {
        val f = file(a["path"])
        if (!f.isFile) return jobj("done" to false, "reason" to "I cannot find ${f.path}")
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { pdf ->
                val n = (a.n("page") ?: 1.0).toInt().coerceIn(1, pdf.pageCount)
                pdf.openPage(n - 1).use { page ->
                    val scale = 1240f / page.width
                    val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, Matrix().apply { setScale(scale, scale) }, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val out = Files.freeName(File(e.outDir("pictures"), "${f.nameWithoutExtension} page $n.png"))
                    e.checkpoints.beforeChange(rc.checkpoint, out)
                    save(bmp, out, 100)
                    val res = jobj("done" to true, "saved" to out.path, "page" to n, "pages" to pdf.pageCount)
                    if (a.b("look")) lookAt(bmp, out.name)["_image_b64"]?.let { res["_image_b64"] = it }
                    res
                }
            }
        }
    }
}
