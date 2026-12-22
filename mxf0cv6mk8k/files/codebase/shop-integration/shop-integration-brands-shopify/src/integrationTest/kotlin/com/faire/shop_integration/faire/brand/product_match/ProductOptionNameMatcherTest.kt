package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.match.ProductOptionNameMatcher
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class ProductOptionNameMatcherTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var productOptionNameMatcher: ProductOptionNameMatcher

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
    }

    @Test
    fun `matches exact option names`() {
        with(
            productOptionNameMatcher.findAllMatches(
                identifierToOptionName = mapOf(
                    1 to "Name 1",
                    2 to "Name 2",
                    // does not match with anything in otherIdentifierToOptionName
                    3 to "Name 3",
                ),
                otherIdentifierToOptionName = mapOf(
                    "1" to "Name 1",
                    "2" to "Name 2",
                    // does not match with anything in identifierToOptionName
                    "4" to "Name 4",
                ),
            ),
        ) {
            assertThat(this).containsExactlyInAnyOrder(
                1 to "1",
                2 to "2",
            )
        }
    }

    @Test
    fun `matches option names with the same words in different order`() {
        with(
            productOptionNameMatcher.findAllMatches(
                identifierToOptionName = mapOf(
                    1 to "Black Wood Small",
                    2 to "Orange Plastic Large",
                    // does not match with anything in otherIdentifierToOptionName
                    3 to "Name 3",
                ),
                otherIdentifierToOptionName = mapOf(
                    "1" to "Small Wood Black",
                    "2" to "Large Orange Plastic",
                    // does not match with anything in identifierToOptionName
                    "4" to "NotName 3",
                ),
            ),
        ) {
            assertThat(this).containsExactlyInAnyOrder(
                1 to "1",
                2 to "2",
            )
        }
    }
}
