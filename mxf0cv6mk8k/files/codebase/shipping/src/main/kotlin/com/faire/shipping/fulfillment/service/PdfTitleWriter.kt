package com.faire.shipping.fulfillment.service

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import org.apache.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.IOException

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

internal object PdfTitleWriter {
    fun withTitle(pdfBytes: ByteArray, title: String): ByteArray = try {
        PDDocument.load(pdfBytes).use { document ->
            document.documentInformation.title = title
            val output = ByteArrayOutputStream()
            document.save(output)
            output.toByteArray()
        }
    } catch (e: IOException) {
        logger.warn(e, "Couldn't set the title of a PDF, returning it unchanged", mapOf("title" to title))
        pdfBytes
    }
}
