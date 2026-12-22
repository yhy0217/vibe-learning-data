package com.faire.shop_integration.link.internal

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyRequest
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse.TemporaryPosLinkKeyValidationResult.ALREADY_LINKED
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse.TemporaryPosLinkKeyValidationResult.EMPTY_REQUEST
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse.TemporaryPosLinkKeyValidationResult.NO_POS_LINK_FOUND
import com.faire.retailers.pos.internal.ValidateTemporaryPosLinkKeyResponse.TemporaryPosLinkKeyValidationResult.VALID
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.link.brand.TemporaryPosLinkKeyCache
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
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
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class InternalRetailerPosValidateTemporaryPosLinkBlockingServerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var internalRetailerPosValidateTemporaryPosLinkKeyBlockingServer:
        InternalRetailerPosValidateTemporaryPosLinkKeyBlockingServer

    @Inject
    private lateinit var temporaryPosLinkKeyCache: TemporaryPosLinkKeyCache

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("shopify-test-store")
            .completeIntegrationOnboarding()
            .buildBrandTester()
    }

    @Test
    fun `empty temporary pos link key will return EMPTY_REQUEST`() {
        val response = directlyCallValidateTemporaryPosLinkKey(null)
        assertThat(response.posLinkKeyVerificationResult).isEqualTo(EMPTY_REQUEST)
    }

    @Test
    fun `invalid temporary pos link key will return NO_POS_LINK_FOUND`() {
        val response = directlyCallValidateTemporaryPosLinkKey("tempPosKey_001")
        assertThat(response.posLinkKeyVerificationResult).isEqualTo(NO_POS_LINK_FOUND)
    }

    @Test
    fun `expired temporary pos link key will return NO_POS_LINK_FOUND`() {
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findActivePosLink(session, ShopifyStoreId.fromMerchantId("shopify-test-store"))!!.token
        }
        val tempKey = temporaryPosLinkKeyCache.generateTemporaryPosLinkKey(posLinkToken)

        clock.advance(3, TimeUnit.HOURS)

        val response = directlyCallValidateTemporaryPosLinkKey(tempKey)
        assertThat(response.posLinkKeyVerificationResult).isEqualTo(NO_POS_LINK_FOUND)
    }

    @Test
    fun `valid temporary pos link key will return VALID`() {
        val posLinkToken = transactor.callPrimaryReadOnly { session ->
            ShopifySalesChannelPosLinkQueries.findActivePosLink(session, ShopifyStoreId.fromMerchantId("shopify-test-store"))!!.token
        }
        val tempKey = temporaryPosLinkKeyCache.generateTemporaryPosLinkKey(posLinkToken)

        val response = directlyCallValidateTemporaryPosLinkKey(tempKey)
        assertThat(response.posLinkKeyVerificationResult).isEqualTo(VALID)
    }

    @Test
    fun `validation with linked application will return ALREADY_LINKED`() {
        val tempKey = transactor.callPrimary { session ->
            val posLink = ShopifySalesChannelPosLinkQueries.findActivePosLink(session, ShopifyStoreId.fromMerchantId("shopify-test-store"))!!
            brandInboundApplicationLinkFactory.create(session, applicationToken = "bia_001".toToken(), dbPosLink = posLink)
            temporaryPosLinkKeyCache.generateTemporaryPosLinkKey(posLink.token)
        }

        val response = directlyCallValidateTemporaryPosLinkKey(tempKey)
        assertThat(response.posLinkKeyVerificationResult).isEqualTo(ALREADY_LINKED)
    }

    private fun directlyCallValidateTemporaryPosLinkKey(
        temporaryPosLinkKey: String?,
    ): ValidateTemporaryPosLinkKeyResponse {
        return internalRetailerPosValidateTemporaryPosLinkKeyBlockingServer.ValidateTemporaryPosLinkKey(
            ValidateTemporaryPosLinkKeyRequest(
                temporaryPosLinkKey = temporaryPosLinkKey,
            ),
        )
    }
}
