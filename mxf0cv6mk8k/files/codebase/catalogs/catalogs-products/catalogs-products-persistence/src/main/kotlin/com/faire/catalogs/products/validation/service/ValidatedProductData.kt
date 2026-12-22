package com.faire.catalogs.products.validation.service

import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.TranslationOverride
import com.faire.proto.product.BrandProductUpdate

data class ValidatedProductData(
    val brandToken: String?,
    val name: String?,
    val shortDescription: String?,
    val description: String?,
    val unitMultiplier: Long?,
    val makerBestSeller: Boolean?,
    val makerRelativePosition: Long?,
    val backorderedUntilDate: Long?,
    val idempotenceToken: String?,
    val madeInCountry: String?,
    val minOrderQuantity: Long?,
    val perStyleMinOrderQuantity: Long?,
    val variationMap: ProductVariationMap?,
    val preorderable: Boolean?,
    val expectedShipDate: Long?,
    val expectedShipWindowDays: Long?,
    val orderByDate: Long?,
    val keepActivePastOrderByDate: Boolean?,
    val saleState: Product.State?,
    val lifecycleState: Product.LifecycleState?,
    val allowSalesWhenOutOfStock: Boolean?,
    val taxonomyType: TaxonomyType?,
    val createdWith: Product.CreatedWith?,
    val testerPrices: List<ProductTesterPrice>,
    val validatedOptions: List<ValidatedProductOptionData>,
    val images: List<Image>,
    val customizations: List<ProductCustomization>,
    val customizationsV2: ProductCustomizationsV2?,
    val productInformation: List<ProductInformation>,
    val attributeValues: List<ProductTaxonomyAttributeValues>,
    val translationOverrides: List<TranslationOverride>,
    val merchandisingType: Product.MerchandisingType?,
) {
    class Builder(private val brandToken: String?) {
        private var name: String? = null
        private var shortDescription: String? = null
        private var description: String? = null
        private var unitMultiplier: Long? = null
        private var makerBestSeller: Boolean? = null
        private var makerRelativePosition: Long? = null
        private var backorderedUntilDate: Long? = null
        private var idempotenceToken: String? = null
        private var madeInCountry: String? = null
        private var minOrderQuantity: Long? = null
        private var perStyleMinOrderQuantity: Long? = null
        private var variationMap: ProductVariationMap? = null
        private var preorderable: Boolean? = null
        private var expectedShipDate: Long? = null
        private var expectedShipWindowDays: Long? = null
        private var orderByDate: Long? = null
        private var keepActivePastOrderByDate: Boolean? = null
        private var saleState: Product.State? = null
        private var lifecycleState: Product.LifecycleState? = null
        private var allowSalesWhenOutOfStock: Boolean? = null
        private var taxonomyType: TaxonomyType? = null
        private var createdWith: Product.CreatedWith? = null
        private var testerPrices: List<ProductTesterPrice>? = null
        private var validatedOptions: List<ValidatedProductOptionData>? = null
        private var images: List<Image>? = null
        private var customizations: List<ProductCustomization>? = null
        private var customizationsV2: ProductCustomizationsV2? = null
        private var productInformation: List<ProductInformation>? = null
        private var attributeValues: List<ProductTaxonomyAttributeValues>? = null
        private var translationOverrides: List<TranslationOverride>? = null
        private var merchandisingType: Product.MerchandisingType? = null

        fun name(name: String?): Builder {
            this.name = name
            return this
        }

        fun shortDescription(shortDescription: String?): Builder {
            this.shortDescription = shortDescription
            return this
        }

        fun description(description: String?): Builder {
            this.description = description
            return this
        }

        fun unitMultiplier(unitMultiplier: Long?): Builder {
            this.unitMultiplier = unitMultiplier
            return this
        }

        fun makerBestSeller(makerBestSeller: Boolean?): Builder {
            this.makerBestSeller = makerBestSeller
            return this
        }

        fun makerRelativePosition(makerRelativePosition: Long?): Builder {
            this.makerRelativePosition = makerRelativePosition
            return this
        }

        fun backorderedUntilDate(backorderedUntilDate: Long?): Builder {
            this.backorderedUntilDate = backorderedUntilDate
            return this
        }

        fun idempotenceToken(idempotenceToken: String?): Builder {
            this.idempotenceToken = idempotenceToken
            return this
        }

        fun madeInCountry(madeInCountry: String?): Builder {
            this.madeInCountry = madeInCountry
            return this
        }

        fun minOrderQuantity(minOrderQuantity: Long?): Builder {
            this.minOrderQuantity = minOrderQuantity
            return this
        }

        fun perStyleMinOrderQuantity(perStyleMinOrderQuantity: Long?): Builder {
            this.perStyleMinOrderQuantity = perStyleMinOrderQuantity
            return this
        }

        fun variationMap(variationMap: ProductVariationMap?): Builder {
            this.variationMap = variationMap
            return this
        }

        fun preorderable(preorderable: Boolean?): Builder {
            this.preorderable = preorderable
            return this
        }

        fun expectedShipDate(expectedShipDate: Long?): Builder {
            this.expectedShipDate = expectedShipDate
            return this
        }

        fun expectedShipWindowDays(expectedShipWindowDays: Long?): Builder {
            this.expectedShipWindowDays = expectedShipWindowDays
            return this
        }

        fun orderByDate(orderByDate: Long?): Builder {
            this.orderByDate = orderByDate
            return this
        }

        fun keepActivePastOrderByDate(keepActivePastOrderByDate: Boolean?): Builder {
            this.keepActivePastOrderByDate = keepActivePastOrderByDate
            return this
        }

        fun saleState(saleState: Product.State?): Builder {
            this.saleState = saleState
            return this
        }

        fun lifecycleState(lifecycleState: Product.LifecycleState?): Builder {
            this.lifecycleState = lifecycleState
            return this
        }

        fun allowSalesWhenOutOfStock(allowSalesWhenOutOfStock: Boolean?): Builder {
            this.allowSalesWhenOutOfStock = allowSalesWhenOutOfStock
            return this
        }

        fun taxonomyType(taxonomyType: TaxonomyType?): Builder {
            this.taxonomyType = taxonomyType
            return this
        }

        fun createdWith(createdWith: Product.CreatedWith?): Builder {
            this.createdWith = createdWith
            return this
        }

        fun testerPrices(testerPrices: List<ProductTesterPrice>): Builder {
            this.testerPrices = testerPrices
            return this
        }

        fun validatedOptions(validatedOptions: List<ValidatedProductOptionData>): Builder {
            this.validatedOptions = validatedOptions
            return this
        }

        fun images(images: List<Image>): Builder {
            this.images = images
            return this
        }

        fun customizations(customizations: List<ProductCustomization>): Builder {
            this.customizations = customizations
            return this
        }

        fun customizationsV2(customizationsV2: ProductCustomizationsV2?): Builder {
            this.customizationsV2 = customizationsV2
            return this
        }

        fun productInformation(productInformation: List<ProductInformation>): Builder {
            this.productInformation = productInformation
            return this
        }

        fun attributeValues(attributeValues: List<ProductTaxonomyAttributeValues>): Builder {
            this.attributeValues = attributeValues
            return this
        }

        fun translationOverrides(translationOverrides: List<TranslationOverride>): Builder {
            this.translationOverrides = translationOverrides
            return this
        }

        fun merchandisingType(merchandisingType: Product.MerchandisingType?): Builder {
            this.merchandisingType = merchandisingType
            return this
        }

        fun build(): ValidatedProductData {
            return ValidatedProductData(
                brandToken = brandToken,
                name = name,
                shortDescription = shortDescription,
                description = description,
                unitMultiplier = unitMultiplier,
                makerBestSeller = makerBestSeller,
                makerRelativePosition = makerRelativePosition,
                backorderedUntilDate = backorderedUntilDate,
                idempotenceToken = idempotenceToken,
                madeInCountry = madeInCountry,
                minOrderQuantity = minOrderQuantity,
                perStyleMinOrderQuantity = perStyleMinOrderQuantity,
                variationMap = variationMap,
                preorderable = preorderable,
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
                orderByDate = orderByDate,
                keepActivePastOrderByDate = keepActivePastOrderByDate,
                saleState = saleState,
                lifecycleState = lifecycleState,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                taxonomyType = taxonomyType,
                createdWith = createdWith,
                testerPrices = testerPrices ?: listOf(),
                validatedOptions = validatedOptions ?: listOf(),
                images = images ?: listOf(),
                customizations = customizations ?: listOf(),
                customizationsV2 = customizationsV2,
                productInformation = productInformation ?: listOf(),
                attributeValues = attributeValues ?: listOf(),
                translationOverrides = translationOverrides ?: listOf(),
                merchandisingType = merchandisingType,
            )
        }
    }
}

data class ValidatedProductCreate(
    val data: ValidatedProductData,
)

data class ValidatedProductUpdate(
    val token: String?,
    val data: ValidatedProductData,
    val updateMask: FieldMaskTree<BrandProductUpdate>,
)

fun BrandProductUpdate.toSemiValidatedProductData(
    validatedOptions: List<ValidatedProductOptionData>,
): ValidatedProductData {
    return ValidatedProductData(
        brandToken = brandToken,
        name = name,
        shortDescription = shortDescription,
        description = description,
        unitMultiplier = unitMultiplier,
        makerBestSeller = makerBestSeller,
        makerRelativePosition = makerRelativePosition,
        backorderedUntilDate = backorderedUntilDate,
        idempotenceToken = idempotenceToken,
        madeInCountry = madeInCountry,
        minOrderQuantity = minOrderQuantity,
        perStyleMinOrderQuantity = perStyleMinOrderQuantity,
        variationMap = variationMap,
        preorderable = preorderable,
        expectedShipDate = expectedShipDate,
        expectedShipWindowDays = expectedShipWindowDays,
        orderByDate = orderByDate,
        keepActivePastOrderByDate = keepActivePastOrderByDate,
        saleState = state,
        lifecycleState = lifecycleState,
        allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        taxonomyType = taxonomyType,
        createdWith = createdWith,
        testerPrices = testerPrices,
        validatedOptions = validatedOptions,
        images = images,
        customizations = customizations,
        customizationsV2 = customizationsV2,
        productInformation = productInformation,
        attributeValues = attributeValues,
        translationOverrides = translationOverrides,
        merchandisingType = merchandisingType,
    )
}

fun BrandProductUpdate.toValidatedProductDataBuilder(): ValidatedProductData.Builder {
    return ValidatedProductData.Builder(brandToken = brandToken)
        .name(name)
        .shortDescription(shortDescription)
        .description(description)
        .unitMultiplier(unitMultiplier)
        .makerBestSeller(makerBestSeller)
        .makerRelativePosition(makerRelativePosition)
        .backorderedUntilDate(backorderedUntilDate)
        .idempotenceToken(idempotenceToken)
        .madeInCountry(madeInCountry)
        .minOrderQuantity(minOrderQuantity)
        .perStyleMinOrderQuantity(perStyleMinOrderQuantity)
        .variationMap(variationMap)
        .preorderable(preorderable)
        .expectedShipDate(expectedShipDate)
        .expectedShipWindowDays(expectedShipWindowDays)
        .orderByDate(orderByDate)
        .keepActivePastOrderByDate(keepActivePastOrderByDate)
        .saleState(state)
        .lifecycleState(lifecycleState)
        .allowSalesWhenOutOfStock(allowSalesWhenOutOfStock)
        .taxonomyType(taxonomyType)
        .createdWith(createdWith)
        .testerPrices(testerPrices)
        .images(images)
        .customizations(customizations)
        .customizationsV2(customizationsV2)
        .productInformation(productInformation)
        .attributeValues(attributeValues)
        .translationOverrides(translationOverrides)
        .merchandisingType(merchandisingType)
}
