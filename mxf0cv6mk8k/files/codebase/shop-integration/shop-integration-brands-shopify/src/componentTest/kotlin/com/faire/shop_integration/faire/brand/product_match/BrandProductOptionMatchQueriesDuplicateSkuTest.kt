package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductVariation
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.DecoyBrandLinkSeeder
import com.faire.test.shop_integration.DecoyBrandLinkSeeder.Companion.SECOND_TEST_SHOP_ID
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

private const val SHARED_SKU = "sku-1.1"
private const val FIRST_PRODUCT_ID = 1L
private const val SECOND_PRODUCT_ID = 2L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class BrandProductOptionMatchQueriesDuplicateSkuTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var decoyBrandLinkSeeder: DecoyBrandLinkSeeder

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var firstPosLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var secondPosLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var firstPosProductId: Id<DbPosProduct>
    private lateinit var secondPosProductId: Id<DbPosProduct>
    private lateinit var firstFaireProductToken: Token<PRODUCT>
    private lateinit var secondFaireProductToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        firstPosLinkToken = brandsPosTester.posLinkToken!!

        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = FIRST_PRODUCT_ID))
        brandsPosTester.runShopifyProductPullTasks()
        firstPosProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, FIRST_PRODUCT_ID.toString()).id
        }

        val firstFaireProduct = buildFaireProductWithSharedSku()
        firstFaireProductToken = firstFaireProduct.token!!.toToken()
        brandsPosTester.matchSingle(
            productOptionToken = firstFaireProduct.options.single().token!!.toToken(),
            externalOptionId = TestShopifyProducts.buildValidShopifyProductVariant(
                productId = FIRST_PRODUCT_ID,
                index = 1,
                option1Value = "Color 1 - 1",
            ).id.toString(),
        )

        val secondFaireProduct = buildFaireProductWithSharedSku()
        secondFaireProductToken = secondFaireProduct.token!!.toToken()
        secondPosLinkToken = decoyBrandLinkSeeder.seedActiveLink(
            brandToken = brandsPosTester.brandToken,
            shopifyStoreId = SECOND_TEST_SHOP_ID,
        )
        secondPosProductId = decoyBrandLinkSeeder.seedMatchedPosProduct(
            posLinkToken = secondPosLinkToken,
            faireProductOptionToken = secondFaireProduct.options.single().token!!.toToken<PRODUCT_OPTION>(),
            externalProductId = SECOND_PRODUCT_ID,
            sku = SHARED_SKU,
        )
    }

    @Test
    fun `each link's read returns only the Faire product matched on that link`() {
        assertThat(matchedFaireProducts(firstPosLinkToken, firstPosProductId))
            .containsExactly(firstFaireProductToken)
        assertThat(matchedFaireProducts(secondPosLinkToken, secondPosProductId))
            .containsExactly(secondFaireProductToken)
    }

    @Test
    fun `a read with the other link's pos product returns nothing while both links are active`() {
        assertThat(matchedFaireProducts(firstPosLinkToken, secondPosProductId)).isEmpty()
        assertThat(matchedFaireProducts(secondPosLinkToken, firstPosProductId)).isEmpty()
    }

    @Test
    fun `a read stops returning the matches of a link once it is unlinked`() {
        decoyBrandLinkSeeder.moveToUnlinked(secondPosLinkToken)

        assertThat(matchedFaireProducts(secondPosLinkToken, secondPosProductId)).isEmpty()
        assertThat(matchedFaireProducts(firstPosLinkToken, firstPosProductId))
            .containsExactly(firstFaireProductToken)
    }

    private fun buildFaireProductWithSharedSku(): Product {
        return productBuilderProvider.get()
            .setLifecycleState(LifecycleState.UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(ProductVariation(name = "Style", value_ = "Color 1 - 1")),
                brandCode = SHARED_SKU,
            ) { lifecycleState = LifecycleState.UNPUBLISHED }
            .build(brandsPosTester.brandToken)
    }

    private fun matchedFaireProducts(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
    ): Set<Token<PRODUCT>> {
        return transactor.callReplicaReadOnly { session ->
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                session = session,
                posLinkToken = posLinkToken,
                posProductId = posProductId,
            )
        }
    }
}
