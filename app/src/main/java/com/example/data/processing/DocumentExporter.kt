package com.example.data.processing

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates high-quality multi-page PDF and spec-compliant OOXML DOCX files
 * containing scanned page images and extracted OCR text.
 * Also supports exporting to Storage Access Framework URIs (Google Drive / Dropbox providers)
 * and FileProvider sharing.
 */
object DocumentExporter {

    private fun exportDir(context: Context): File =
        File(context.cacheDir, "exports").apply { if (!exists()) mkdirs() }

    private fun sanitizeFileName(title: String): String =
        title.replace(Regex("[^a-zA-Z0-9_\\- ]"), "_")
            .trim()
            .replace(Regex("\\s+"), "_")
            .take(50)
            .ifBlank { "ScanVault_Document" }

    suspend fun generatePdfFile(
        context: Context,
        title: String,
        pages: List<Bitmap>,
        ocrText: String,
        includeOcrAppendix: Boolean = true
    ): File = withContext(Dispatchers.IO) {
        val file = File(exportDir(context), "${sanitizeFileName(title)}.pdf")
        val pdfDocument = PdfDocument()

        try {
            // High-DPI A4 page canvas (1654 x 2339 at ~200 DPI equivalent)
            val pageWidth = 1654
            val pageHeight = 2339
            val margin = 56f

            val bgPaint = Paint().apply { color = Color.WHITE }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(100, 116, 139)
                textSize = 26f
            }

            pages.forEachIndexed { index, bitmap ->
                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val page = pdfDocument.startPage(pageInfo)
                val canvas: Canvas = page.canvas
                canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), bgPaint)

                val availW = pageWidth - margin * 2
                val availH = pageHeight - margin * 2 - 44f
                val scale = minOf(availW / bitmap.width.toFloat(), availH / bitmap.height.toFloat())
                val drawW = bitmap.width * scale
                val drawH = bitmap.height * scale
                val left = margin + (availW - drawW) / 2f
                val top = margin + (availH - drawH) / 2f

                val destRect = RectF(left, top, left + drawW, top + drawH)
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
                canvas.drawBitmap(bitmap, null, destRect, imgPaint)

                canvas.drawText(
                    "$title  •  Halaman ${index + 1}/${pages.size}",
                    margin,
                    pageHeight - 24f,
                    footerPaint
                )
                pdfDocument.finishPage(page)
            }

            if (includeOcrAppendix && ocrText.isNotBlank()) {
                val lines = wrapTextLines(ocrText, 76)
                val linesPerPage = 44
                val chunks = lines.chunked(linesPerPage)
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(15, 23, 42)
                    textSize = 34f
                    isFakeBoldText = true
                }
                val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(30, 41, 59)
                    textSize = 24f
                }

                chunks.forEachIndexed { idx, chunkLines ->
                    val pageNum = pages.size + idx + 1
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
                    val page = pdfDocument.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), bgPaint)

                    var y = 86f
                    if (idx == 0) {
                        canvas.drawText("Teks OCR Terenkripsi — $title", margin, y, titlePaint)
                        y += 56f
                    }
                    chunkLines.forEach { line ->
                        canvas.drawText(line, margin, y, bodyPaint)
                        y += 34f
                    }
                    canvas.drawText("Lampiran Teks OCR  •  ScanVault", margin, pageHeight - 24f, footerPaint)
                    pdfDocument.finishPage(page)
                }
            }

            FileOutputStream(file).use { out ->
                pdfDocument.writeTo(out)
            }
            file
        } finally {
            pdfDocument.close()
        }
    }

    /**
     * Generates a valid Office Open XML (.docx) archive containing formatted title,
     * extracted OCR paragraphs, and embedded scanned page JPEGs.
     */
    suspend fun generateDocxFile(
        context: Context,
        title: String,
        pages: List<Bitmap>,
        ocrText: String
    ): File = withContext(Dispatchers.IO) {
        val file = File(exportDir(context), "${sanitizeFileName(title)}.docx")
        val dateStr = SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault()).format(Date())

        val pageJpegs = pages.map { bmp ->
            ByteArrayOutputStream().use { baos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                baos.toByteArray() to (bmp.width to bmp.height)
            }
        }

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            // 1. [Content_Types].xml
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            val contentTypes = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Default Extension="xml" ContentType="application/xml"/>
                    <Default Extension="jpg" ContentType="image/jpeg"/>
                    <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                </Types>
            """.trimIndent()
            zip.write(contentTypes.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            // 2. _rels/.rels
            zip.putNextEntry(ZipEntry("_rels/.rels"))
            val rootRels = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>
            """.trimIndent()
            zip.write(rootRels.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            // 3. word/_rels/document.xml.rels
            zip.putNextEntry(ZipEntry("word/_rels/document.xml.rels"))
            val docRelsBuilder = StringBuilder()
            docRelsBuilder.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            docRelsBuilder.append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            pageJpegs.indices.forEach { idx ->
                val relId = "rIdImg${idx + 1}"
                val target = "media/page_${idx + 1}.jpg"
                docRelsBuilder.append("""<Relationship Id="$relId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="$target"/>""")
            }
            docRelsBuilder.append("</Relationships>")
            zip.write(docRelsBuilder.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            // 4. word/media/page_N.jpg
            pageJpegs.forEachIndexed { idx, (bytes, _) ->
                zip.putNextEntry(ZipEntry("word/media/page_${idx + 1}.jpg"))
                zip.write(bytes)
                zip.closeEntry()
            }

            // 5. word/document.xml
            zip.putNextEntry(ZipEntry("word/document.xml"))
            val docXml = buildWordDocumentXml(title, dateStr, pageJpegs.map { it.second }, ocrText)
            zip.write(docXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        file
    }

    private fun buildWordDocumentXml(
        title: String,
        dateStr: String,
        dimensions: List<Pair<Int, Int>>,
        ocrText: String
    ): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append(
            """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" """ +
                """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" """ +
                """xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """ +
                """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """ +
                """xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">"""
        )
        sb.append("<w:body>")

        // Title paragraph
        sb.append(
            """<w:p><w:r><w:rPr><w:b/><w:sz w:val="36"/></w:rPr><w:t>${escapeXml(title)}</w:t></w:r></w:p>"""
        )
        sb.append(
            """<w:p><w:r><w:rPr><w:color w:val="64748B"/><w:sz w:val="20"/></w:rPr><w:t>${escapeXml("Diekspor oleh ScanVault • $dateStr")}</w:t></w:r></w:p>"""
        )

        // OCR Section
        if (ocrText.isNotBlank()) {
            sb.append("""<w:p><w:r><w:rPr><w:b/><w:sz w:val="26"/></w:rPr><w:t>Hasil Ekstraksi Teks (OCR)</w:t></w:r></w:p>""")
            ocrText.split("\n").forEach { line ->
                sb.append("""<w:p><w:r><w:t xml:space="preserve">${escapeXml(line)}</w:t></w:r></w:p>""")
            }
        }

        // Embedded Scanned Pages
        dimensions.forEachIndexed { idx, (wPx, hPx) ->
            val relId = "rIdImg${idx + 1}"
            val maxCx = 5_486_400L // 6 inches in EMUs
            val aspect = if (wPx > 0) hPx.toDouble() / wPx.toDouble() else 1.414
            val cx = maxCx
            val cy = (maxCx * aspect).toLong().coerceAtMost(7_500_000L)
            val docPrId = idx + 1

            sb.append("""<w:p><w:r><w:rPr><w:b/><w:sz w:val="22"/></w:rPr><w:t>Halaman Pindaian ${idx + 1}</w:t></w:r></w:p>""")
            sb.append(
                """
                <w:p>
                  <w:r>
                    <w:drawing>
                      <wp:inline distT="0" distB="0" distL="0" distR="0">
                        <wp:extent cx="$cx" cy="$cy"/>
                        <wp:docPr id="$docPrId" name="Page_$docPrId"/>
                        <a:graphic>
                          <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
                            <pic:pic>
                              <pic:nvPicPr>
                                <pic:cNvPr id="$docPrId" name="page_$docPrId.jpg"/>
                                <pic:cNvPicPr/>
                              </pic:nvPicPr>
                              <pic:blipFill>
                                <a:blip r:embed="$relId"/>
                                <a:stretch><a:fillRect/></a:stretch>
                              </pic:blipFill>
                              <pic:spPr>
                                <a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
                                <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
                              </pic:spPr>
                            </pic:pic>
                          </a:graphicData>
                        </a:graphic>
                      </wp:inline>
                    </w:drawing>
                  </w:r>
                </w:p>
                """.trimIndent()
            )
        }

        sb.append("<w:sectPr/>")
        sb.append("</w:body></w:document>")
        return sb.toString()
    }

    suspend fun copyFileToUri(context: Context, sourceFile: File, destUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openOutputStream(destUri)?.use { out: OutputStream ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: return@withContext false
                true
            } catch (_: Exception) {
                false
            }
        }

    /**
     * Writes an exported file directly into a user-authorized SAF tree URI (e.g., Google Drive / Dropbox folder).
     */
    suspend fun writeFileToTreeUri(
        context: Context,
        treeUri: Uri,
        fileName: String,
        mimeType: String,
        sourceFile: File
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val createdUri = DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                mimeType,
                fileName
            ) ?: return@withContext false
            copyFileToUri(context, sourceFile, createdUri)
        } catch (_: Exception) {
            false
        }
    }

    fun createShareIntent(
        context: Context,
        file: File,
        mimeType: String,
        targetPackage: String? = null
    ): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!targetPackage.isNullOrBlank()) {
                setPackage(targetPackage)
            }
        }
        return if (targetPackage == null || baseIntent.resolveActivity(context.packageManager) != null) {
            Intent.createChooser(baseIntent, "Ekspor ${file.name}")
        } else {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Intent.createChooser(fallback, "Ekspor ${file.name}")
        }
    }

    private fun wrapTextLines(text: String, maxCharsPerLine: Int): List<String> {
        val output = mutableListOf<String>()
        text.split("\n").forEach { paragraph ->
            if (paragraph.isBlank()) {
                output.add("")
            } else {
                var current = StringBuilder()
                paragraph.split(Regex("\\s+")).forEach { word ->
                    if (current.length + word.length + 1 > maxCharsPerLine && current.isNotEmpty()) {
                        output.add(current.toString())
                        current = StringBuilder(word)
                    } else {
                        if (current.isNotEmpty()) current.append(' ')
                        current.append(word)
                    }
                }
                if (current.isNotEmpty()) output.add(current.toString())
            }
        }
        return output
    }

    private fun escapeXml(input: String): String =
        input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
