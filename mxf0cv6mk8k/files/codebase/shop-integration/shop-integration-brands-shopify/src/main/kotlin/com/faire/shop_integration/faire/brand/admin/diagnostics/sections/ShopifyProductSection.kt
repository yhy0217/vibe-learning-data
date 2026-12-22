package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_PRICE_SYNC_SUPPORTED_SHOP_CURRENCIES
import com.faire.shop_integration.PosVariation
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.catalog.isPosImageEligibleForShopifyImport
import com.faire.shop_integration.shopify_sales_channel.BrandPosProductOptionValidator
import com.faire.shop_integration.shopify_sales_channel.BrandPosProductOptionValidator.ValidationError
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import com.faire.proto.currency.CurrencyUnit as FaireCurrencyUnit

internal data class ShopifyProductSnapshot(
    val id: Id<DbPosProduct>,
    val externalId: String,
    val name: String?,
    val deleted: Boolean,
    val shopifyStatus: String?,
    val posSource: PosIntegrationSource,
    val posType: RetailerPosType,
    val variationNames: Set<String>,
    val variationTypeNames: List<String>,
    val totalOptions: Int?,
    val images: List<PosImageFacts>,
    val importPreferences: List<ImportPreferenceFacts>,
    val variants: List<ShopifyVariantSnapshot>,
    val supportedShopCurrencies: Set<FaireCurrencyUnit>,
) {
    val undeletedVariants: List<ShopifyVariantSnapshot> = variants.filterNot { it.deleted }

    val allImages: List<PosImageFacts> = images + undeletedVariants.flatMap { it.images }
}

internal data class ShopifyVariantSnapshot(
    val id: Id<DbPosProductOption>,
    val externalId: String,
    val name: String?,
    val deleted: Boolean,
    val variations: List<PosVariation>,
    val prices: List<VariantPrice>,
    val legacyPriceAmount: Long?,
    val legacyPriceCurrency: String?,
    val mass: Double?,
    val massUnit: String?,
    val harmonizedSystemCode: String?,
    val lastMadeAvailableAt: DateTime,
    val images: List<PosImageFacts>,
    val validationErrors: Set<ValidationError>?,
) {
    val label: String = variations.joinToString(" / ") { it.value_.orEmpty() }.ifEmpty { name ?: externalId }

    val undeletedPrices: List<VariantPrice> = prices.filterNot { it.deleted }
}

internal data class VariantPrice(
    val priceMinor: Long,
    val currencyCode: String,
    val deleted: Boolean,
)

internal data class PosImageFacts(
    val status: DbPosImageV2.Status,
    val readyForImport: Boolean,
)

internal data class ImportPreferenceFacts(
    val importToFaire: Boolean,
    val setByUser: Boolean,
    val state: PosProductImportPreferenceState,
)

@Singleton
internal class ShopifyProductSectionLoader @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) : DiagnosticSectionLoader<ShopifyProductSnapshot> {
    override val section: DiagnosticSection<ShopifyProductSnapshot> = DiagnosticSections.SHOPIFY_PRODUCT

    override val dependsOn: Set<DiagnosticSection<*>> = setOf(DiagnosticSections.BRAND_LINKS)

    override fun load(context: DiagnosticContext): ShopifyProductSnapshot? {
        val posProductId = context.subject.posProductId ?: return null
        val shopCurrency = context[DiagnosticSections.BRAND_LINKS].activeBrandLink?.shopCurrency
        return transactor.callReplicaReadOnly { session ->
            val dbPosProduct = session.load(posProductId)
            ShopifyProductSnapshot(
                id = dbPosProduct.id,
                externalId = dbPosProduct.external_id,
                name = dbPosProduct.name,
                deleted = dbPosProduct.deleted,
                shopifyStatus = dbPosProduct.status,
                posSource = dbPosProduct.pos_link.posSource,
                posType = dbPosProduct.pos_link.posType,
                variationNames = dbPosProduct.variationNames,
                variationTypeNames = dbPosProduct.variation_orderings.map { it.name },
                totalOptions = dbPosProduct.totalOptions,
                images = dbPosProduct.imagesV2.map { toImageFacts(session, it) },
                importPreferences = dbPosProduct.posProductImportPreferences.map { dbPreference ->
                    ImportPreferenceFacts(
                        importToFaire = dbPreference.importToFaire,
                        setByUser = dbPreference.setByUser,
                        state = dbPreference.state,
                    )
                },
                variants = dbPosProduct.options.sortedBy { it.id }.map { toVariantSnapshot(session, it, shopCurrency) },
                supportedShopCurrencies = settings.get(SHOPIFY_PRICE_SYNC_SUPPORTED_SHOP_CURRENCIES),
            )
        }
    }

    private fun toVariantSnapshot(
        session: ReadSession,
        dbOption: DbPosProductOption,
        shopCurrency: CurrencyUnit?,
    ): ShopifyVariantSnapshot = ShopifyVariantSnapshot(
        id = dbOption.id,
        externalId = dbOption.external_id,
        name = dbOption.name,
        deleted = dbOption.deleted,
        variations = dbOption.variations.map { it.toPosVariation() },
        prices = dbOption.prices.map { VariantPrice(it.price_minor, it.currency_code, it.deleted) },
        legacyPriceAmount = dbOption.price_amount,
        legacyPriceCurrency = dbOption.price_currency,
        mass = dbOption.mass,
        massUnit = dbOption.mass_unit?.toString(),
        harmonizedSystemCode = dbOption.harmonized_system_code,
        lastMadeAvailableAt = dbOption.lastMadeAvailableAt(),
        images = dbOption.imagesV2.map { toImageFacts(session, it) },
        validationErrors = shopCurrency?.let { BrandPosProductOptionValidator.validate(session, dbOption, it) },
    )

    private fun toImageFacts(session: ReadSession, dbImage: DbPosImageV2): PosImageFacts = PosImageFacts(
        status = dbImage.status,
        readyForImport = dbImage.isPosImageEligibleForShopifyImport(session),
    )
}
