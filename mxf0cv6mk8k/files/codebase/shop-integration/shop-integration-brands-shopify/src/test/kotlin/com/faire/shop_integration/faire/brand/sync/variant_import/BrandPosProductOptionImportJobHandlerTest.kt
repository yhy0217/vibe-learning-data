package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val POS_PRODUCT_ID = 42L

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImportJobHandlerTest {
    private val importer = mockk<BrandPosProductOptionImporter>()
    private val handler = BrandPosProductOptionImportJobHandler(importer)
    private val job = BrandPosProductOptionImportJob(
        posProductId = POS_PRODUCT_ID.toId<DbPosProduct>(),
        brandLinkToken = Token.generate<RETAILER_POS_BRAND_LINK>(),
    )

    @Test
    fun `when the import lock is unavailable, tries again in a minute`() {
        every {
            importer.importPosProductOptions(job.brandLinkToken, job.posProductId, job.targetFaireProductToken)
        } returns ImportResult.LockUnavailable("Another variant import holds the lock")

        val jobRun = handler.handleInTokenScope(job)

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertThat(jobRun.minRetryDelaySeconds).isEqualTo(60)
    }

    @Test
    fun `when the import succeeds, the job is done`() {
        every {
            importer.importPosProductOptions(job.brandLinkToken, job.posProductId, job.targetFaireProductToken)
        } returns ImportResult.Imported

        assertThat(handler.handleInTokenScope(job).state).isEqualTo(RunState.DONE)
    }
}
