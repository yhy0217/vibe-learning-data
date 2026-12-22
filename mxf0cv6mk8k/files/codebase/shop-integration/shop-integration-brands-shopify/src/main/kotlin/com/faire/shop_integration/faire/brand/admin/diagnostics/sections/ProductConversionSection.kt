package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductPriceSettings
import com.faire.proto.data.ProductVariationMap
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.settings.Settings
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter
import com.faire.shop_integration.converters.ShopifyToFaireProductConverter.ConversionResult
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImagePushResult
import com.faire.shop_integration.faire.brand.catalog.sync.DuplicateVariationValuesDetector
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DRY_RUN_IDEMPOTENCE_PREFIX = "admin_diagnostics"

internal data class ProductConversionSnapshot(
    val dryRun: DryRun,
    val variationTypeCount: Int?,
    val duplicatedVariation: DuplicatedVariation?,
    val variationMapError: String?,
    val retailToWholesaleRatio: RetailToWholesaleRatio?,
)

internal sealed interface DryRun {
    val description: String

    data class Converted(val variants: List<ConvertedVariant>) : DryRun {
        override val description: String = "converted ${variants.size} variants"
    }

    data class Skipped(val message: String) : DryRun {
        override val description: String = "skipped ($message)"
    }

    data class Failed(val message: String) : DryRun {
        override val description: String = "failed ($message)"
    }

    data class NotRun(val reason: String) : DryRun {
        override val description: String = "not run ($reason)"
    }
}

internal data class ConvertedVariant(
    val posOptionId: Id<DbPosProductOption>,
    val externalId: String,
    val option: CreateInternalProductOption,
)

internal data class DuplicatedVariation(
    val name: String,
    val values: List<String>,
)

internal data class RetailToWholesaleRatio(
    val min: Double,
    val max: Double,
)

@Singleton
internal class ProductConversionSectionLoader @Inject constructor(
    private val transactor: Transactor,
    private val converter: ShopifyToFaireProductConverter,
    private val settings: Settings,
) : DiagnosticSectionLoader<ProductConversionSnapshot> {
    override val section: DiagnosticSection<ProductConversionSnapshot> = DiagnosticSections.PRODUCT_CONVERSION

    override val dependsOn: Set<DiagnosticSection<*>> =
        setOf(DiagnosticSections.BRAND_LINKS, DiagnosticSections.SHOPIFY_PRODUCT)

    override fun load(context: DiagnosticContext): ProductConversionSnapshot {
        val activeBrandLink = context[DiagnosticSections.BRAND_LINKS].activeBrandLink
        val product = context[DiagnosticSections.SHOPIFY_PRODUCT]

        return transactor.callReplicaReadOnly { session ->
            val dbPosProduct = session.load(product.id)
            val variationMapResult = computeVariationMap(session, dbPosProduct, product)
            val variationMap = variationMapResult.getOrNull()
            ProductConversionSnapshot(
                dryRun = activeBrandLink?.let { dryRun(session, dbPosProduct, product, it) }
                    ?: DryRun.NotRun("Needs exactly one active brand link"),
                variationTypeCount = variationMap?.entries?.size,
                duplicatedVariation = DuplicateVariationValuesDetector.findDuplicatedVariationEntry(variationMap)
                    ?.let { entry ->
                        DuplicatedVariation(
                            name = entry.name.orEmpty(),
                            values = entry.values.ifEmpty { entry.entryValues.mapNotNull { it.value_ } },
                        )
                    },
                variationMapError = variationMapResult.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" },
                retailToWholesaleRatio = activeBrandLink?.let { brandLink ->
                    RetailToWholesaleRatio(
                        min = settings.get(brandLink.faireBrandToken, ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO),
                        max = settings.get(brandLink.faireBrandToken, ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO),
                    )
                },
            )
        }
    }

    private fun computeVariationMap(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        product: ShopifyProductSnapshot,
    ): Result<ProductVariationMap?> {
        if (product.undeletedVariants.isEmpty()) {
            return Result.success(null)
        }
        return try {
            Result.success(
                converter.computeVariationMapAndNames(
                    session = session,
                    variationOrderings = dbPosProduct.variation_orderings,
                    options = dbPosProduct.undeletedOptions,
                ).variationMap,
            )
        } catch (e: NoSuchElementException) {
            Result.failure(e)
        }
    }

    private fun dryRun(
        session: ReadSession,
        dbPosProduct: DbPosProduct,
        product: ShopifyProductSnapshot,
        activeBrandLink: BrandLinkFacts,
    ): DryRun {
        val undeletedVariantsByIdempotenceToken = product.undeletedVariants
            .associateBy { "${DRY_RUN_IDEMPOTENCE_PREFIX}_${it.externalId}" }
        return try {
            val dbBrandLink = session.load(activeBrandLink.id)
            val result = converter.toFaireCreateInternalProduct(
                session = session,
                dbPosProduct = dbPosProduct,
                dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                productCreationLifecycleState = activeBrandLink.importProductsToFaireAs
                    ?: ProductCreationLifecycleState.DRAFT,
                idempotencePrefix = DRY_RUN_IDEMPOTENCE_PREFIX,
                imagePushResult = ImagePushResult(imageExternalIdToToken = mapOf()),
                dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                caseSize = dbBrandLink.defaultCaseSize.toLong(),
                minOrderQuantity = dbBrandLink.defaultMinOrderQuantity.toLong(),
            )
            when (result) {
                is ConversionResult.Success -> DryRun.Converted(
                    result.product.options.mapNotNull { option ->
                        undeletedVariantsByIdempotenceToken[option.idempotenceToken]
                            ?.let { ConvertedVariant(it.id, it.externalId, option) }
                    },
                )
                is ConversionResult.Skip -> DryRun.Skipped(result.message)
                is ConversionResult.Failure -> DryRun.Failed(result.message)
            }
        } catch (e: Exception) {
            DryRun.NotRun("Conversion threw ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
