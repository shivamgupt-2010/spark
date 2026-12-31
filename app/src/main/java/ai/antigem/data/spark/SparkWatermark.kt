package ai.antigem.data.spark

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Enforces Spark Free-plan watermarks on exported images, HTML/web mini-apps, and video overlays.
 *
 * Watermark is ALWAYS active on Spark Free and disabled only when server-verified entitlements
 * report `watermark_free = true` (admin or active paid Shiv Pro / Shiv Plus plan starting Feb 2027).
 */
object SparkWatermark {
    const val LABEL = "MADE WITH SPARK"
    const val BADGE_TEXT = "⚡ Made with Spark"

    fun isRequired(): Boolean = !SparkEntitlementsState.isWatermarkFree()

    /**
     * Burns a non-removable Spark corner pill + subtle diagonal micro-stamp directly into bitmap pixels.
     * Returns original [bytes] untouched when [isRequired] is false or decoding fails.
     */
    fun applyToImageBytes(bytes: ByteArray, mimeType: String): ByteArray {
        if (!isRequired()) return bytes
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
        return try {
            val out = applyToBitmap(src)
            val format = when {
                mimeType.contains("jpeg", true) || mimeType.contains("jpg", true) -> Bitmap.CompressFormat.JPEG
                mimeType.contains("webp", true) -> @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                else -> Bitmap.CompressFormat.PNG
            }
            val bos = ByteArrayOutputStream(bytes.size + 4096)
            out.compress(format, 94, bos)
            if (out !== src) out.recycle()
            src.recycle()
            bos.toByteArray()
        } catch (_: Exception) {
            src.recycle()
            bytes
        }
    }

    /** Draws both a subtle tiled diagonal mark and a crisp bottom-right pill directly into pixels. */
    fun applyToBitmap(source: Bitmap): Bitmap {
        val out = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()
        val unit = min(w, h).coerceAtLeast(180f)

        // 1. Subtle diagonal tiled mark (hard to crop out cleanly)
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(34, 255, 255, 255)
            textSize = (unit * 0.042f).coerceIn(14f, 44f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val stepX = max(tilePaint.measureText(LABEL) * 1.9f, unit * 0.45f)
        val stepY = max(tilePaint.textSize * 5.2f, unit * 0.28f)
        canvas.save()
        canvas.rotate(-28f, w / 2f, h / 2f)
        var y = -h
        while (y < h * 2f) {
            var x = -w
            while (x < w * 2f) {
                canvas.drawText(LABEL, x, y, tilePaint)
                x += stepX
            }
            y += stepY
        }
        canvas.restore()

        // 2. Crisp bottom-right pill badge
        drawCornerPill(canvas, w, h, unit)
        return out
    }

    /** Transparent PNG-ready video overlay bitmap for ffmpeg / MediaCodec burn-in on Spark Free exports. */
    fun createVideoOverlayBitmap(width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width.coerceAtLeast(64), height.coerceAtLeast(64), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawCornerPill(canvas, width.toFloat(), height.toFloat(), min(width, height).toFloat())
        return bmp
    }

    /** Generates ffmpeg filtergraph arg string to burn a permanent Spark watermark into exported videos. */
    fun ffmpegVideoWatermarkFilter(): String =
        "drawtext=text='MADE WITH SPARK':fontcolor=white@0.88:fontsize=h*0.026:" +
            "box=1:boxcolor=0x0B0C1A@0.72:boxborderw=10:x=w-tw-24:y=h-th-24"

    private fun drawCornerPill(canvas: Canvas, w: Float, h: Float, unit: Float) {
        val textSize = (unit * 0.032f).coerceIn(13f, 34f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(242, 250, 204, 21) // Spark gold
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
        }
        val padH = textSize * 0.8f
        val padV = textSize * 0.45f
        val tw = textPaint.measureText(LABEL)
        val pillW = tw + padH * 2f
        val pillH = textSize + padV * 2f
        val margin = (unit * 0.03f).coerceIn(12f, 36f)
        val rect = RectF(w - margin - pillW, h - margin - pillH, w - margin, h - margin)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 11, 12, 26) // cosmic midnight
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(145, 168, 85, 247) // cosmic violet
            style = Paint.Style.STROKE
            strokeWidth = (textSize * 0.09f).coerceIn(1.5f, 3.5f)
        }
        val radius = pillH / 2f
        canvas.drawRoundRect(rect, radius, radius, bgPaint)
        canvas.drawRoundRect(rect, radius, radius, borderPaint)

        val fm = textPaint.fontMetrics
        val textY = rect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(LABEL, rect.left + padH, textY, textPaint)
    }

    /**
     * Injects a tamper-resistant "Made with Spark" badge + generator meta tag into exported HTML apps/mini-apps
     * on the Spark Free plan (includes a MutationObserver that re-attaches the badge if removed at runtime).
     */
    fun injectIntoHtml(html: String): String {
        if (!isRequired()) return html
        if (html.contains("data-spark-watermark=\"free\"")) return html
        val meta = """<meta name="generator" content="Spark Free — Made with Spark">"""
        val badgeScript = """
<div id="spark-free-badge" data-spark-watermark="free" style="position:fixed!important;right:12px!important;bottom:12px!important;z-index:2147483647!important;display:inline-flex!important;align-items:center!important;gap:6px!important;padding:6px 12px!important;border-radius:999px!important;background:rgba(11,12,26,0.88)!important;border:1px solid rgba(168,85,247,0.65)!important;color:#facc15!important;font:700 11px/1 system-ui,-apple-system,sans-serif!important;letter-spacing:0.06em!important;text-transform:uppercase!important;pointer-events:auto!important;user-select:none!important;box-shadow:0 4px 16px rgba(0,0,0,0.35)!important;">&#9889; MADE WITH SPARK</div>
<script>(function(){var h=document.getElementById('spark-free-badge');if(!h)return;var t=h.outerHTML;new MutationObserver(function(){var cur=document.getElementById('spark-free-badge');if(!cur||getComputedStyle(cur).display==='none'||getComputedStyle(cur).visibility==='hidden'||parseFloat(getComputedStyle(cur).opacity)<0.5){if(cur)cur.remove();document.body.insertAdjacentHTML('beforeend',t);}}).observe(document.documentElement,{childList:true,subtree:true,attributes:true});})();</script>
""".trimIndent()
        val withMeta = if (html.contains("</head>", ignoreCase = true)) {
            html.replaceFirst(Regex("</head>", RegexOption.IGNORE_CASE), "$meta\n</head>")
        } else {
            "$meta\n$html"
        }
        return if (withMeta.contains("</body>", ignoreCase = true)) {
            withMeta.replaceFirst(Regex("</body>", RegexOption.IGNORE_CASE), "$badgeScript\n</body>")
        } else {
            "$withMeta\n$badgeScript"
        }
    }

    fun applyToArtifactBytes(fileName: String, mimeType: String, bytes: ByteArray): ByteArray {
        if (!isRequired()) return bytes
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            ext in setOf("html", "htm") || mimeType.equals("text/html", true) ->
                injectIntoHtml(bytes.toString(Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
            ext in setOf("png", "jpg", "jpeg", "webp") || mimeType.startsWith("image/", true) ->
                applyToImageBytes(bytes, mimeType)
            else -> bytes
        }
    }
}
