package com.example.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.DisciplineEngine
import com.example.domain.GridStatus
import com.example.domain.InrFormatter
import com.example.domain.IstDateUtil
import com.example.domain.SavingsGrid
import java.io.IOException

data class ExportResult(
    val uri: Uri,
    val displayPath: String,
)

/**
 * Generates an archival certificate-style PNG of a COMPLETED 10x10 savings grid
 * and saves it to Pictures/FinancialDisciplineTracker/ via MediaStore (zero broad
 * storage permissions required on Android 10+).
 */
object PngExporter {
    private const val SUBFOLDER = "FinancialDisciplineTracker"

    fun exportCompletedGridToDevice(
        context: Context,
        grid: SavingsGrid,
        userName: String,
    ): Result<ExportResult> {
        if (grid.gridStatus != GridStatus.COMPLETED) {
            return Result.failure(IllegalStateException("Only completed grids can be exported as PNG."))
        }

        val bitmap = renderGridBitmap(grid, userName)
        val fileName = "FDT_n${grid.nInt}_${grid.startDate}_completed.png"

        return try {
            val resolver = context.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$SUBFOLDER")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                ?: throw IOException("Could not create MediaStore entry for PNG export.")

            resolver.openOutputStream(uri)?.use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("Failed to encode PNG bitmap.")
                }
            } ?: throw IOException("Unable to open output stream for exported PNG.")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
            }

            Result.success(
                ExportResult(
                    uri = uri,
                    displayPath = "Pictures/$SUBFOLDER/$fileName",
                ),
            )
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Launches an ACTION_SEND intent pre-targeted at Google Drive when installed,
     * falling back to the standard share sheet so the local copy is always preserved.
     */
    fun launchShareToDrive(context: Context, uri: Uri, grid: SavingsGrid): Boolean {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(
                Intent.EXTRA_SUBJECT,
                "Completed 10x10 Savings Grid (${InrFormatter.format(grid.totalAmount)})",
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val driveIntent = Intent(shareIntent).apply {
            setPackage("com.google.android.apps.docs")
        }

        return try {
            if (driveIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(driveIntent)
            } else {
                val chooser = Intent.createChooser(shareIntent, "Upload PNG to Google Drive").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun renderGridBitmap(grid: SavingsGrid, userName: String): Bitmap {
        val width = 1200
        val height = 1560
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Warm ivory ledger background
        canvas.drawColor(Color.parseColor("#FAF8F3"))

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B6E4F")
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, width.toFloat(), 240f, headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 44f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#C8EFE0")
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val goldBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5BC70")
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        canvas.drawText("Financial Discipline Tracker", 60f, 92f, titlePaint)
        canvas.drawText("100-Day Completed Savings Grid Certificate", 60f, 140f, subtitlePaint)
        canvas.drawText("SAVED BY: ${userName.uppercase().ifBlank { "SAVER" }}", 60f, 195f, goldBadgePaint)

        val completionDate = grid.completedAt?.toDate()?.time?.let { IstDateUtil.formatDateIst(it) }
            ?: grid.lastStrikeDate
            ?: "Completed"

        val metaCardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val metaBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D5DDD7")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val metaRect = RectF(60f, 275f, width - 60f, 405f)
        canvas.drawRoundRect(metaRect, 20f, 20f, metaCardPaint)
        canvas.drawRoundRect(metaRect, 20f, 20f, metaBorderPaint)

        val metaLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#556058")
            textSize = 21f
        }
        val metaValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1B1C18")
            textSize = 31f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val colWidth = (width - 160f) / 4f
        val labels = listOf("BASE (n)", "TOTAL SAVED", "START DATE (IST)", "COMPLETED (IST)")
        val values = listOf(
            InrFormatter.format(grid.nInt),
            InrFormatter.format(grid.totalAmount),
            grid.startDate,
            completionDate,
        )
        for (i in labels.indices) {
            val x = 86f + i * colWidth
            canvas.drawText(labels[i], x, 322f, metaLabelPaint)
            canvas.drawText(values[i], x, 368f, metaValuePaint)
        }

        // 10x10 Grid
        val gridLeft = 60f
        val gridTop = 445f
        val gridSizePx = width - 120f
        val gap = 8f
        val cellSize = (gridSizePx - gap * 9f) / 10f

        val cellFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D6F3E7")
            style = Paint.Style.FILL
        }
        val openCellFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val cellStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B6E4F")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val strikePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B6E4F")
            strokeWidth = 3.5f
            alpha = 110
            strokeCap = Paint.Cap.ROUND
        }
        val cellTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#002114")
            textSize = 21f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        for (row in 0 until 10) {
            for (col in 0 until 10) {
                val cellNum = row * 10 + col + 1
                val amount = DisciplineEngine.cellAmount(cellNum, grid.nInt)
                val left = gridLeft + col * (cellSize + gap)
                val top = gridTop + row * (cellSize + gap)
                val rect = RectF(left, top, left + cellSize, top + cellSize)
                val isStruck = grid.isCellStruck(cellNum)

                canvas.drawRoundRect(rect, 10f, 10f, if (isStruck) cellFillPaint else openCellFillPaint)
                canvas.drawRoundRect(rect, 10f, 10f, cellStrokePaint)

                if (isStruck) {
                    canvas.drawLine(left + 12f, top + 12f, left + cellSize - 12f, top + cellSize - 12f, strikePaint)
                    canvas.drawLine(left + cellSize - 12f, top + 12f, left + 12f, top + cellSize - 12f, strikePaint)
                }

                val label = InrFormatter.formatCellCompact(amount)
                val textY = top + cellSize / 2f - (cellTextPaint.descent() + cellTextPaint.ascent()) / 2f
                canvas.drawText(label, left + cellSize / 2f, textY, cellTextPaint)
            }
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#556058")
            textSize = 22f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "100 / 100 cells struck • Total formula: 5050 × ${grid.nInt} = ${InrFormatter.format(grid.totalAmount)}",
            width / 2f,
            1525f,
            footerPaint,
        )

        return bitmap
    }
}
