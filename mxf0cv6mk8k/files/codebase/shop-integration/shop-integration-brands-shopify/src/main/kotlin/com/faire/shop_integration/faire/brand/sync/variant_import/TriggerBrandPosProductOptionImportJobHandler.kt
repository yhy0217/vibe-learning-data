package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.jobqueue.DebouncerJobHandler
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.Duration

private val DEBOUNCE_PERIOD: Duration = Duration.standardSeconds(15)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class TriggerBrandPosProductOptionImportJobHandler @Inject constructor() :
    DebouncerJobHandler<
        TriggerBrandPosProductOptionImportJob,
        BrandPosProductOptionImportJob,
        TriggerBrandPosProductOptionImportJobHandler.DedupeKey,
        >() {

    data class DedupeKey(
        val brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>,
        val posProductId: Id<DbPosProduct>,
    )

    override fun getDebouncePeriod(): Duration = DEBOUNCE_PERIOD

    override fun getKeys(job: TriggerBrandPosProductOptionImportJob): Set<DedupeKey> =
        setOf(DedupeKey(brandLinkToken = job.brandLinkToken, posProductId = job.posProductId))

    override fun getId(key: DedupeKey): String =
        "${key.brandLinkToken.id}:${key.posProductId}"

    override fun createDebouncedJobs(
        keys: Set<DedupeKey>,
        initialJob: TriggerBrandPosProductOptionImportJob,
    ): List<BrandPosProductOptionImportJob> =
        keys.map { key ->
            BrandPosProductOptionImportJob(
                posProductId = key.posProductId,
                brandLinkToken = key.brandLinkToken,
            )
        }
}
