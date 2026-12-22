package com.faire.layout.homepage

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.core.time.TestClock
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.OrderItem
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import java.util.concurrent.TimeUnit

@Singleton
internal class CategoriesForYouRecommenderTestHelper @Inject constructor(
    private val testSetupHelper: TestSetupHelper,
    private val clock: TestClock,
) {
    fun assignCategoriesAndEngageProducts(retailer: RetailerUserTester) {
        val uniqueSuffix = retailer.token.id
        val baseballJacketTypeName = "Baseball Jacket $uniqueSuffix"
        val slimJacketTypeName = "Slim Jacket $uniqueSuffix"
        val suitJacketTypeName = "Suit Jacket $uniqueSuffix"
        val baseballJacketType = testSetupHelper.createTaxonomyType(baseballJacketTypeName)
        val slimJacketType = testSetupHelper.createTaxonomyType(slimJacketTypeName)
        val suitJacketType = testSetupHelper.createTaxonomyType(suitJacketTypeName)

        val brand = testSetupHelper.createBrand(
            name = "Test Brand Engagement",
            basedInCountry = Country.USA,
        )

        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women|apparel|cool",
            englishDisplayName = "Cool",
            parentNodePathIdentifier = "women|apparel",
            treeLevel = 3,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            pathIdentifiers = listOf("women|apparel|cool"),
            taxonomyType = baseballJacketTypeName,
        )

        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women|apparel|warm",
            englishDisplayName = "Warm",
            parentNodePathIdentifier = "women|apparel",
            treeLevel = 3,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            pathIdentifiers = listOf("women|apparel|warm"),
            taxonomyType = suitJacketTypeName,
        )

        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women|apparel|hot",
            englishDisplayName = "Hot",
            parentNodePathIdentifier = "women|apparel",
            treeLevel = 3,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            pathIdentifiers = listOf("women|apparel|hot"),
            taxonomyType = slimJacketTypeName,
        )

        val productOne = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = baseballJacketTypeName,
        )
        val productTwo = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = suitJacketTypeName,
        )
        val productThree = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = slimJacketTypeName,
        )

        assertThat(productOne.taxonomyTypeToken).isEqualTo(baseballJacketType.token)
        assertThat(productTwo.taxonomyTypeToken).isEqualTo(suitJacketType.token)
        assertThat(productThree.taxonomyTypeToken).isEqualTo(slimJacketType.token)

        testSetupHelper.createRetailerProductVisitData(
            retailerToken = retailer.token,
            productToken = productOne.token,
            lastPerformedAt = clock.currentDateTime(),
        )
        clock.advance(1, TimeUnit.MINUTES)

        val boardToken = Token.generate<RETAILER_BOARD>()
        retailer.addProductsToBoard(setOf(productTwo.token), boardToken)
        clock.advance(1, TimeUnit.MINUTES)
        val brandOrder = testSetupHelper.createBrandOrder(
            retailerToken = retailer.token,
            brandToken = brand.token,
            state = BrandOrder.State.PROCESSING,
        )
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailer.token,
            productToken = productThree.token,
            productOptionToken = Token.generate(),
            brandToken = brand.token,
            brandOrderToken = brandOrder.token,
            state = OrderItem.State.DELIVERED,
        )
        clock.advance(1, TimeUnit.MINUTES)
    }
}
