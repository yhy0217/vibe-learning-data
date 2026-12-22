package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccClassificationUploadService
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionRow
import com.faire.catalogs.products.tax.classification.service.SftpFileGenerator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.vendor.amtcc.AmtccSftpService
import com.faire.vendor.amtcc.AmtccUploadResult
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationUploadServiceTest {

    private val sftpFileGenerator = SftpFileGenerator()
    private val amtccSftpService = mockk<AmtccSftpService>()
    private val clock = mockk<Clock>()
    private val service = AmtccClassificationUploadService(
        sftpFileGenerator,
        amtccSftpService,
        clock,
    )

    @Test
    fun `uploadProductOptionsClassification returns Skip when no rows`() {
        val result = service.uploadProductOptionsClassification(rows = listOf(), batchId = "empty")
        assertThat(result).isInstanceOf(AmtccUploadResult.Skip::class.java)
        assertThat((result as AmtccUploadResult.Skip).skipMessage).contains("No rows")
    }

    @Test
    fun `uploadProductOptionsClassification uploads and cleans up on success`() {
        every { clock.currentInstant() } returns Instant.EPOCH
        val uploadCalls = AtomicInteger(0)
        every { amtccSftpService.uploadClassificationFile(any(), any()) } answers {
            uploadCalls.incrementAndGet()
            AmtccUploadResult.Success(remotePath = "/Faire/Faire_Inbound/test.csv")
        }
        val row = AmtccProductOptionRow(
            taxonomyTypeName = "Test",
            productToken = "p_1",
            brandToken = "b_1",
            productOptionToken = "po_1",
            productOptionName = "default",
            globalTradeItemNumber = "",
            tariffCode = "",
            sku = "SKU1",
            productName = "Product 1",
            productDescription = "Desc",
            shortDescriptionEnglish = "Short",
            attributes = listOf(),
        )
        val result = service.uploadProductOptionsClassification(rows = listOf(row), batchId = "b1")
        assertThat(result).isInstanceOf(AmtccUploadResult.Success::class.java)
        assertThat(uploadCalls.get()).isEqualTo(1)
    }
}
