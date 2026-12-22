package com.faire.catalogs.products.tax.classification

import com.faire.catalogs.products.tax.classification.service.AmtccClassificationDownloadService
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationResultParser
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationResultPersister
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationResultValidator
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionResultRow
import com.faire.catalogs.products.tax.classification.service.ProductOptionPersistResult
import com.faire.catalogs.products.tax.classification.service.ProductOptionValidationBatchResult
import com.faire.catalogs.products.tax.classification.service.ProductOptionValidationOutcome
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amtcc.AmtccDownloadResult
import com.faire.vendor.amtcc.AmtccSftpService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationDownloadServiceTest {
    private val sftpService = mockk<AmtccSftpService>()
    private val parser = AmtccClassificationResultParser()
    private val validator = mockk<AmtccClassificationResultValidator>()
    private val persister = mockk<AmtccClassificationResultPersister>()

    private val service = AmtccClassificationDownloadService(
        sftpService = sftpService,
        parser = parser,
        validator = validator,
        persister = persister,
    )

    @Test
    fun `propagates download failure without parsing`() {
        every { sftpService.downloadClassificationFile("f.csv") } returns
            AmtccDownloadResult.Failure(errorMessage = "timeout")

        val result = service.processFile("f.csv")

        assertThat(result).isInstanceOf(AmtccDownloadResult.Failure::class.java)
    }

    @Test
    fun `propagates download skip without parsing`() {
        every { sftpService.downloadClassificationFile("f.csv") } returns
            AmtccDownloadResult.Skip("not found")

        val result = service.processFile("f.csv")

        assertThat(result).isInstanceOf(AmtccDownloadResult.Skip::class.java)
    }

    @Test
    fun `skips when downloaded file is empty`() {
        every { sftpService.downloadClassificationFile("f.csv") } returns
            AmtccDownloadResult.Success(filename = "f.csv", content = "")

        val result = service.processFile("f.csv")

        assertThat(result).isInstanceOf(AmtccDownloadResult.Skip::class.java)
    }

    @Test
    fun `skips when no rows pass validation`() {
        val csv = """
            product_option_token,recommended_avatax_code
            po_aaa,PC040100
        """.trimIndent()
        every { sftpService.downloadClassificationFile("f.csv") } returns
            AmtccDownloadResult.Success(filename = "f.csv", content = csv)
        every { validator.validateProductOptionBatch(any()) } returns
            ProductOptionValidationBatchResult(
                valid = listOf(),
                invalid = listOf(
                    ProductOptionValidationOutcome.Invalid(
                        reason = "bad",
                        rawRow = AmtccProductOptionResultRow("po_aaa", "PC040100", ""),
                    ),
                ),
            )

        val result = service.processFile("f.csv")

        assertThat(result).isInstanceOf(AmtccDownloadResult.Skip::class.java)
    }

    @Test
    fun `persists valid rows and returns Success on happy path`() {
        val csv = """
            product_option_token,recommended_avatax_code
            po_aaa,PC040100
            po_bbb,PC040200
        """.trimIndent()
        val valid = listOf(
            ProductOptionValidationOutcome.Valid(
                productOptionToken = "po_aaa".toToken<PRODUCT_OPTION>(),
                avalaraTaxCode = "PC040100",
            ),
            ProductOptionValidationOutcome.Valid(
                productOptionToken = "po_bbb".toToken<PRODUCT_OPTION>(),
                avalaraTaxCode = "PC040200",
            ),
        )
        every { sftpService.downloadClassificationFile("f.csv") } returns
            AmtccDownloadResult.Success(filename = "f.csv", content = csv)
        every { validator.validateProductOptionBatch(any()) } returns
            ProductOptionValidationBatchResult(valid = valid, invalid = listOf())
        every { persister.persistProductOptionResults(valid, "f.csv") } returns
            ProductOptionPersistResult(created = 2, updated = 0, skipped = 0)

        val result = service.processFile("f.csv")

        assertThat(result).isInstanceOf(AmtccDownloadResult.Success::class.java)
    }
}
