package com.faire.shop_integration.link

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.BrandLinkSetupStage
import com.faire.shop_integration.exception.UnlinkedStateException
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class DbBrandLinkTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShopifyLinkBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = brandShopifyLinkBuilder.get().buildBrandTester()
    }

    @Test
    fun `assert that advanceSetupStage only allows linked brands to advance`() {
        val brandLinkId = brandsPosTester.getBrandLinkId()

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertDoesNotThrow {
                dbBrandLink.advanceSetupStage(BrandLinkSetupStage.STARTED)
            }
        }

        brandsPosTester.unlinkPos()
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.UNLINKED)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)
            assertThrows<UnlinkedStateException> {
                dbBrandLink.advanceSetupStage(BrandLinkSetupStage.STARTED)
            }
        }
    }
}
