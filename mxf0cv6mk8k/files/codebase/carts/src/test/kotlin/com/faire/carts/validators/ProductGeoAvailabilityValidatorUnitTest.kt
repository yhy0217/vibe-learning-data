package com.faire.carts.validators

import com.faire.address.Country
import com.faire.carts.CartRetailerFixture
import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_GEO_RESTRICTED_ITEM
import com.faire.proto.products.ProductGeoRestrictionScope
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class ProductGeoAvailabilityValidatorUnitTest {
    private val cartItemIssueBuilder = mockk<CartItemIssueBuilder>()
    private val productRestrictionRules = mockk<ProductGeoRestrictionRules>()
    private val validator = ProductGeoAvailabilityValidator(cartItemIssueBuilder, productRestrictionRules)

    private val retailer = CartRetailerFixture.create()
    private val geoRestrictedIssue = CartItemIssue(reason = PRODUCT_GEO_RESTRICTED_ITEM)

    @Test
    fun `returns issue for item whose product has geo restriction data`() {
        val cartItem = CartItemForValidationFixture.create(quantity = 1, availableUnits = 10)
        every {
            productRestrictionRules.getProductGeoRestrictionDataForRetailer(any(), any())
        } returns mapOf(cartItem.product.token to listOf(restriction(cartItem.product.token)))
        every { cartItemIssueBuilder.productGeoRestrictedItem() } returns geoRestrictedIssue

        val result = validator.validateAndCreateIssues(listOf(cartItem), setOf(cartItem), retailer)

        assertThat(result).containsOnly(entry(cartItem.token, geoRestrictedIssue))
    }

    @Test
    fun `returns empty map when no products have geo restriction data`() {
        val cartItem = CartItemForValidationFixture.create(quantity = 1, availableUnits = 10)
        every {
            productRestrictionRules.getProductGeoRestrictionDataForRetailer(any(), any())
        } returns mapOf()

        val result = validator.validateAndCreateIssues(listOf(cartItem), setOf(cartItem), retailer)

        assertThat(result).isEmpty()
    }

    @Test
    fun `only includes items whose product has restriction data when multiple items are validated`() {
        val restrictedItem = CartItemForValidationFixture.create(quantity = 1, availableUnits = 10)
        val unrestrictedItem = CartItemForValidationFixture.create(quantity = 1, availableUnits = 10)
        every {
            productRestrictionRules.getProductGeoRestrictionDataForRetailer(any(), any())
        } returns mapOf(restrictedItem.product.token to listOf(restriction(restrictedItem.product.token)))
        every { cartItemIssueBuilder.productGeoRestrictedItem() } returns geoRestrictedIssue

        val result = validator.validateAndCreateIssues(
            listOf(restrictedItem, unrestrictedItem),
            setOf(restrictedItem, unrestrictedItem),
            retailer,
        )

        assertThat(result).containsOnly(entry(restrictedItem.token, geoRestrictedIssue))
    }

    @Test
    fun `returns empty map when cartItemsToValidate is empty`() {
        every {
            productRestrictionRules.getProductGeoRestrictionDataForRetailer(any(), any())
        } returns mapOf()

        val result = validator.validateAndCreateIssues(listOf(), setOf(), retailer)

        assertThat(result).isEmpty()
    }

    private fun restriction(
        productToken: Token<PRODUCT>,
    ): ProductGeoRestrictionRules.ProductGeoRestrictionData {
        return ProductGeoRestrictionRules.ProductGeoRestrictionData(
            productToken = productToken,
            country = Country.CAN,
            stateOrProvince = null,
            restrictionScope = ProductGeoRestrictionScope.COUNTRY,
        )
    }
}
