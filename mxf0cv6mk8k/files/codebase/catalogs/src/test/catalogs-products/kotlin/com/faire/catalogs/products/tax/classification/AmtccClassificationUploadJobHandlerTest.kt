package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccClassificationUploadJob
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationUploadService
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionRow
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionRowBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amtcc.AmtccUploadResult
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationUploadJobHandlerTest {

    private val rowBuilder = mockk<AmtccProductOptionRowBuilder>()
    private val uploadService = mockk<AmtccClassificationUploadService>()

    private val handler = AmtccClassificationUploadJobHandler(
        rowBuilder = rowBuilder,
        uploadService = uploadService,
    )

    @Test
    fun `handle returns done on successful upload`() {
        val token = Token.generate<PRODUCT_OPTION>()
        val row = AmtccProductOptionRow(
            taxonomyTypeName = "T",
            productToken = "p",
            brandToken = "b",
            productOptionToken = token.id,
            productOptionName = "O",
            globalTradeItemNumber = "",
            tariffCode = "",
            sku = "",
            productName = "N",
            productDescription = "",
            shortDescriptionEnglish = "",
            attributes = listOf(),
        )
        val job = AmtccClassificationUploadJob(
            productOptionTokens = listOf(token),
            batchId = "batch-xyz",
        )

        every { rowBuilder.buildProductOptionRows(listOf(token)) } returns listOf(row)

        var uploadedRows: List<AmtccProductOptionRow>? = null
        var uploadedBatchId: String? = null
        every {
            uploadService.uploadProductOptionsClassification(any(), any())
        } answers {
            uploadedRows = firstArg()
            uploadedBatchId = secondArg()
            AmtccUploadResult.Success(remotePath = "/remote/path.csv")
        }

        val run = handler.handle(job)

        assertThat(run).isEqualTo(JobRun.done())
        assertThat(uploadedRows).containsExactly(row)
        assertThat(uploadedBatchId).isEqualTo("batch-xyz")
    }

    @Test
    fun `handle returns skip when upload skips`() {
        val token = Token.generate<PRODUCT_OPTION>()
        val job = AmtccClassificationUploadJob(listOf(token), "b1")
        every { rowBuilder.buildProductOptionRows(any()) } returns listOf()
        every { uploadService.uploadProductOptionsClassification(any(), any()) } returns
            AmtccUploadResult.Skip("No rows to upload")

        val run = handler.handle(job)

        assertThat(run).isEqualTo(JobRun.skip(message = "No rows to upload"))
    }

    @Test
    fun `handle returns retry on upload failure`() {
        val token = Token.generate<PRODUCT_OPTION>()
        val job = AmtccClassificationUploadJob(listOf(token), "b1")
        every { rowBuilder.buildProductOptionRows(any()) } returns listOf()
        every { uploadService.uploadProductOptionsClassification(any(), any()) } returns
            AmtccUploadResult.Failure(errorMessage = "SFTP connection refused")

        val run = handler.handle(job)

        assertThat(run.failed).isTrue()
        assertThat(run.retry).isTrue()
        assertThat(run.message).isEqualTo("SFTP connection refused")
    }
}
