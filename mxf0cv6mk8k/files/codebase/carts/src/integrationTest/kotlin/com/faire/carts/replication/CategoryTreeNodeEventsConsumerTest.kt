package com.faire.carts.replication

import com.faire.address.Country
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.categories.CategoryTreeNodeBrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.taxes.CartsEstimatedTaxDetailsGeneratorDataLoader
import com.faire.taxes.EstimatedTaxDetailsGenerator.BrandPathIdentifiersCacheKey
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CategoryTreeNodeEventsConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartsEstimatedTaxDetailsGeneratorDataLoader: CartsEstimatedTaxDetailsGeneratorDataLoader

    private val pathIdentifiersToTokens = mapOf(
        "home_living" to Token.generate<CATEGORY_TREE_NODE>(),
        "food_drink" to Token.generate<CATEGORY_TREE_NODE>(),
        "food_drink|beverages" to Token.generate<CATEGORY_TREE_NODE>(),
        "food_drink|beverages|coffee" to Token.generate<CATEGORY_TREE_NODE>(),
    )

    @Test
    fun `get product path identifiers`() {
        val brandToken = Token.generate<BRAND>()
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val productToken3 = Token.generate<PRODUCT>()

        linkProductToCategory(brandToken, productToken1, "home_living")
        linkProductToCategory(brandToken, productToken1, "food_drink")
        linkProductToCategory(brandToken, productToken1, "food_drink|beverages")
        val event = linkProductToCategory(brandToken, productToken1, "food_drink|beverages|coffee")
        testSetupHelper.unlinkProductFromCategory(event)

        linkProductToCategory(brandToken, productToken2, "food_drink")
        linkProductToCategory(brandToken, productToken2, "food_drink|beverages")
        linkProductToCategory(brandToken, productToken2, "food_drink|beverages|coffee")

        val treeResults = cartsEstimatedTaxDetailsGeneratorDataLoader.getProductPathIdentifiers(
            setOf(productToken1, productToken2, productToken3),
        )
        with(treeResults) {
            assertThat(getValue(productToken1)).containsExactlyInAnyOrder("food_drink", "food_drink|beverages", "home_living")
            assertThat(getValue(productToken2))
                .containsExactlyInAnyOrder("food_drink", "food_drink|beverages", "food_drink|beverages|coffee")
            assertThat(getValue(productToken3)).isEmpty()
        }
    }

    @Test
    fun `get brand path identifiers`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brandToken3 = Token.generate<BRAND>()

        linkBrandToCategory(brandToken1, "home_living")
        linkBrandToCategory(brandToken1, "food_drink")
        linkBrandToCategory(brandToken1, "food_drink|beverages")
        val event = linkBrandToCategory(brandToken1, "food_drink|beverages|coffee")
        testSetupHelper.unlinkBrandFromCategory(event)

        linkBrandToCategory(brandToken2, "food_drink")
        linkBrandToCategory(brandToken2, "food_drink|beverages")
        linkBrandToCategory(brandToken2, "food_drink|beverages|coffee")

        val treeResults = cartsEstimatedTaxDetailsGeneratorDataLoader.getBrandPathIdentifiers(
            setOf(
                BrandPathIdentifiersCacheKey(brandToken1),
                BrandPathIdentifiersCacheKey(brandToken2),
                BrandPathIdentifiersCacheKey(brandToken3),
            ),
        )
        with(treeResults) {
            assertThat(getValue(BrandPathIdentifiersCacheKey(brandToken1)))
                .containsExactlyInAnyOrder("food_drink", "food_drink|beverages", "home_living")
            assertThat(getValue(BrandPathIdentifiersCacheKey(brandToken2)))
                .containsExactlyInAnyOrder("food_drink", "food_drink|beverages", "food_drink|beverages|coffee")
            assertThat(getValue(BrandPathIdentifiersCacheKey(brandToken3))).isEmpty()
        }
    }

    @Test
    fun `made in countries returns the stored country and defaults missing values to the source country`() {
        val productWithMadeInCountry = testSetupHelper.publishProduct(madeInCountry = Country.CAN).token
        val productWithoutMadeInCountry = testSetupHelper.publishProduct(madeInCountry = null).token

        val madeInCountries = cartsEstimatedTaxDetailsGeneratorDataLoader.getProductsMadeInCountries(
            productTokens = setOf(productWithMadeInCountry, productWithoutMadeInCountry),
            sourceCountry = Country.USA,
        )

        assertThat(madeInCountries.getValue(productWithMadeInCountry)).isEqualTo(Country.CAN)
        assertThat(madeInCountries.getValue(productWithoutMadeInCountry)).isEqualTo(Country.USA)
    }

    private fun linkProductToCategory(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        pathIdentifier: String,
        doPublish: Boolean = true,
    ): CategoryTreeNodeProductEvent {
        val event = testSetupHelper.createCategoryTreeNodeProductEvent(
            brandToken = brandToken,
            productToken = productToken,
            categoryTreeNodeToken = pathIdentifiersToTokens.getValue(pathIdentifier),
            categoryTreeNodePathIdentifier = pathIdentifier,
        )

        if (doPublish) {
            testSetupHelper.publish(event)
        }

        return event
    }

    private fun linkBrandToCategory(
        brandToken: Token<BRAND>,
        pathIdentifier: String,
    ): CategoryTreeNodeBrandEvent {
        return testSetupHelper.linkBrandToCategory(
            brandToken,
            categoryTreeNodeToken = pathIdentifiersToTokens.getValue(pathIdentifier),
            categoryTreeNodePathIdentifier = pathIdentifier,
        )
    }
}
