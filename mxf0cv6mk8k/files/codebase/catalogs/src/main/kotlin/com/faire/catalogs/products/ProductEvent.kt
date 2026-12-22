package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import org.joda.time.DateTime

/**
 * Represents the creation or update of a Product.
 */
@EventStreamName("products")
data class ProductEvent(
    override val token: Token<PRODUCT>,
    override val version: Long,
    val lifecycleState: Product.LifecycleState,
    val state: Product.State,
    val createdAt: DateTime,
    val brandToken: Token<BRAND>,
    val preorderable: Boolean,
    val bestImage: Image?,
    val score: Long,
    val makerBestSeller: Boolean,
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    val name: String,
    val description: String?,
    val machineTranslatedEnglishName: String?,
    val machineTranslatedEnglishDescription: String?,
    val madeInCountry: Country?,
    val hasActiveCustomizations: Boolean,
    val firstPurchasableAt: DateTime?,
    val backorderedUntilDate: DateTime?,
    val expectedShipDate: DateTime?,
    val expectedShipWindowDays: Int?,
    val minOrderQuantity: Long,
    val perStyleMinOrderQuantity: Long,
    val unitMultiplier: Long,
    val allowSalesWhenOutOfStock: Boolean,
    val customizations: List<Customization>,
    val testerPrices: List<TesterPrice>,
    val nonReturnableReason: Product.NonReturnableReason?,
    val custom: Boolean,
    val extraDataForCatalogSync: ExtraDataForCatalogSync? = null,
    val merchandisingType: Product.MerchandisingType,
    val images: List<Image> = listOf(),
    val options: List<ProductOptionEvent> = listOf(),
    val nameLocalizableStringId: LocalizableStringIdentifier? = null,
    val descriptionLocalizableStringId: LocalizableStringIdentifier? = null,
) : VersionedEntityEvent, ExposedEntityEvent<PRODUCT>, CatalogsEvent {
    override fun shardingKey(): String = token.id

    data class Customization(
        val token: Token<PRODUCT_CUSTOMIZATION>,
        val type: CustomizationType,
        val required: Boolean,
        val minOrderQuantity: Long,
        val additionalCharges: List<ProductCustomizationAdditionalCharge>,
        val active: Boolean,
        val allowedValueTokens: List<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>>? = null,
        val retailerInputMaxChars: Long? = null,
        val orderIndex: Int? = null,
        val contentHash: String? = null,
    )

    data class TesterPrice(
        val version: Long,
        val country: Country?,
        val countryGroup: CountryGroup?,
        val testerPrice: FaireMoney,
    )

    /**
     * These are fields that many services do not need but catalogs needs to migrate data over.
     */
    data class ExtraDataForCatalogSync(
        val idempotenceToken: String? = null,
        val shortDescription: String? = null,

        @Deprecated("Use testerPrices")
        val testerPriceCents: Long? = null,
        val ignoredNonReturnableReason: Product.NonReturnableReason? = null,
        val nonResellableReason: Product.NonResellableReason? = null,

        val keepActivePastOrderByDate: Boolean? = null,
        val orderByDate: DateTime? = null,

        val deletedTesterPrices: List<TesterPrice> = listOf(),

        @Deprecated("Use the images on the top-level ProductEvent. This will be deleted.")
        val images: List<Image> = listOf(),
        val brandAvailability: Product.BrandAvailability? = null,
        val shortDescriptionLocalizableStringId: LocalizableStringIdentifier? = null,
    )

    data class OrderabilityCounts(
        val version: Long,
        val preorderableOptionsCount: Long,
        val immediatelyOrderableOptionsCount: Long,
    )
}
