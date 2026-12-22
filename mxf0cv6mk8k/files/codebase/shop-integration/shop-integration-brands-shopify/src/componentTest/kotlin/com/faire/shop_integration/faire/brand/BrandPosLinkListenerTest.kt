package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinker
import com.faire.shop_integration.syncpos.common.LinkCapability
import com.faire.shop_integration.syncpos.common.UnlinkReason
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.TestBrandsShopifyModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

private const val SHOPIFY_MERCHANT_ID = "fake-shopify-id"
private const val OTHER_SHOPIFY_MERCHANT_ID = "other-fake-shopify-id"
private const val SKIP_LOG_PREFIX = "Skipping recovered access relink"
private val REFRESH_TOKEN_EXPIRES_AT = Instant.parse("2027-01-01T00:00:00Z")

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandPosLinkListenerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var brandPosLinkListener: BrandPosLinkListener

    @Test
    fun `relinks the single unlinked brand link`() {
        val posLinkToken = createUnlinkedShopifyPosLink()
        val brandToken = testSetupHelper.createBrand()
        createUnlinkedBrandLink(posLinkToken, brandToken)

        brandPosLinkListener.onPosLinkRecoveredAccessDetected(posLinkToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(brandLinkStateOf(session, posLinkToken, brandToken)).isEqualTo(BrandLinkState.LINKING)
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `does not relink when more than one brand link is relinkable`() {
        val posLinkToken = createUnlinkedShopifyPosLink()
        val firstBrandToken = testSetupHelper.createBrand()
        val secondBrandToken = testSetupHelper.createBrand()
        createUnlinkedBrandLink(posLinkToken, firstBrandToken)
        createUnlinkedBrandLink(posLinkToken, secondBrandToken)

        brandPosLinkListener.onPosLinkRecoveredAccessDetected(posLinkToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(brandLinkStateOf(session, posLinkToken, firstBrandToken)).isEqualTo(BrandLinkState.UNLINKED)
            assertThat(brandLinkStateOf(session, posLinkToken, secondBrandToken)).isEqualTo(BrandLinkState.UNLINKED)
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.UNLINKED)
        }
        assertThat(TestWarningAppender.takeEntries().map { it.message }).anyMatch {
            it.startsWith(SKIP_LOG_PREFIX)
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `does not warn when there are no unlinked brand links`() {
        val posLinkToken = createUnlinkedShopifyPosLink()

        brandPosLinkListener.onPosLinkRecoveredAccessDetected(posLinkToken)

        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.UNLINKED)
        }
        assertThat(TestWarningAppender.takeEntries().map { it.message }).noneMatch {
            it.startsWith(SKIP_LOG_PREFIX)
        }
    }

    @Test
    fun `relinks the only brand that is not already linked to another store`() {
        val posLinkToken = createUnlinkedShopifyPosLink()
        val availableBrandToken = testSetupHelper.createBrand()
        val busyBrandToken = testSetupHelper.createBrand()
        createUnlinkedBrandLink(posLinkToken, availableBrandToken)
        createUnlinkedBrandLink(posLinkToken, busyBrandToken)

        val otherPosLinkToken = createShopifyPosLink(OTHER_SHOPIFY_MERCHANT_ID)
        createActiveBrandLink(otherPosLinkToken, busyBrandToken)

        brandPosLinkListener.onPosLinkRecoveredAccessDetected(posLinkToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(brandLinkStateOf(session, posLinkToken, availableBrandToken))
                .isEqualTo(BrandLinkState.LINKING)
            assertThat(brandLinkStateOf(session, posLinkToken, busyBrandToken))
                .isEqualTo(BrandLinkState.UNLINKED)
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
        }
    }

    @Test
    fun `does not relink a brand that is blacklisted from being active`() {
        val posLinkToken = createUnlinkedShopifyPosLink()
        val brandToken = testSetupHelper.createBrand()
        createUnlinkedBrandLink(posLinkToken, brandToken)
        testSetupHelper.publishBrandBlacklistEvent(brandToken)

        brandPosLinkListener.onPosLinkRecoveredAccessDetected(posLinkToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(brandLinkStateOf(session, posLinkToken, brandToken)).isEqualTo(BrandLinkState.UNLINKED)
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.UNLINKED)
        }
    }

    @Test
    fun `keeps refresh token expiry on relink`() {
        val posLinkToken = createUnlinkedShopifyPosLink(refreshTokenExpiresAt = REFRESH_TOKEN_EXPIRES_AT)
        createUnlinkedBrandLink(posLinkToken, testSetupHelper.createBrand())

        brandPosLinkListener.onPosLinkRecoveredAccessDetected(posLinkToken)

        transactor.callPrimaryReadOnly { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            assertThat(dbPosLink.linkState).isEqualTo(PosLinkState.LINKING)
            assertThat(dbPosLink.posAccessRefreshTokenExpiresAt).isEqualTo(REFRESH_TOKEN_EXPIRES_AT)
        }
    }

    private fun brandLinkStateOf(
        session: ReadSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
        brandToken: Token<BRAND>,
    ): BrandLinkState {
        return BrandLinkQueries.findByPosLinkTokenAndBrandToken(
            session = session,
            posLinkToken = posLinkToken,
            brandToken = brandToken,
        )!!.linkState
    }

    private fun createShopifyPosLink(
        merchantId: String,
        refreshTokenExpiresAt: Instant? = null,
    ): Token<RETAILER_POS_LINK> {
        return transactor.callPrimary { session ->
            posLinker.createLink(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = merchantId,
                    accessToken = "access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = refreshTokenExpiresAt?.let { "refresh-token" },
                    accessRefreshTokenExpiresAt = refreshTokenExpiresAt,
                    abilities = setOf<LinkCapability>(),
                    appInstalledAt = null,
                ),
            ).token
        }
    }

    private fun createUnlinkedShopifyPosLink(refreshTokenExpiresAt: Instant? = null): Token<RETAILER_POS_LINK> {
        val posLinkToken = createShopifyPosLink(SHOPIFY_MERCHANT_ID, refreshTokenExpiresAt)
        posLinker.unlink(posLinkToken = posLinkToken, reason = UnlinkReason.TEMPORARY_AUTHENTICATION_FAILURE)
        return posLinkToken
    }

    private fun createUnlinkedBrandLink(posLinkToken: Token<RETAILER_POS_LINK>, brandToken: Token<BRAND>) {
        createBrandLink(posLinkToken, brandToken, unlinked = true)
    }

    private fun createActiveBrandLink(posLinkToken: Token<RETAILER_POS_LINK>, brandToken: Token<BRAND>) {
        createBrandLink(posLinkToken, brandToken, unlinked = false)
    }

    private fun createBrandLink(
        posLinkToken: Token<RETAILER_POS_LINK>,
        brandToken: Token<BRAND>,
        unlinked: Boolean,
    ) {
        transactor.callPrimary { session ->
            val dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false)
            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = dbPosLink,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            if (unlinked) {
                dbBrandLink.moveToUnlinkedState()
            }
            session.save(dbBrandLink)
        }
    }
}
