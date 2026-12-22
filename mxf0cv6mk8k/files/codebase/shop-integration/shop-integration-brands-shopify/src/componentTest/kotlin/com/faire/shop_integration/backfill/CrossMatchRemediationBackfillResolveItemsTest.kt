package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createWetRun
import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosProductPersistor
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Covers [CrossMatchRemediationBackfill.resolveItems] validation and resolution behavior, which
 * only needs a linked brand and POS product(s) - not a full cross-match (see
 * [CrossMatchRemediationBackfillTest] for the remediation pipeline itself, which requires the
 * simulated Shopify/POS sync pipeline).
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class CrossMatchRemediationBackfillResolveItemsTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var crossMatchRemediationBackfill: CrossMatchRemediationBackfill

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyDbPosProductPersistor: ShopifyDbPosProductPersistor

    @Inject
    private lateinit var clock: TestClock

    private val gson = Gson()

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `resolveItems respects deleteStaleProducts default when omitted from remediationItemsJson`() {
        val posProductId = createPosProduct(productId = 1)
        val survivorToken = Token.generate<PRODUCT>()
        val staleToken = Token.generate<PRODUCT>()
        val itemsJson = gson.toJson(
            listOf(
                mapOf(
                    "posProdId" to posProductId.id,
                    "survivorToken" to survivorToken.id,
                    "staleTokens" to listOf(staleToken.id),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val resolvedItems = crossMatchRemediationBackfill.resolveItems(
                session,
                brandsPosTester.posLinkToken!!.id,
                itemsJson,
            )
            assertThat(resolvedItems.values.single().deleteStaleProducts).isTrue()
        }
    }

    @Test
    fun `rejects remediationItemsJson where posProductId and posProductExternalId resolve to different POS products`() {
        val posProductId = createPosProduct(productId = 1)
        val otherPosProductId = createPosProduct(productId = 2)
        val otherPosProductExternalId = transactor.callPrimaryReadOnly { session -> session.load(otherPosProductId).external_id }
        val survivorToken = Token.generate<PRODUCT>()
        val staleToken = Token.generate<PRODUCT>()

        val itemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId.id,
                    posProductExternalId = otherPosProductExternalId,
                    survivorToken = survivorToken.id,
                    staleTokens = listOf(staleToken.id),
                ),
            ),
        )

        assertThatThrownBy {
            backfila.createWetRun<CrossMatchRemediationBackfill>(
                parameters = CrossMatchRemediationBackfill.Params(
                    posLinkToken = brandsPosTester.posLinkToken!!.id,
                    remediationItemsJson = itemsJson,
                    commitDeletes = false,
                ),
            ).execute()
        }.hasMessageContaining("resolve to different POS products")
    }

    @Test
    fun `rejects remediationItemsJson with duplicate posProductId entries`() {
        val posProductId = createPosProduct(productId = 1)
        val survivorToken = Token.generate<PRODUCT>()
        val staleToken = Token.generate<PRODUCT>()
        val duplicateItemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId.id,
                    survivorToken = survivorToken.id,
                    staleTokens = listOf(staleToken.id),
                ),
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = posProductId.id,
                    survivorToken = survivorToken.id,
                    staleTokens = listOf(staleToken.id),
                ),
            ),
        )

        assertThatThrownBy {
            backfila.createWetRun<CrossMatchRemediationBackfill>(
                parameters = CrossMatchRemediationBackfill.Params(
                    posLinkToken = brandsPosTester.posLinkToken!!.id,
                    remediationItemsJson = duplicateItemsJson,
                    commitDeletes = false,
                ),
            ).execute()
        }.hasMessageContaining("duplicate entries for posProductId")
    }

    @Test
    fun `rejects remediationItemsJson with posProductId that does not exist`() {
        val survivorToken = Token.generate<PRODUCT>()
        val staleToken = Token.generate<PRODUCT>()
        val bogusItemsJson = gson.toJson(
            listOf(
                CrossMatchRemediationBackfill.RemediationItemConfig(
                    posProdId = 999_999_999L,
                    survivorToken = survivorToken.id,
                    staleTokens = listOf(staleToken.id),
                ),
            ),
        )

        assertThatThrownBy {
            transactor.callPrimaryReadOnly { session ->
                crossMatchRemediationBackfill.resolveItems(
                    session,
                    brandsPosTester.posLinkToken!!.id,
                    bogusItemsJson,
                )
            }
        }.isIllegalStateException("No POS product found for posProductId 999999999")
    }

    private fun withUpdatedAtStamped(shopifyProduct: ShopifyProduct): ShopifyProduct {
        val updatedAt = clock.currentInstant().toString()
        return shopifyProduct.copy(
            updatedAt = updatedAt,
            variants = shopifyProduct.variants.map { it.copy(updatedAt = updatedAt) },
        )
    }

    private fun createPosProduct(productId: Long): Id<DbPosProduct> {
        return transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            shopifyDbPosProductPersistor.createProduct(
                session = session,
                dbPosLink = dbPosLink,
                shopifyProduct = withUpdatedAtStamped(TestShopifyProducts.buildValidShopifyProduct(productId = productId)),
                useCompareAtPriceIfMeetsCriteria = false,
            ).id
        }
    }
}
