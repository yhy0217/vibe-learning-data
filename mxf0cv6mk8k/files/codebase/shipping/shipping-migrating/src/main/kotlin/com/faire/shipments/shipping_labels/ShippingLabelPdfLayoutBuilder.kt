package com.faire.shipments.shipping_labels

import com.faire.api.ApiException.Companion.badRequest
import org.apache.pdfbox.io.MemoryUsageSetting
import org.apache.pdfbox.multipdf.LayerUtility
import org.apache.pdfbox.multipdf.PDFMergerUtility
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.util.Matrix
import java.awt.geom.AffineTransform
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.PI

internal object ShippingLabelPdfLayoutBuilder {
    fun layout(
        labelPdfs: List<ByteArray>,
        letter: Boolean,
        twoPerPage: Boolean,
        loadDocument: (ByteArray) -> PDDocument = { PDDocument.load(it) },
    ): ByteArray {
        if (labelPdfs.isEmpty()) {
            throw badRequest("Cannot build shipping label PDF: no label URLs supplied.")
        }
        if (!letter) {
            return if (labelPdfs.size == 1) {
                labelPdfs.single()
            } else {
                mergePdfs(labelPdfs)
            }
        }
        val sources = loadPdfDocuments(labelPdfs, loadDocument)
        try {
            return PDDocument().use { destination ->
                val pages = sources.flatMap { source ->
                    (0 until source.numberOfPages).map { pageIndex -> source to pageIndex }
                }
                if (twoPerPage) {
                    for (pair in pages.chunked(2)) {
                        val destPage = PDPage(PDRectangle.LETTER)
                        destination.addPage(destPage)
                        drawLabel(destination, destPage, pair[0], TWO_UP_UPPER_X, TWO_UP_UPPER_Y)
                        if (pair.size == 2) {
                            drawLabel(destination, destPage, pair[1], TWO_UP_LOWER_X, TWO_UP_LOWER_Y)
                        }
                    }
                } else {
                    for (page in pages) {
                        val destPage = PDPage(PDRectangle.LETTER)
                        destination.addPage(destPage)
                        drawLabel(destination, destPage, page, ONE_UP_X, ONE_UP_Y)
                    }
                }
                save(destination)
            }
        } finally {
            for (source in sources) {
                source.close()
            }
        }
    }

    private fun drawLabel(
        destination: PDDocument,
        destPage: PDPage,
        sourcePage: Pair<PDDocument, Int>,
        x: Float,
        y: Float,
    ) {
        val (source, pageIndex) = sourcePage
        val page = source.getPage(pageIndex)
        val form = LayerUtility(destination).importPageAsForm(source, pageIndex)
        val box = page.cropBox
        val swapCropBoxWidthAndHeight = shouldSwapCropBoxWidthAndHeight(page)
        val visualWidth = if (swapCropBoxWidthAndHeight) box.height else box.width
        val visualHeight = if (swapCropBoxWidthAndHeight) box.width else box.height
        val rotateForm = visualHeight > visualWidth
        val drawnWidth = if (rotateForm) visualHeight else visualWidth
        val drawnHeight = if (rotateForm) visualWidth else visualHeight
        val transform = AffineTransform()
        if (rotateForm) {
            transform.translate(x.toDouble(), (y + drawnHeight).toDouble())
            transform.rotate(CLOCKWISE_90_DEGREES_PDF_USER_SPACE_RADIANS)
        } else {
            transform.translate(x.toDouble(), y.toDouble())
        }
        PDPageContentStream(
            destination,
            destPage,
            PDPageContentStream.AppendMode.APPEND,
            true,
            true,
        ).use { contentStream ->
            contentStream.saveGraphicsState()
            contentStream.addRect(x, y, drawnWidth, drawnHeight)
            contentStream.clip()
            contentStream.transform(Matrix(transform))
            contentStream.drawForm(form)
            contentStream.restoreGraphicsState()
        }
    }

    private fun loadPdfDocuments(
        labelPdfs: List<ByteArray>,
        loadDocument: (ByteArray) -> PDDocument,
    ): List<PDDocument> {
        val sources = mutableListOf<PDDocument>()
        try {
            for (pdf in labelPdfs) {
                sources.add(loadDocument(pdf))
            }
            return sources
        } catch (e: Exception) {
            for (source in sources) {
                try {
                    source.close()
                } catch (closeException: Exception) {
                    e.addSuppressed(closeException)
                }
            }
            throw e
        }
    }

    /**
     * True when /Rotate is an odd multiple of 90° (90 or 270), so crop-box width and height
     * should be swapped to get the visual page size (landscape vs portrait).
     */
    private fun shouldSwapCropBoxWidthAndHeight(page: PDPage): Boolean =
        page.rotation % WIDTH_HEIGHT_SWAP_ON_ODD_MULTIPLE_OF_90_DEGREES != 0

    private fun mergePdfs(pdfs: List<ByteArray>): ByteArray {
        val merger = PDFMergerUtility()
        val output = ByteArrayOutputStream()
        merger.destinationStream = output
        for (pdf in pdfs) {
            merger.addSource(ByteArrayInputStream(pdf))
        }
        merger.mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly())
        return output.toByteArray()
    }

    private fun save(document: PDDocument): ByteArray =
        ByteArrayOutputStream().use { output ->
            document.save(output)
            output.toByteArray()
        }
}

private const val ONE_UP_X = 78f
private const val ONE_UP_Y = 454.5f
private const val TWO_UP_UPPER_X = 0f
private const val TWO_UP_UPPER_Y = 504f
private const val TWO_UP_LOWER_X = 0f
private const val TWO_UP_LOWER_Y = 180f
// Original 4×6 top ends on the right. PDF user space: −π/2 radians is 90° clockwise.
private const val CLOCKWISE_90_DEGREES_PDF_USER_SPACE_RADIANS = -PI / 2
// Swap crop-box width and height when /Rotate is an odd multiple of 90° (landscape vs portrait).
private const val WIDTH_HEIGHT_SWAP_ON_ODD_MULTIPLE_OF_90_DEGREES = 180
