package com.sntch.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import java.io.File

/** CSV export through the system share sheet. */
fun shareCsv(context: Context, fileName: String, csv: String) {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val file = File(dir, fileName)
    file.writeText(csv)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, fileName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Export CSV"))
}

/**
 * Print report through the Android print service. The document is drawn to a
 * PDF page so it works with any installed print service, including Save as PDF.
 */
fun printReport(context: Context, jobName: String, lines: List<String>) {
    val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
    val adapter = TextPrintAdapter(jobName, lines)
    printManager.print(jobName, adapter, PrintAttributes.Builder().build())
}

private class TextPrintAdapter(
    private val jobName: String,
    private val lines: List<String>,
) : PrintDocumentAdapter() {

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes?,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback?,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback?.onLayoutCancelled()
            return
        }
        callback?.onLayoutFinished(PrintDocumentInfo.Builder(jobName).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor?,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback?,
    ) {
        val pageWidth = 595
        val pageHeight = 842
        val paint = android.graphics.Paint().apply {
            textSize = 11f
            isAntiAlias = true
            color = android.graphics.Color.BLACK
        }
        val heading = android.graphics.Paint(paint).apply { textSize = 16f; isFakeBoldText = true }
        val document = PdfDocument()
        try {
            var pageNumber = 1
            var index = 0
            while (index < lines.size) {
                val page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                val canvas = page.canvas
                var y = 48f
                canvas.drawText("SNTCH report", 40f, y, heading)
                y += 26f
                while (index < lines.size && y < pageHeight - 40f) {
                    canvas.drawText(lines[index], 40f, y, paint)
                    y += 16f
                    index++
                }
                document.finishPage(page)
                pageNumber++
            }
            destination?.let { descriptor ->
                java.io.FileOutputStream(descriptor.fileDescriptor).use { document.writeTo(it) }
            }
            callback?.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (error: Exception) {
            callback?.onWriteFailed(error.message)
        } finally {
            document.close()
        }
    }
}
