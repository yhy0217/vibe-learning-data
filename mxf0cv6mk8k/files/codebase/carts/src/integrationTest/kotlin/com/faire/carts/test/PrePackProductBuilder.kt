package com.faire.carts.test

import com.faire.brands.BrandEvent
import com.faire.carts.TestSetupHelper
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.localization.LocaleKey
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject

internal class PrePackProductBuilder @Inject internal constructor(
    private val testSetupHelper: TestSetupHelper,
) {
    private var sizeVariations = mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1)
    private val state = ProductCollection.State.PUBLISHED
    private var collectionName: String? = null

    private var basedOnProduct: TestSetupProduct? = null

    fun fromProduct(product: TestSetupProduct): PrePackProductBuilder {
        basedOnProduct = product
        return this
    }

    fun setPackName(packName: String): PrePackProductBuilder {
        this.collectionName = packName
        return this
    }

    fun setSizeVariations(sizeVariations: Map<String, Int>): PrePackProductBuilder {
        this.sizeVariations = sizeVariations
        return this
    }

    fun build(brand: BrandEvent): TestSetupPrePack {
        val items = mutableListOf<ProductCollectionEvent.Item>()
        val optionEvents = mutableListOf<ProductOptionEvent>()
        val (productEvent, productOptionEvents) = maybeCreateProduct(brand)

        for ((value, quantity) in sizeVariations) {
            val optionEvent = productOptionEvents.getValue(value)

            items += ProductCollectionEvent.Item(
                token = Token.generate(),
                productOptionToken = optionEvent.token,
                productToken = productEvent.token,
                quantity = quantity.toLong(),
            )
            optionEvents += optionEvent
        }

        val productCollectionEvent = testSetupHelper.createProductCollection(
            token = Token.generate(),
            brandToken = productEvent.brandToken,
            description = collectionName ?: "1–2–2–1; S–XL",
            state = state,
            prepackItems = items,
        )

        return TestSetupPrePack(
            productCollectionEvent = productCollectionEvent,
            productEvent = productEvent,
        )
    }

    private fun maybeCreateProduct(brand: BrandEvent): Pair<ProductEvent, Map<String, ProductOptionEvent>> {
        val product = basedOnProduct
        if (product != null) {
            val productEvent = product.productEvent
            val productOptionEvents = product.options.associateBy {
                it.variationFieldsByLocale.values.single().styleGroupName
            }

            return Pair(productEvent, productOptionEvents)
        }

        val productEvent = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOptionEvents = sizeVariations.keys.associateWith { value ->
            testSetupHelper.createProductOption(
                productToken = productEvent.token,
                name = value,
                variationFieldsByLocale = mapOf(LocaleKey.ENGLISH to VariationFields("", value)),
            )
        }

        return Pair(productEvent, productOptionEvents)
    }
}

internal data class TestSetupPrePack(
    val productCollectionEvent: ProductCollectionEvent,
    val productEvent: ProductEvent,
) {
    val token: Token<PREPACK>
        get() = productCollectionEvent.token
}
