package com.faire.shop_integration.syncpos.shopify.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.castAs
import com.faire.persistence.get
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_TEMPLATE_SUFFIX_SYNC_261202
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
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

private const val PRODUCT_ID = 1L
private const val PREORDER_TEMPLATE_SUFFIX = "preorder"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyTemplateSuffixProductPullTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        migratorService.startService()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `a new product on a custom template saves its suffix`() {
        addProduct(templateSuffix = PREORDER_TEMPLATE_SUFFIX)

        brandsPosTester.runShopifyProductPullTasks()

        assertThat(findStoredTemplateSuffix(findPulledPosProductId()))
            .isEqualTo(StoredTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
    }

    @Test
    fun `no row is saved when the toggle is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_TEMPLATE_SUFFIX_SYNC_261202, false)
        addProduct(templateSuffix = PREORDER_TEMPLATE_SUFFIX)

        brandsPosTester.runShopifyProductPullTasks()

        assertThat(findStoredTemplateSuffix(findPulledPosProductId())).isNull()
    }

    private fun addProduct(templateSuffix: String?) {
        shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = PRODUCT_ID).copy(templateSuffix = templateSuffix),
        )
    }

    private fun findPosProductId(): Id<DbPosProduct>? {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.findByExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalIds = setOf(PRODUCT_ID.toString()),
            ).singleOrNull()?.id
        }
    }

    private fun findPulledPosProductId(): Id<DbPosProduct> {
        val posProductId = findPosProductId()
        assertThat(posProductId).describedAs("product pulled from Shopify").isNotNull()
        return posProductId!!
    }

    private fun findStoredTemplateSuffix(posProductId: Id<DbPosProduct>): StoredTemplateSuffix? {
        return transactor.callPrimaryReadOnly { session ->
            session.get<DbShopifyPosProductTemplateSuffix>(posProductId.castAs())?.let { dbTemplateSuffix ->
                StoredTemplateSuffix(dbTemplateSuffix.templateSuffix)
            }
        }
    }

    private data class StoredTemplateSuffix(val templateSuffix: String?)
}
