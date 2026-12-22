package com.faire.test.shop_integration

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosProductPersistor
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val SHOPIFY_UPDATED_AT = "2026-01-01T00:00:00Z"
private const val DECOY_LOCATION_ID = "decoy-location"

/**
 * Seeds a brand that holds more than one active Shopify sales channel brand link. The product path refuses to create
 * a second active link for a brand, so these rows are written directly. The caller chooses each link's `updatedAt`,
 * because the brand-wide link pick orders by it. The persistence layer stamps `updatedAt` from the clock on insert,
 * so the clock is set to that time while the row is written.
 */
@Singleton
@TagProductArea(ProductArea.TEST)
internal class DecoyBrandLinkSeeder @Inject internal constructor(
    private val transactor: Transactor,
    private val shopifyAppLinker: ShopifyAppLinker,
    private val brandLinkFactory: DbBrandLink.Factory,
    private val clock: TestClock,
    private val shopifyDbPosProductPersistor: ShopifyDbPosProductPersistor,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) {
    fun seedActiveLink(
        brandToken: Token<BRAND>,
        shopifyStoreId: String,
        updatedAt: DateTime = clock.currentDateTime(),
    ): Token<RETAILER_POS_LINK> {
        shopifyAppLinker.installSalesChannelApp(shopifyStoreId)

        return atTime(updatedAt) {
            transactor.callPrimary { session ->
                val dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                    session,
                    ShopifyStoreId.fromMerchantId(shopifyStoreId),
                )!!
                brandLinkFactory.create(
                    session = session,
                    dbPosLink = dbPosLink,
                    dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                    importProductsToFaireAsPublished = false,
                )
                dbPosLink.token
            }
        }
    }

    fun brandLinkToken(posLinkToken: Token<RETAILER_POS_LINK>): Token<RETAILER_POS_BRAND_LINK> {
        return transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!.token
        }
    }

    fun markSetupFailed(posLinkToken: Token<RETAILER_POS_LINK>, updatedAt: DateTime = clock.currentDateTime()) {
        atTime(updatedAt) {
            transactor.callPrimary { session ->
                BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!.markSetupStageFailed()
            }
        }
    }

    fun seedMatchedPosProduct(
        posLinkToken: Token<RETAILER_POS_LINK>,
        faireProductOptionToken: Token<PRODUCT_OPTION>,
        externalProductId: Long,
        sku: String,
    ): Id<DbPosProduct> {
        val shopifyVariant = TestShopifyProducts.buildValidShopifyProductVariant(
            productId = externalProductId,
            index = 1,
            option1Value = "Color $externalProductId - 1",
            sku = sku,
        ).copy(updatedAt = SHOPIFY_UPDATED_AT)
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = externalProductId).copy(
            updatedAt = SHOPIFY_UPDATED_AT,
            variants = listOf(shopifyVariant),
        )
        return transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            if (!PosLocationQueries.existsByExternalId(session, dbBrandLink.pos_link.id, DECOY_LOCATION_ID)) {
                session.save(
                    DbPosLocation(posLinkId = dbBrandLink.pos_link.id, externalId = DECOY_LOCATION_ID, json = "{}")
                        .apply { currency = "USD" },
                )
            }
            val dbPosProduct = shopifyDbPosProductPersistor.createProduct(
                session = session,
                dbPosLink = dbBrandLink.pos_link,
                shopifyProduct = shopifyProduct,
                useCompareAtPriceIfMeetsCriteria = false,
            )
            val dbPosOption = PosProductOptionQueries.singleByExternalId(
                session,
                dbBrandLink.pos_link.id,
                shopifyVariant.id.toString(),
            )
            brandProductOptionMatcher.createOrUpdateMatches(
                session = session,
                dbBrandLink = dbBrandLink,
                dbOptionPairs = listOf(
                    FaireBrandProductOptionQueries.findByToken(session, faireProductOptionToken) to dbPosOption,
                ),
                matchSourceData = DbBrandProductOptionMatch.Factory.MatchSourceData.Simple(BrandMatchSource.MANUAL),
            )
            dbPosProduct.id
        }
    }

    fun completeOnboardingAndReleaseProductStatusSync(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            dbBrandLink.transitionIntegrationOnboardingStage(IntegrationOnboardingStage.PREFERENCES_SAVED)
            productAutoCreationAndStatusSyncReleaseHelper.recordReleaseStatusForNewBrandLink(session, dbBrandLink)
        }
    }

    fun enableOrderAndInventorySync(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            dbBrandLink.enablePushOrders(clock.currentInstant())
            dbBrandLink.enableInventorySync()
        }
    }

    fun moveToLinked(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            dbBrandLink.pos_link.advanceFromLinkingToLinkedState(clock.currentInstant())
            dbBrandLink.moveToLinkedState()
        }
    }

    fun movePosLinkToLinked(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            dbBrandLink.pos_link.advanceFromLinkingToLinkedState(clock.currentInstant())
        }
    }

    fun moveBrandLinkToLinkedWhilePosLinkStaysLinking(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!
            dbBrandLink.pos_link.advanceFromLinkingToLinkedState(clock.currentInstant())
            dbBrandLink.moveToLinkedState()
            dbBrandLink.pos_link.moveFromLinkedToLinkingState()
        }
    }

    fun moveToUnlinked(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)!!.moveToUnlinkedState()
        }
    }

    private fun <T> atTime(time: DateTime, block: () -> T): T {
        val originalNow = clock.currentDateTime()
        clock.setNow(time)
        try {
            return block()
        } finally {
            clock.setNow(originalNow)
        }
    }

    companion object {
        const val SECOND_TEST_SHOP_ID = "shopify-second-test-store"
    }
}
