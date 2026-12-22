package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class ShopifySyncFieldsSnapshot(
    val variants: List<ShopifyVariantSyncFields>,
) {
    val variantsById: Map<Id<DbPosProductOption>, ShopifyVariantSyncFields> = variants.associateBy { it.posOptionId }
}

internal data class ShopifyVariantSyncFields(
    val posOptionId: Id<DbPosProductOption>,
    val label: String,
    val deleted: Boolean,
    val prices: List<ShopifyPriceFacts>,
    val upc: String?,
)

/**
 * [priceMinor] is the price the sync converts: [compareAtPriceMinor] when the pull picked it as the base, otherwise
 * [regularPriceMinor].
 */
internal data class ShopifyPriceFacts(
    val currencyCode: String,
    val priceMinor: Long,
    val regularPriceMinor: Long?,
    val compareAtPriceMinor: Long?,
    val deleted: Boolean,
) {
    val baseIsCompareAt: Boolean =
        compareAtPriceMinor != null && compareAtPriceMinor == priceMinor && compareAtPriceMinor != regularPriceMinor
}

/**
 * The Shopify prices and barcode the price and content checks read, per variant, as of the last product pull.
 */
@Singleton
internal class ShopifySyncFieldsSectionLoader @Inject constructor(
    private val transactor: Transactor,
) : DiagnosticSectionLoader<ShopifySyncFieldsSnapshot> {
    override val section: DiagnosticSection<ShopifySyncFieldsSnapshot> = DiagnosticSections.SHOPIFY_SYNC_FIELDS

    override val dependsOn: Set<DiagnosticSection<*>> = setOf(DiagnosticSections.SHOPIFY_PRODUCT)

    override fun load(context: DiagnosticContext): ShopifySyncFieldsSnapshot {
        val variants = context[DiagnosticSections.SHOPIFY_PRODUCT].variants
        return transactor.callReplicaReadOnly { session ->
            val dbOptionsById = PosProductOptionQueries.findByIds(session, variants.map { it.id }).associateBy { it.id }
            ShopifySyncFieldsSnapshot(
                variants = variants.mapNotNull { variant ->
                    val dbOption = dbOptionsById[variant.id] ?: return@mapNotNull null
                    ShopifyVariantSyncFields(
                        posOptionId = variant.id,
                        label = variant.label,
                        deleted = variant.deleted,
                        prices = dbOption.prices.map { dbPrice ->
                            ShopifyPriceFacts(
                                currencyCode = dbPrice.currency_code,
                                priceMinor = dbPrice.price_minor,
                                regularPriceMinor = dbPrice.regularPriceMinor,
                                compareAtPriceMinor = dbPrice.compareAtPriceMinor,
                                deleted = dbPrice.deleted,
                            )
                        },
                        upc = dbOption.upc,
                    )
                },
            )
        }
    }
}
