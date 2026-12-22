package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.shopify.ShopifyImage
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.PosProductOptionSearchBy.NAME
import com.faire.shop_integration.PosProductOptionSearchBy.PRODUCT_NAME
import com.faire.shop_integration.PosProductOptionSearchBy.SKU
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class BrandSearchPosCatalogMatchActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `search by query for a brand`() {
        val item = shopifyClient.addProduct(
            ShopifyProduct(
                title = "AAAshopifyProductNameZZZ",
                variants = listOf(
                    ShopifyProductVariant(option1 = "AAAvariant1NameZZZ", sku = "AAAvariant1SkuZZZ"),
                    ShopifyProductVariant(option1 = "AAAVARIANT2NAMEZZZ", sku = "AAAvariant2SkuZZZ"),
                    ShopifyProductVariant(option1 = "AAAvariant3NameZZZ", sku = "AAAvariant3SkuZZZ"),
                ),
            ),
        )
        val variations = item.variants
        val variation1 = variations.first()
        brandsPosTester.runShopifyProductPullTasks()

        // Search by product name
        with(brandsPosTester.searchPosItems(query = "shopifyProductName")) {
            assertThat(
                map { posItem ->
                    posItem.pos_product_option_external_id!!.toLong()
                },
            ).containsExactlyInAnyOrderElementsOf(variations.map { it.id })
            assertThat(map { it.sku }).containsExactlyInAnyOrderElementsOf(variations.map { it.sku })
            assertThat(this).allMatch { it.is_already_matched == false }
        }

        // Search by variant name
        with(brandsPosTester.searchPosItems(query = "variant1Name").single()) {
            assertThat(pos_product_option_external_id!!.toLong()).isEqualTo(variation1.id)
            assertThat(sku).isEqualTo(variation1.sku)
            assertThat(is_already_matched).isFalse()
        }

        // Search by variant SKU
        with(brandsPosTester.searchPosItems(query = "AAAvariant1Sku").single()) {
            assertThat(pos_product_option_external_id!!.toLong()).isEqualTo(variation1.id)
            assertThat(sku).isEqualTo(variation1.sku)
            assertThat(is_already_matched).isFalse()
        }
        // No fuzzy match on variants
        assertThat(brandsPosTester.searchPosItems(query = "variant1Sku")).isEmpty()

        // Validate that search is case-insensitive
        val variation2 = variations[1]
        with(brandsPosTester.searchPosItems(query = "variant2name").single()) {
            assertThat(pos_product_option_external_id!!.toLong()).isEqualTo(variation2.id)
            assertThat(sku).isEqualTo(variation2.sku)
            assertThat(is_already_matched).isFalse()
        }
        val variation3 = variations[2]
        with(brandsPosTester.searchPosItems(query = "VARIANT3NAME").single()) {
            assertThat(pos_product_option_external_id!!.toLong()).isEqualTo(variation3.id)
            assertThat(sku).isEqualTo(variation3.sku)
            assertThat(is_already_matched).isFalse()
        }

        // Check null queries returns all results
        with(brandsPosTester.searchPosItems(query = "")) {
            assertThat(this).hasSize(3)
        }
    }

    @Test
    fun `return variation image if it exists, otherwise return product image`() {
        val productImageUrl = "https://www.test.com/product-image.png"
        val productName = "POS Item"
        val variantImageUrl = "https://www.test.com/variant-image.png"
        val variantImageId = 1L
        val productImageId = 2L
        val now = clock.currentInstant().toString()
        val item = shopifyClient.addProduct(
            product = ShopifyProduct(
                id = 1L,
                updatedAt = now,
                title = productName,
                status = ShopifyProduct.Status.active,
                images = listOf(
                    ShopifyImage(id = variantImageId, src = variantImageUrl),
                    ShopifyImage(id = productImageId, src = productImageUrl),
                ),
                variants = listOf(
                    ShopifyProductVariant(
                        id = 1L,
                        updatedAt = now,
                        imageId = variantImageId,
                    ),
                ),
            ),
            enrich = false,
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runShopifyProductPullTasks()

        assertThat(
            brandsPosTester.directlyCallSearchPosCatalogMatchAction(query = productName).pos_item_variations.single().image_url,
        ).isEqualTo(variantImageUrl)

        shopifyClient.updateProduct(
            product = item
                .copy(
                    images = listOf(ShopifyImage(id = productImageId, src = productImageUrl)),
                    variants = item.variants.map { variant ->
                        if (variant.imageId == variantImageId) {
                            variant.copy(imageId = null)
                        } else {
                            variant
                        }
                    },
                ),
            enrich = false,
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runShopifyProductPullTasks()

        assertThat(
            brandsPosTester.directlyCallSearchPosCatalogMatchAction(query = productName).pos_item_variations.single().image_url,
        ).isEqualTo(productImageUrl)

        shopifyClient.updateProduct(
            product = item.copy(images = listOf(), variants = item.variants.map { it.copy(imageId = null) }),
            enrich = false,
        )
        clock.advance(2, TimeUnit.HOURS)
        brandsPosTester.runShopifyProductPullTasks()

        assertThat(
            brandsPosTester.directlyCallSearchPosCatalogMatchAction(query = productName).pos_item_variations.single().image_url,
        ).isNull()
    }

    @Test
    fun `search for matched product`() {
        brandsPosTester.toggleAutomaticSkuMatching(true)

        val matchedFaireProduct = brandShopifyIntegrationTestHelper.seedFaireProduct(brandsPosTester.brandToken)
        val matchedSku = matchedFaireProduct.options.single().brandCode!!
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(
                        sku = matchedSku,
                    ),
                ),
            ),
        )
        val shopifyVariant = shopifyProduct.variants.single()

        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()

        with(brandsPosTester.searchPosItems(query = matchedSku).single()) {
            assertThat(pos_product_option_external_id!!.toLong()).isEqualTo(shopifyVariant.id)
            assertThat(sku).isEqualTo(matchedSku)
            assertThat(is_already_matched).isTrue()
            assertThat(matchedFaireProductTokens).containsExactly(matchedFaireProduct.token)
        }
    }

    @Test
    fun `search for unmatched product has no matched Faire product tokens`() {
        shopifyClient.addProduct(
            ShopifyProduct(variants = listOf(ShopifyProductVariant(sku = "unmatched-sku"))),
        )
        brandsPosTester.runShopifyProductPullTasks()

        with(brandsPosTester.searchPosItems(query = "unmatched-sku").single()) {
            assertThat(is_already_matched).isFalse()
            assertThat(matchedFaireProductTokens).isEmpty()
        }
    }

    @Test
    fun `search is sorted by match status and product`() {
        brandsPosTester.toggleAutomaticProductMatching(true)

        val (matchedShopifyProduct, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 4,
            shopifyProductMutator = { it.copy(title = "Shopify Product") },
        )

        val (shopifyProductToUnmatch, faireProductToUnmatch) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
            numberOfVariants = 2,
            shopifyProductMutator = { it.copy(title = "Shopify Dress") },
        )

        // Unmatch the second product's options so they appear as unmatched in search results
        for (option in faireProductToUnmatch.options) {
            val matchingShopifyVariant = shopifyProductToUnmatch.variants.single { it.sku == option.brandCode }
            brandsPosTester.matchSingle(
                option.token!!.toToken(),
                matchingShopifyVariant.id.toString(),
                ManualMatchStatus.IGNORED,
            )
        }

        val results = brandsPosTester.searchPosItems(query = "Shopify", searchBy = PRODUCT_NAME)
        assertThat(results).hasSize(6)

        val unmatchedResults = results.subList(0, 2)
        assertThat(unmatchedResults).allMatch { it.is_already_matched == false }
        assertThat(unmatchedResults).allMatch { it.pos_product_external_id == shopifyProductToUnmatch.id.toString() }

        val matchedResults = results.subList(2, 6)
        assertThat(matchedResults).allMatch { it.is_already_matched == true }
        assertThat(matchedResults).allMatch { it.pos_product_external_id == matchedShopifyProduct.id.toString() }
    }

    @Test
    fun `brand search returns a maximum of 50 results by default`() {
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "Product Title",
                variants = (0..100).map { index ->
                    ShopifyProductVariant(
                        title = "Variant $index",
                        sku = "123",
                    )
                },
            ),
        )

        brandsPosTester.runShopifyProductPullTasks()

        assertThat(brandsPosTester.searchPosItems(query = "123")).hasSize(50)
    }

    @Test
    fun `brand can search by sku, variant name, product name separately`() {
        val item1 = shopifyClient.addProduct(
            ShopifyProduct(
                title = "AAAshopifyProductNameZZZ",
                variants = listOf(
                    ShopifyProductVariant(option1 = "CCCvariant1Name", sku = "AAAvariant1Sku"),
                    ShopifyProductVariant(option1 = "CCCVARIANT2NAME", sku = "AAAvariant2Sku"),
                    ShopifyProductVariant(option1 = "CCCvariant3Name", sku = "AAAvariant3Sku"),
                ),
            ),
        )
        shopifyClient.addProduct(
            ShopifyProduct(
                title = "CCCAAA",
                variants = listOf(
                    ShopifyProductVariant(option1 = "AAAvariant1NameZZZ", sku = "CCCvariant1SkuZZZ"),
                    ShopifyProductVariant(option1 = "AAAVARIANT2NAMEZZZ", sku = "CCCvariant2SkuZZZ"),
                    ShopifyProductVariant(option1 = "AAAvariant3NameZZZ", sku = "CCCvariant3SkuZZZ"),
                ),
            ),
        )
        val variations = item1.variants
        brandsPosTester.runShopifyProductPullTasks()

        // Search by product name
        with(brandsPosTester.searchPosItems(query = "ZZZ", searchBy = PRODUCT_NAME)) {
            assertThat(map { it.pos_product_option_external_id!!.toLong() })
                .containsExactlyInAnyOrderElementsOf(variations.map { it.id })
            assertThat(map { it.sku }).containsExactlyInAnyOrderElementsOf(variations.map { it.sku })
        }

        // Search by variant name
        with(brandsPosTester.searchPosItems(query = "CCC", searchBy = NAME)) {
            assertThat(map { it.pos_product_option_external_id!!.toLong() })
                .containsExactlyInAnyOrderElementsOf(variations.map { it.id })
            assertThat(map { it.sku }).containsExactlyInAnyOrderElementsOf(variations.map { it.sku })
        }

        // Search by variant SKU
        with(brandsPosTester.searchPosItems(query = "AAA", searchBy = SKU)) {
            assertThat(map { it.pos_product_option_external_id!!.toLong() })
                .containsExactlyInAnyOrderElementsOf(variations.map { it.id })
            assertThat(map { it.sku }).containsExactlyInAnyOrderElementsOf(variations.map { it.sku })
        }
    }

    @Test
    fun `brand search by sku product name and option name is case insensitive`() {
        val caseSensitiveProductName = "AaAProductNameCaSe"
        val caseSensitiveOptionName = "OpTiOnNaMeMixed"
        val caseSensitiveSku = "SkUCasePrefix001"
        val item = shopifyClient.addProduct(
            ShopifyProduct(
                title = caseSensitiveProductName,
                variants = listOf(
                    ShopifyProductVariant(option1 = caseSensitiveOptionName, sku = caseSensitiveSku),
                    ShopifyProductVariant(option1 = "another-option", sku = "another-sku"),
                ),
            ),
        )
        val expectedVariant = item.variants.first()
        brandsPosTester.runShopifyProductPullTasks()

        with(brandsPosTester.searchPosItems(query = "productnamecase", searchBy = PRODUCT_NAME)) {
            assertThat(map { it.pos_product_option_external_id!!.toLong() })
                .containsExactlyInAnyOrderElementsOf(item.variants.map { it.id })
        }

        with(brandsPosTester.searchPosItems(query = "OPTIONNAMEMIXED", searchBy = NAME).single()) {
            assertThat(pos_product_option_external_id!!.toLong()).isEqualTo(expectedVariant.id)
            assertThat(sku).isEqualTo(expectedVariant.sku)
        }

        with(brandsPosTester.searchPosItems(query = "skucaseprefix", searchBy = SKU).single()) {
            assertThat(pos_product_option_external_id!!.toLong()).isEqualTo(expectedVariant.id)
            assertThat(sku).isEqualTo(expectedVariant.sku)
        }
    }
}
