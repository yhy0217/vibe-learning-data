package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.shop_integration.AdminPosProduct
import com.faire.shop_integration.faire.brand.admin.AdminGetBrandPosProductDetailsAction
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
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

/**
 * Field-mapping, not-found, and deleted-option-filtering coverage for [AdminGetBrandPosProductDetailsAction] lives
 * in the component test for its delegate, `AdminBrandPosProductsServiceTest`. This class keeps only the minimum
 * viable integration coverage proving the action correctly scopes the request and delegates to that service.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal class AdminGetBrandPosProductDetailsActionTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var adminGetBrandPosProductDetailsAction: AdminGetBrandPosProductDetailsAction

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `get pos product details delegates to the admin service within the request-scoped brand link`() {
        seedPosProduct(externalId = "123", name = "Product Title")

        val posProduct = getPosProductDetails(brandToken = brandToken, externalId = "123")

        assertThat(posProduct.externalId).isEqualTo("123")
        assertThat(posProduct.name).isEqualTo("Product Title")
    }

    private fun seedPosProduct(externalId: String, name: String) {
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val dbPosProduct = DbPosProduct(dbPosLink, externalId).apply {
                this.name = name
                status = "active"
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            }
            session.save(dbPosProduct)
        }
    }

    private fun getPosProductDetails(
        brandToken: Token<BRAND>,
        externalId: String,
        onlyIncludeDeleted: Boolean = false,
    ): AdminPosProduct {
        return adminGetBrandPosProductDetailsAction.getPosProductDetails(
            brandToken = brandToken,
            externalId = externalId,
            onlyIncludeDeleted = onlyIncludeDeleted,
        ).posProduct!!
    }
}
