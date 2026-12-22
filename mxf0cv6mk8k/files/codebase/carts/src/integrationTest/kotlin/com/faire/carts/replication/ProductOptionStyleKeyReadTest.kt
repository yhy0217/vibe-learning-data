package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductVariationType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val UNIT_SEPARATOR = "\u001F"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductOptionStyleKeyReadTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartsCartProductLoader: CartsCartProductLoader

    @Test
    fun `the key comes from the replicated non-SIZE variations, so two sizes of one style share it`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val small = createOption(productToken, color = "Red", size = "Small")
        val medium = createOption(productToken, color = "Red", size = "Medium")
        val blue = createOption(productToken, color = "Blue", size = "Small")

        val candidates = cartsCartProductLoader.getStyleKeyCandidates(setOf(small, medium, blue))

        assertThat(candidates.getValue(small).styleKey).isEqualTo("Color=Red")
        assertThat(candidates.getValue(medium).styleKey).isEqualTo("Color=Red")
        assertThat(candidates.getValue(blue).styleKey).isEqualTo("Color=Blue")
    }

    @Test
    fun `a size-only option has no style attributes, so its key is null`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val sizeOnly = createOption(productToken, color = null, size = "Small")

        val candidates = cartsCartProductLoader.getStyleKeyCandidates(setOf(sizeOnly))

        assertThat(candidates.getValue(sizeOnly).styleKey).isNull()
    }

    @Test
    fun `an option with no variations at all still gets a null-key candidate`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val noVariations = testSetupHelper.createProductOption(productToken).token

        val candidates = cartsCartProductLoader.getStyleKeyCandidates(setOf(noVariations))

        assertThat(candidates).containsKey(noVariations)
        assertThat(candidates.getValue(noVariations).styleKey).isNull()
    }

    @Test
    fun `an option carts does not hold has no candidate`() {
        val candidates = cartsCartProductLoader.getStyleKeyCandidates(setOf(Token.generate()))

        assertThat(candidates).isEmpty()
    }

    @Test
    fun `changing an option's variations invalidates the cached key`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val option = createOption(productToken, color = "Red", size = "Small")

        assertThat(cartsCartProductLoader.getStyleKeyCandidates(setOf(option)).getValue(option).styleKey)
            .isEqualTo("Color=Red")

        setVariations(option, color = "Blue", size = "Small")

        // Served from the cache until ProductOptionEventConsumer drops the entry, so this asserts the
        // invalidation rather than the query.
        assertThat(cartsCartProductLoader.getStyleKeyCandidates(setOf(option)).getValue(option).styleKey)
            .isEqualTo("Color=Blue")
    }

    @Test
    fun `every non-SIZE variation is part of the key, joined on the unit separator`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val option = testSetupHelper.createProductOption(productToken).token
        setVariations(
            option,
            variation("Color", "Red"),
            variation("Material", "Cotton"),
            variation("Size", "Small", ProductVariationType.SIZE),
        )

        val candidates = cartsCartProductLoader.getStyleKeyCandidates(setOf(option))

        assertThat(candidates.getValue(option).styleKey)
            .isEqualTo("Color=Red${UNIT_SEPARATOR}Material=Cotton")
    }

    private fun createOption(
        productToken: Token<PRODUCT>,
        color: String?,
        size: String,
    ): Token<PRODUCT_OPTION> {
        val token = testSetupHelper.createProductOption(productToken).token
        setVariations(token, color = color, size = size)
        return token
    }

    private fun setVariations(
        productOptionToken: Token<PRODUCT_OPTION>,
        color: String?,
        size: String,
    ) {
        setVariations(
            productOptionToken,
            *listOfNotNull(
                color?.let { variation("Color", it) },
                variation("Size", size, ProductVariationType.SIZE),
            ).toTypedArray(),
        )
    }

    private fun setVariations(
        productOptionToken: Token<PRODUCT_OPTION>,
        vararg variations: ProductOptionEvent.ProductVariation,
    ) {
        testSetupHelper.updateProductOption(productOptionToken) { event ->
            event.copy(productVariations = variations.toList())
        }
    }

    private fun variation(
        name: String,
        value: String,
        type: ProductVariationType = ProductVariationType.CUSTOM,
    ) = ProductOptionEvent.ProductVariation(name = name, value = value, type = type)
}
