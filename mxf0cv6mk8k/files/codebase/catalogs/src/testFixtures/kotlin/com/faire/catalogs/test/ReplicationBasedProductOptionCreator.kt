package com.faire.catalogs.test

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.calculatedSaleState
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.nullIfBlank
import com.faire.common.toDateTime
import com.faire.core.event.ServiceEventFixture
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.ProductOptionDatabaseConstraints.DEFAULT_PRODUCT_OPTION_NAME
import com.faire.product.name
import com.faire.product.setTimeForPreorderDates
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.proto.data.Product.BrandAvailability.OUT_OF_STOCK
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.measurements.Measurements
import com.faire.proto.product.BrandProductOptionUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ReplicationBasedProductOptionCreator @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val productImageCreator: TestProductImageCreator,
) {
    fun createProductOption(
        brandToken: Token<TokenType.BRAND>,
        productToken: Token<TokenType.PRODUCT>,
        option: BrandProductOptionUpdate,
    ): ProductOptionEvent {
        val defaultShipWindowDays = if (option.orderabilityType == PREORDER) { 0 } else { null }
        val productOptionEvent = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            lifecycleState = option.lifecycleState ?: Product.LifecycleState.PUBLISHED,
            prices = option.prices,
            measurements = option.measurements ?: Measurements(),
            caseMeasurements = option.caseMeasurements,
            orderabilityType = option.orderabilityType ?: IMMEDIATE,
            expectedShipDate = option.expectedShipDate?.toDateTime()?.setTimeForPreorderDates(),
            expectedShipWindowDays = option.expectedShipWindowDays?.toInt() ?: defaultShipWindowDays,
            brandCode = option.brandCode,
            name = option.name().nullIfBlank() ?: DEFAULT_PRODUCT_OPTION_NAME,
            productVariations = option.variations.map { variation ->
                ProductOptionEvent.ProductVariation(
                    name = variation.name!!,
                    value = variation.value_!!,
                )
            },
            saleState = option.state ?: option.calculatedSaleState(),
            backorderedUntilDate = option.backorderedUntilDate?.toDateTime(),
            // This doesn't exactly match ProductManager, which compares against the product's minimum order quantity,
            // but it should be enough for tests.
            brandAvailability = if ((option.availableUnits ?: 1) > 0) IN_STOCK else OUT_OF_STOCK,
            globalTradeItemNumber = option.gtin?.let { GlobalTradeItemNumber.createOrThrow(it) },
            tariffCode = option.tariffCode,
            hasTesters = option.hasTesters ?: false,
            idempotenceToken = option.idempotenceToken,
            stopSellingAt = option.stopSellingAt?.toDateTime()?.setTimeForPreorderDates(),
        )

        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionEvent.token,
            onHandQuantity = if (option.availableUnits != null) {
                InventoryQuantity.Quantity(option.availableUnits!!)
            } else {
                InventoryQuantity.Untracked
            },
        )

        return serviceEventFixture.updateProductOption(productOptionEvent.token) { event ->
            event.copy(
                images = productImageCreator.createImagesForProductOption(
                    brandToken,
                    event.token,
                    option.images,
                ),
            )
        }
    }
}
