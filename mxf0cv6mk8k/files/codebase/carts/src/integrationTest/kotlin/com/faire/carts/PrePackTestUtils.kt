package com.faire.carts

import com.faire.address.GeoConstraints
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.google.common.collect.Sets
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class PrePackTestUtils @Inject constructor(
    private val testSetupHelper: TestSetupHelper,
) {
    fun makeProductWithVariations(
        brandToken: Token<BRAND>,
        variations: List<ProductVariation>,
        wholesalePriceCents: Long,
        perStyleMinOrderQuantity: Long = 0L,
    ): Pair<ProductEvent, List<ProductOptionEvent>> {
        return makeProductWithVariations(
            brandToken,
            variations,
            listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(wholesalePriceCents, CurrencyUnit.USD),
                    retailPrice = moneyOf(wholesalePriceCents * 2, CurrencyUnit.USD),
                ),
            ),
            perStyleMinOrderQuantity,
        )
    }

    fun makeProductWithVariations(
        brandToken: Token<BRAND>,
        variations: List<ProductVariation>,
        prices: List<ProductOption.Price> = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                retailPrice = moneyOf(20_00L * 2, CurrencyUnit.USD),
            ),
        ),
        perStyleMinOrderQuantity: Long = 0L,
    ): Pair<ProductEvent, List<ProductOptionEvent>> {
        val product = testSetupHelper.publishProduct(
            brandToken = brandToken,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
        )
        val productOptions = mutableListOf<ProductOptionEvent>()

        val variantsByName = variations.groupBy { it.name }

        val variantSets = variantsByName.values.map { it.toSet() }
        val variantLists = Sets.cartesianProduct(variantSets)
        for (variants in variantLists) {
            val styleVariations = variants.filterNot { it.type == ProductVariationType.SIZE }.sortedBy { it.name }
            val sizeVariation = variants.firstOrNull { it.type == ProductVariationType.SIZE }

            val productOption = testSetupHelper.createProductOption(
                name = sizeVariation?.value_ ?: "option",
                productToken = product.token,
                prices = prices,
                variationFieldsByLocale = mapOf(
                    LocaleKey.ENGLISH to VariationFields(
                        styleName = styleVariations.joinToString(", ") { it.value_!! },
                        styleGroupName = sizeVariation!!.value_!!,
                    ),
                ),
                productVariations = variants.map {
                    ProductOptionEvent.ProductVariation(name = it.name!!, value = it.value_!!, type = it.type)
                },
            )
            productOptions.add(productOption)
        }

        return Pair(product, productOptions)
    }

    fun makePrePackFrom2OptionProduct(
        product: ProductEvent,
        productOption1: ProductOptionEvent,
        productOption2: ProductOptionEvent,
    ): ProductCollectionEvent {
        return makePrePackFrom2OptionProduct(product.token, product.brandToken, productOption1, productOption2)
    }

    fun makePrePackFrom2OptionProduct(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        productOption1: ProductOptionEvent,
        productOption2: ProductOptionEvent,
        quantityForItem1: Long = 2L,
        quantityForItem2: Long = 2L,
    ): ProductCollectionEvent {
        val styleGroupName1 = productOption1.variationFieldsByLocale.values.single().styleGroupName
        val styleGroupName2 = productOption2.variationFieldsByLocale.values.single().styleGroupName

        val productCollectionEvent = testSetupHelper.createProductCollection(
            token = Token.generate(),
            brandToken = brandToken,
            description = "$quantityForItem1–$quantityForItem2; $styleGroupName1–$styleGroupName2",
            prepackItems = listOf(
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = productOption1.token,
                    productToken = productToken,
                    quantity = quantityForItem1,
                ),
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = productOption2.token,
                    productToken = productToken,
                    quantity = quantityForItem2,
                ),
            ),
        )

        markAsSoldInPrePacks(productOption1, productOption2)
        return productCollectionEvent
    }

    fun make1221PrePackFrom4OptionProduct(
        product: ProductEvent,
        productOption1: ProductOptionEvent,
        productOption2: ProductOptionEvent,
        productOption3: ProductOptionEvent,
        productOption4: ProductOptionEvent,
        collectionState: ProductCollection.State = ProductCollection.State.PUBLISHED,
    ): ProductCollectionEvent {
        val productCollectionEvent = testSetupHelper.createProductCollection(
            token = Token.generate(),
            brandToken = product.brandToken,
            description = "1–2–2–1",
            state = collectionState,
            prepackItems = listOf(
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = productOption1.token,
                    productToken = product.token,
                    quantity = 1L,
                ),
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = productOption2.token,
                    productToken = product.token,
                    quantity = 2L,
                ),
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = productOption3.token,
                    productToken = product.token,
                    quantity = 2L,
                ),
                ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = productOption4.token,
                    productToken = product.token,
                    quantity = 1L,
                ),
            ),
        )

        markAsSoldInPrePacks(productOption1, productOption2, productOption3, productOption4)
        return productCollectionEvent
    }

    private fun markAsSoldInPrePacks(vararg productOptions: ProductOptionEvent) {
        for (productOption in productOptions) {
            testSetupHelper.updateProductOption(productOption.token) {
                it.copy(soldInPrePacks = true)
            }
        }
    }

    fun makeProductWithVariationsAndCreatePrePack(
        brandToken: Token<BRAND>,
    ): Triple<ProductEvent, List<ProductOptionEvent>, ProductCollectionEvent> {
        val (product, productOptions) = makeProductWithVariations(
            brandToken = brandToken,
            variations = listOf(
                ProductVariation("color", "red", type = ProductVariationType.COLOR),
                ProductVariation("size", "small", type = ProductVariationType.SIZE),
                ProductVariation("size", "medium", type = ProductVariationType.SIZE),
                ProductVariation("size", "large", type = ProductVariationType.SIZE),
                ProductVariation("size", "xlarge", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 40_00L,
        )
        val productCollectionEvent = make1221PrePackFrom4OptionProduct(
            product,
            productOptions[0],
            productOptions[1],
            productOptions[2],
            productOptions[3],
        )

        return Triple(product, productOptions, productCollectionEvent)
    }

    fun makePrepackWithGeoSpecificPricing(brandToken: Token<BRAND>): ProductCollectionEvent {
        val (product, productOptions) = makeProductWithVariations(
            brandToken = brandToken,
            variations = listOf(
                ProductVariation("size", "S", type = ProductVariationType.SIZE),
                ProductVariation("size", "M", type = ProductVariationType.SIZE),
                ProductVariation("size", "L", type = ProductVariationType.SIZE),
                ProductVariation("size", "XL", type = ProductVariationType.SIZE),
            ),
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.EU_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(6_00L, CurrencyUnit.EUR),
                    retailPrice = moneyOf(12_00L, CurrencyUnit.EUR),
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraints.GBR_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(5_00L, CurrencyUnit.GBP),
                    retailPrice = moneyOf(10_00L, CurrencyUnit.GBP),
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(8_00L, CurrencyUnit.EUR),
                    retailPrice = moneyOf(16_00L, CurrencyUnit.EUR),
                ),
            ),
        )

        return make1221PrePackFrom4OptionProduct(
            product,
            productOptions.getOption("S"),
            productOptions.getOption("M"),
            productOptions.getOption("L"),
            productOptions.getOption("XL"),
        )
    }

    private fun List<ProductOptionEvent>.getOption(size: String): ProductOptionEvent {
        return single {
            it.variationFieldsByLocale.getValue(LocaleKey.ENGLISH) == VariationFields(styleName = "", styleGroupName = size)
        }
    }
}
