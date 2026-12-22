package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.product.GlobalTradeItemNumber
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationType
import com.faire.proto.measurements.Measurements
import org.joda.time.DateTime
import java.util.Objects

/**
 * Represents the creation or update of a Product Option.
 */
@EventStreamName("product-options")
data class ProductOptionEvent(
    override val token: Token<PRODUCT_OPTION>,
    override val version: Long,
    val lifecycleState: LifecycleState,
    val state: State,
    val productToken: Token<PRODUCT>,
    val brandCode: String?,
    val globalTradeItemNumber: GlobalTradeItemNumber?,
    @Deprecated("Use the prices list. This will be deleted.")
    val wholesalePriceCents: Long? = null,
    @Deprecated("Use the prices list. This will be deleted.")
    val retailPriceCents: Long? = null,
    val prices: List<ProductOption.Price>,
    val orderabilityType: ProductOption.OrderabilityType? = null,
    val expectedShipDate: DateTime? = null,
    val expectedShipWindowDays: Int? = null,
    val bestImage: Image? = null,
    val variationFieldsByLocale: Map<LocaleKey, VariationFields> = mapOf(),
    val hasTesters: Boolean? = null,
    val soldInPrePacks: Boolean? = null,
    val extraDataForCatalogSync: ExtraDataForCatalogSync? = null,
    val name: String,
    val brandToken: Token<BRAND>,
    val tariffCode: String? = null,
    val predictedTariffCode: String? = null,
    /**
     * For product options with size variations, this index comes from the brand-defined variation orderr
     * and can be used to sort product options
     * (e.g. if you need to display open sizing options of the same style from small to large)
     * For product options without size variations, it will be null
     */
    val sizeIndex: Int? = null,
    val images: List<Image> = listOf(),
    val productVariations: List<ProductVariation> = listOf(),
    val deletedPrices: List<ProductOption.Price> = listOf(),
    val brandAvailability: Product.BrandAvailability = Product.BrandAvailability.IN_STOCK,
    val caseMeasurements: Measurements? = null,
    val physicalMeasurements: Measurements? = null,
) : VersionedEntityEvent, ExposedEntityEvent<PRODUCT_OPTION>, CatalogsEvent {
    override fun shardingKey(): String = token.id

    // These fields are intended only for syncing the new catalogs service. If you are not the catalogs service and need
    // to reference one of these, please promote it to the top-level ProductOptionEvent.
    data class ExtraDataForCatalogSync(
        val idempotenceToken: String? = null,
        // todo(felipe.oliveira): remove this field after the PR that stops reading it is deployed across all services.
        val physicalMeasurements: Measurements,
        val caseMeasurements: Measurements? = null,
        val createdAt: DateTime,
        @Deprecated("brandAvailability is deprecated")
        val brandAvailability: Product.BrandAvailability,
        val backorderedUntilDate: DateTime? = null,
        val testerPriceCents: Long? = null,
        val stopSellingAt: DateTime? = null,
    )

    /**
     * Represents a product variation.
     * For example if a product comes in different colors (e.g. red, blue) and sizes (e.g. small, medium, large),
     * each combination of color and size would be a product option and each product option's variations would be the
     * size and color values it consists of.
     */
    data class ProductVariation(
        val name: String,
        val value: String,
        /**
         * Resolved by catalogs from the variation map entry. Consumers cannot derive this themselves without
         * replicating the map.
         */
        val type: ProductVariationType? = null,
        val nameLocalizableStringId: LocalizableStringIdentifier? = null,
        val valueLocalizableStringId: LocalizableStringIdentifier? = null,
    ) {
        /**
         * Equality covers only [name] and [value], which together identify a variation within a product option.
         * Keep it that way — `ProductVariationEqualityTest` pins the contract.
         *
         * Consumers rebuild this class from the two fields they store and use the result as the identity key when
         * reconciling their own variation rows. Including the catalogs-resolved fields makes every key comparison
         * fail, so each event deletes and recreates every variation instead of matching the existing rows.
         *
         * This is the long-term shape rather than a migration step. [type] and the localizable string ids are
         * resolved by catalogs from the variation map entry, and consumers that replicate variations on the option
         * without the variation map tables have the event as their only source for them. Those consumers will keep
         * receiving values they cannot reproduce locally, so identity stays on the two fields every consumer holds.
         *
         * The narrowing applies to [equals] and [hashCode] alone. `copy`, destructuring, and `toString` still cover
         * all five fields, which is deliberate: the resolved fields are carried, just excluded from identity.
         */
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            val otherVariation = other as? ProductVariation ?: return false
            return name == otherVariation.name && value == otherVariation.value
        }

        override fun hashCode(): Int = Objects.hash(name, value)
    }
}

data class VariationFields(
    val styleName: String,
    val styleGroupName: String,
)
