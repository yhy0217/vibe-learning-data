package com.faire.carts.v2

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toDateTime
import com.faire.core.protos.ShippingWindow
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.measurements.Measurements
import com.faire.shipments.ProductOptionForShippingCostEstimation
import org.joda.time.DateTime

// This data class is holding all the product information needed for updating cart.
internal data class CartProductForCartUpdate(
    val token: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val name: String,
    val isOpenSizing: Boolean,
    val perStyleMinOrderQuantity: Long,
    val customizations: List<CartProductCustomization>,
    val preorderable: Boolean,
    val expectedShipWindow: ShippingWindow?,
    val custom: Boolean,
    val isDeleted: Boolean,
    val lifecycleState: Product.LifecycleState?,
    val testerPrices: List<ProductTesterPrice>,
    val merchandisingType: Product.MerchandisingType?,
)

// This data class is holding all the product information needed for building getCart response.
internal data class CartProductForCartRetrieval(
    val token: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val name: String?,
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    val isOpenSizing: Boolean,
    val perStyleMinOrderQuantity: Long?,
    val unitMultiplier: Long?,
    val minOrderQuantity: Long?,
    val allowSalesWhenOutOfStock: Boolean?,
    val nonReturnableReason: Product.NonReturnableReason?,
    val customizations: List<CartProductCustomization>,
    val bestImage: Image?,
    val testerPrices: List<ProductTesterPrice>,
    val preorderable: Boolean,
    val makerBestSeller: Boolean,
    val firstPurchasableAt: DateTime?,
    val merchandisingType: Product.MerchandisingType?,
    val madeInCountry: Country?,
    val isSalesPaused: Boolean,
    val images: List<Image> = listOf(),
)

// This data class is holding all the product option information needed for updating cart.
internal data class CartProductOptionForCartUpdate(
    val token: Token<PRODUCT_OPTION>,
    val name: String?,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val styleName: String?,
    val englishStyleName: String?,
    val orderabilityType: ProductOption.OrderabilityType?,
    val isPreorder: Boolean,
    val expectedShipWindow: ShippingWindow?,
    val isDeleted: Boolean,
    val lifecycleState: Product.LifecycleState?,
    val hasTesters: Boolean,
    val isForSale: Boolean,
    val tariffCode: String?,
    val predictedTariffCode: String?,
    val prices: List<ProductOption.Price>,
)

// This data class is holding all the product option information needed for building getCart response.
internal data class CartProductOptionForCartRetrieval(
    val token: Token<PRODUCT_OPTION>,
    val brandToken: Token<BRAND>,
    val orderabilityType: ProductOption.OrderabilityType?,
    val styleName: String?,
    val styleGroupName: String?,
    val expectedShipDate: Long?,
    val expectedShipWindowDays: Long?,
    val availableUnits: InventoryQuantity,
    val brandCode: String?,
    val isPrepack: Boolean,
    val isDeleted: Boolean,
    val bestImage: Image?,
    // Size variation order defined by brands, used to sort open sizing options in the right order
    val sizeIndex: Int?,
    val soldInPrePacks: Boolean?,
    val measurements: Measurements?,
    val caseMeasurements: Measurements?,
    val isForSale: Boolean,
    val isSalesPaused: Boolean,
) {
    fun toProductOptionForShippingCostEstimation(): ProductOptionForShippingCostEstimation {
        return ProductOptionForShippingCostEstimation(
            token = token,
            brandToken = brandToken,
            soldInPrePacks = soldInPrePacks,
            orderabilityType = orderabilityType,
            expectedShippingDate = expectedShipDate?.toDateTime(),
            expectedShipWindowDays = expectedShipWindowDays,
            measurements = measurements,
            caseMeasurements = caseMeasurements,
        )
    }
}

internal data class CartProductCollection(
    val token: Token<PREPACK>,
    val brandToken: Token<BRAND>?,
    val prepackStructure: String,
    val isActive: Boolean,
    val isSellable: Boolean,
    val allItems: List<CartProductCollectionItem>,
    val activeItems: List<CartProductCollectionItem>,
)

internal data class CartProductCollectionItem(
    val token: Token<PREPACK_ITEM>,
    val productOptionToken: Token<PRODUCT_OPTION>?,
    val quantity: Long,
)

// This data class is unification of CartProductForCartRetrieval and CartProductForCartUpdate
// This class is serialized to DB so new fields need to be nullable until backfilled
internal data class CartProduct(
    val token: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val untranslatedName: String,
    val name: String?,
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>?,
    val isOpenSizing: Boolean,
    val perStyleMinOrderQuantity: Long,
    val unitMultiplier: Long?,
    val minOrderQuantity: Long?,
    val allowSalesWhenOutOfStock: Boolean?,
    val nonReturnableReason: Product.NonReturnableReason?,
    val customizations: List<CartProductCustomization>,
    val bestImage: Image?,
    val preorderable: Boolean,
    val expectedShipWindow: ShippingWindow?,
    val custom: Boolean,
    val isDeleted: Boolean,
    val testerPrices: List<ProductTesterPrice>,
    val makerBestSeller: Boolean?, // TODO (jean): Make this non-nullable
    val firstPurchasableAt: DateTime?,
    val merchandisingType: Product.MerchandisingType?,
    val madeInCountry: Country?,
    val isSalesPaused: Boolean? = null,
    // TODO(FD-345359): backfill and make non-nullable. Once backfilled, convert isDeleted
    // usages to lifecycleState and remove isDeleted.
    val lifecycleState: Product.LifecycleState? = null,
    // TODO: backfill images onto DbFlattenedProduct CartProduct blobs and make non-nullable.
    val images: List<Image>? = null,
)

// This data class is unification of CartProductOptionForCartRetrieval and CartProductOptionForCartUpdate
internal data class CartProductOption(
    val token: Token<PRODUCT_OPTION>,
    val untranslatedName: String?,
    val name: String?,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val styleName: String?,
    val styleGroupName: String?,
    val orderabilityType: ProductOption.OrderabilityType?,
    val isPreorder: Boolean,
    val expectedShipWindow: ShippingWindow?,
    val isDeleted: Boolean,
    val hasTesters: Boolean,
    val isForSale: Boolean,
    val tariffCode: String?,
    val predictedTariffCode: String?,
    val prices: List<ProductOption.Price>,
    val brandCode: String?,
    val isPrepack: Boolean,
    val bestImage: Image?,
    val sizeIndex: Int?,
    val soldInPrePacks: Boolean? = null,
    val measurements: Measurements? = null,
    val caseMeasurements: Measurements? = null,
    val isSalesPaused: Boolean? = null,
    // TODO(FD-345359): backfill and make non-nullable. Once backfilled, convert isDeleted
    // usages to lifecycleState and remove isDeleted.
    val lifecycleState: Product.LifecycleState? = null,
)
