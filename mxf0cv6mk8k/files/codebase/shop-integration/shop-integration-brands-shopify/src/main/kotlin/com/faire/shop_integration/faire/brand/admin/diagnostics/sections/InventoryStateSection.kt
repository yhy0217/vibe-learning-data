package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class InventoryStateSnapshot(
    val options: List<InventoryOptionFacts>,
)

internal data class InventoryOptionFacts(
    val label: String,
    val trackInventory: Boolean?,
    val faireProductUnitMultiplier: Long?,
    val caseSize: Long,
)

/**
 * The inventory inputs of each matched Shopify variant: whether Shopify tracks it, and the unit multiplier of the
 * Faire product it is matched to. [InventoryOptionFacts.caseSize] is what [ShopifyProductCaseSizeResolver] resolves
 * for it: the inventory multiplier outside the legacy case-pack branch, and the price sync's case-size divisor.
 */
@Singleton
internal class InventoryStateSectionLoader @Inject constructor(
    private val transactor: Transactor,
    private val caseSizeResolver: ShopifyProductCaseSizeResolver,
) : DiagnosticSectionLoader<InventoryStateSnapshot> {
    override val section: DiagnosticSection<InventoryStateSnapshot> = DiagnosticSections.INVENTORY_STATE

    override val dependsOn: Set<DiagnosticSection<*>> = setOf(
        DiagnosticSections.SHOPIFY_PRODUCT,
        DiagnosticSections.PRODUCT_MATCHES,
        DiagnosticSections.SYNC_SETTINGS,
    )

    override fun load(context: DiagnosticContext): InventoryStateSnapshot {
        val matchedByPosOptionId = context[DiagnosticSections.PRODUCT_MATCHES].matchedFaireOptionsByPosOptionId
        val matchedVariants = context[DiagnosticSections.SHOPIFY_PRODUCT].undeletedVariants
            .filter { it.id in matchedByPosOptionId }
        val settings = context[DiagnosticSections.SYNC_SETTINGS]
        return transactor.callReplicaReadOnly { session ->
            val unitMultipliersByProductToken = FaireBrandProductQueries
                .findByTokens(session, matchedByPosOptionId.values.map { it.productToken }.distinct())
                .associate { it.token to it.unitMultiplier }
            val trackInventoryById = PosProductOptionQueries.findByIds(session, matchedVariants.map { it.id })
                .associate { it.id to it.track_inventory }
            InventoryStateSnapshot(
                options = matchedVariants.map { variant ->
                    val faireOption = matchedByPosOptionId.getValue(variant.id)
                    val unitMultiplier = unitMultipliersByProductToken[faireOption.productToken]
                    InventoryOptionFacts(
                        label = variant.label,
                        trackInventory = trackInventoryById[variant.id],
                        faireProductUnitMultiplier = unitMultiplier,
                        caseSize = caseSizeResolver.resolve(
                            shopifySellingMethod = settings.shopifySellingMethod,
                            faireProductUnitMultiplier = unitMultiplier,
                            defaultCaseSize = settings.defaultCaseSize.toLong(),
                        ),
                    )
                },
            )
        }
    }
}
