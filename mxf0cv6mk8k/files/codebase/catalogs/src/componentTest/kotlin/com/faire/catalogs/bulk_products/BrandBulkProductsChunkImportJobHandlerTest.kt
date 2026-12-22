package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private object BrandBulkProductsChunkImportJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsChunkImportJobHandlerTest {
    @MiskTestModule
    private val module = BrandBulkProductsChunkImportJobHandlerTestModule

    @Inject
    private lateinit var transactor: Transactor

    private val handler by lazy {
        BrandBulkProductsChunkImportJobHandler(
            transactor = transactor,
            productSheetExtractor = mockk(relaxed = true),
            importRunLogFactory = mockk(relaxed = true),
            bulkProductImportStateTransitioner = mockk(relaxed = true),
            stringTranslator = mockk(relaxed = true),
            sheetLoggerFactory = mockk(relaxed = true),
            productSheetStore = mockk(relaxed = true),
            bulkUploaderLocalizedStrings = mockk(relaxed = true),
            validatedSheetChunker = mockk(relaxed = true),
        )
    }

    @Test
    fun `handle aborts when no import run exists for the batch operation`() {
        val batchOperationToken = Token.generate<BATCH_OPERATION>()
        val job = BrandBulkProductsChunkImportJob(
            batchOperationToken = batchOperationToken,
            localeKey = LocaleKey.ENGLISH,
            brandToken = Token.generate<BRAND>(),
            productCreationSource = null,
        )

        val result = handler.handle(job)

        assertThat(result).isEqualTo(
            JobRun.abort("Could not find DbCatalogsBulkProductImportRun for DbBatchOperation[$batchOperationToken]"),
        )
    }
}
