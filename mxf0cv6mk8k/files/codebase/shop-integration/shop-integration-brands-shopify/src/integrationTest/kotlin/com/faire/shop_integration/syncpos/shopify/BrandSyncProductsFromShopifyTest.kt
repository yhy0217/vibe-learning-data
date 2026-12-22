package com.faire.shop_integration.syncpos.shopify

import com.faire.common.SecureRandomString
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.TestPosSyncEventListener
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class BrandSyncProductsFromShopifyTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var posSyncEventListener: TestPosSyncEventListener

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `if a matched variant is deleted from a shopify product then match status should be UNMATCHED`() {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandsPosTester.toggleAutomaticProductMatching(false)

        val faireProduct = productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = "ABC-123 ${SecureRandomString.random(6)}",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandsPosTester.brandToken)

        val faireProductOption = faireProduct.options.single()
        val shopifyProduct = shopifyClient.addProduct(
            ShopifyProduct(
                variants = listOf(
                    ShopifyProductVariant(sku = faireProductOption.brandCode),
                    ShopifyProductVariant(sku = "random"),
                ),
            ),
        )

        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        brandsPosTester.runShopifyProductPullTasks()

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            with(session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isNull()
                assertThat(match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.UNMATCHED)
            }
        }

        brandsPosTester.toggleAutomaticProductMatching(true)
        val matchedShopifyOption = shopifyProduct.variants.firstOrNull { it.sku == faireProductOption.brandCode }!!
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbProductOptionMatch = session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!
            with(dbProductOptionMatch) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option?.external_id).isEqualTo(matchedShopifyOption.id.toString())
                assertThat(match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.MATCHED)
            }
        }

        val productWithoutVariants = shopifyProduct.copy(
            variants = listOf(shopifyProduct.variants.first { it.sku == "random" }),
        )
        shopifyClient.updateProduct(productWithoutVariants, enrich = false)
        clock.advance(2, TimeUnit.HOURS)
        shopifyIntegrationTester.runPullTasks()

        val optionDeletedEvent = posSyncEventListener.getPosProductOptionsDeletedEvents(brandsPosTester.posLinkToken!!)!!
        assertThat(optionDeletedEvent.single().single().externalId).isEqualTo(matchedShopifyOption.id.toString())

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbProductOptionMatch = session.createYawnCriteria(DbBrandProductOptionMatchTable).uniqueResult()!!
            with(dbProductOptionMatch) {
                assertThat(faire_product_option.token.id).isEqualTo(faireProductOption.token)
                assertThat(pos_product_option).isNotNull()
                assertThat(pos_product_option!!.deleted).isTrue()
                assertThat(match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.UNMATCHED)
            }
        }
    }
}
