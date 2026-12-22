package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class StoredValidationSnapshot(
    val flags: StoredValidationFlags?,
    val maxSupportedVariants: Int,
)

internal data class StoredValidationFlags(
    val imageMissing: Boolean,
    val pricesMissing: Boolean,
    val nonPositivePrices: Boolean,
    val pricesMismatchBrandCurrency: Boolean,
    val moreThanThreeVariationTypes: Boolean,
    val moreThanMaxSupportedVariants: Boolean,
) {
    val errors: List<String> = listOfNotNull(
        "image missing".takeIf { imageMissing },
        "prices missing".takeIf { pricesMissing },
        "non-positive prices".takeIf { nonPositivePrices },
        "prices not in brand currency".takeIf { pricesMismatchBrandCurrency },
        "more than three variation types".takeIf { moreThanThreeVariationTypes },
        "too many variants".takeIf { moreThanMaxSupportedVariants },
    )
}

@Singleton
internal class StoredValidationSectionLoader @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) : DiagnosticSectionLoader<StoredValidationSnapshot> {
    override val section: DiagnosticSection<StoredValidationSnapshot> = DiagnosticSections.STORED_VALIDATION

    override val dependsOn: Set<DiagnosticSection<*>> = setOf()

    override fun load(context: DiagnosticContext): StoredValidationSnapshot? {
        val posProductId = context.subject.posProductId ?: return null
        val flags = transactor.callReplicaReadOnly { session ->
            ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)?.let { stored ->
                StoredValidationFlags(
                    imageMissing = stored.productImageMissing,
                    pricesMissing = stored.productOptionPricesMissing,
                    nonPositivePrices = stored.productOptionsHaveNonPositivePrices,
                    pricesMismatchBrandCurrency = stored.productOptionPricesMismatchBrandCurrency,
                    moreThanThreeVariationTypes = stored.productHasMoreThanThreeVariants,
                    moreThanMaxSupportedVariants = stored.productHasMoreThanMaxSupportedOptions,
                )
            }
        }
        return StoredValidationSnapshot(
            flags = flags,
            maxSupportedVariants = settings.get(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS),
        )
    }
}
