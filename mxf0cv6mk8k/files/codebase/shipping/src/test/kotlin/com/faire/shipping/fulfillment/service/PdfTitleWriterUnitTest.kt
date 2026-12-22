package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

private const val ORIGINAL_TITLE = "10290_BoxLabel.pdf"
private const val NEW_TITLE = "10290_ReceivingLabel.pdf"
private const val PAGE_COUNT = 2

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class PdfTitleWriterUnitTest {
    @Test
    fun `replaces the title and keeps the pages`() {
        val pdfBytes = PdfTitleWriter.withTitle(pdf(title = ORIGINAL_TITLE, pageCount = PAGE_COUNT), NEW_TITLE)

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.documentInformation.title).isEqualTo(NEW_TITLE)
            assertThat(document.numberOfPages).isEqualTo(PAGE_COUNT)
        }
    }

    @Test
    fun `returns bytes that are not a pdf unchanged`() {
        val notPdfBytes = "not a pdf".toByteArray()

        assertThat(PdfTitleWriter.withTitle(notPdfBytes, NEW_TITLE)).isEqualTo(notPdfBytes)
    }

    private fun pdf(title: String, pageCount: Int): ByteArray = PDDocument().use { document ->
        repeat(pageCount) { document.addPage(PDPage()) }
        document.documentInformation.title = title
        val output = ByteArrayOutputStream()
        document.save(output)
        output.toByteArray()
    }
}
