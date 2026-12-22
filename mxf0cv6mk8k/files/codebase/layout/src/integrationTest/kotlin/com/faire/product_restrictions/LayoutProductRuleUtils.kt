package com.faire.product_restrictions

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import com.faire.restricted_products.RestrictedProductRule
import com.faire.restricted_products.rules.ProductRestrictionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import org.assertj.core.api.Assertions.assertThat

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_RESTRICTIONS)
internal class LayoutProductRuleUtils @Inject internal constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val compositeRestrictedProductRuleFactory: RestrictedProductRule.Factory<*>,
    private val productRestrictionRuleFactories: Map<ProductRestrictionType, RestrictedProductRule.Factory<*>>,
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
) {
    fun assertRule(
        productRestrictionType: ProductRestrictionType,
        products: List<LayoutProduct>,
        productBrandsByToken: Map<String, LayoutBrand>,
        expectedProducts: List<LayoutProduct>,
    ) {
        val productRuleFactory = productRestrictionRuleFactories.getValue(productRestrictionType)
        val identityConfirmed = layoutRetailerProvider.getIfInScope()?.identityConfirmed == true
        val context = sessionDataProvider.getOrThrow().toRestrictedProductContext("testEmail@test.com", identityConfirmed)
        val productsAfterFiltering = productRuleFactory.create(context)
            .takeIf { it.shouldApplyRule() }
            ?.removeRestrictedProducts(
                products = products,
                mapper = LayoutProduct::toRestrictedProductCandidate,
                minNumberOfProductsInclusive = 0,
                identifierName = productRuleFactory.toString(),
                productBrandsByToken = productBrandsByToken.mapValues { it.value.toRestrictedProductBrand() },
            )
            ?.toList()
            ?: products

        assertThat(productsAfterFiltering.map { it.token })
            .containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.token })
    }

    fun assertRules(
        products: List<LayoutProduct>,
        productBrandsByToken: Map<String, LayoutBrand>,
        expectedNumVisibleProducts: Int,
        minNumberOfProductsInclusive: Int = 0,
    ) {
        val identityConfirmed = layoutRetailerProvider.getIfInScope()?.identityConfirmed == true
        val context = sessionDataProvider.getOrThrow().toRestrictedProductContext("testEmail@test.com", identityConfirmed)
        assertThat(
            compositeRestrictedProductRuleFactory.create(context).removeRestrictedProducts(
                products = products,
                minNumberOfProductsInclusive = minNumberOfProductsInclusive,
                identifierName = "test",
                productBrandsByToken = productBrandsByToken.mapValues { it.value.toRestrictedProductBrand() },
            ),
        ).hasSize(expectedNumVisibleProducts)
    }
}
