package com.faire.shop_integration.link.brand

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_BRAND_SHOPIFY_IMPORT_RULE_DEFAULTS_261116
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.BrandLinkDefaultUserTokenQueries
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleConditionType
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleField
import com.faire.shop_integration.faire.brand.catalog.import_rules.PosBrandImportRuleQueries
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosLinker
import com.faire.shop_integration.syncpos.common.UnlinkReason
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.ShopifySalesChannelPosLinkQueries
import com.faire.shop_integration.util.TestSetupHelper
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private val DEFAULT_SHOPIFY_STORE_ID = ShopifyStoreId.fromMerchantId(DEFAULT_TEST_SHOP_ID)
private const val BLACKLISTED_BRAND_MESSAGE =
    "The Faire brand is not eligible to connect to Faire Shopify integration."

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class BrandLinkManagerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandLinkManager: BrandLinkManager

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinker: PosLinker

    @Inject
    private lateinit var shopifyBrandOAuthService: ShopifyBrandOAuthService

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var brandInboundApplicationLinkFactory: DbBrandInboundApplicationLink.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken: Token<BRAND> = Token.generate()
    private val userToken: Token<USER> = Token.generate()

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `Cannot link brand if pos link is unlinked and no live sibling exists`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        unlinkPointerPosLink()

        assertThatThrownBy {
            brandLinkManager.linkBrandToShopifySalesChannelPosLink(
                brandToken = brandToken,
                shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
                userToken = userToken,
            )
        }.isBadRequest("Faire Sales Channel App is installed but the Shopify store link is inactive.")

        assertThat(TestErrorAppender.takeEntries()).isEmpty()
        val warnMessage = TestWarningAppender.takeEntries().map { it.message }.single {
            it.startsWith("Shopify sales channel pos link is not active.")
        }
        assertThat(warnMessage)
            .contains("[merchantId=${DEFAULT_SHOPIFY_STORE_ID.merchantId}]")
            .contains("[linkState=UNLINKED]")
            .contains("[unlinkReason=")
            .contains("[posLinkId=")
    }

    @Test
    fun `links against the live sibling when pointer is unlinked`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        unlinkPointerPosLink()
        val liveSiblingPosLinkToken = createLiveSiblingPosLink()

        val posLinkToken = brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
            userToken = userToken,
        )

        assertThat(posLinkToken).isEqualTo(liveSiblingPosLinkToken)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findByPosLinkTokenAndBrandToken(
                session = session,
                posLinkToken = liveSiblingPosLinkToken,
                brandToken = brandToken,
            )!!
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKING)
            val dbLiveSiblingPosLink =
                PosLinkQueries.findByToken(session, liveSiblingPosLinkToken, excludeUnlinked = false)
            assertThat(dbLiveSiblingPosLink.linkState).isEqualTo(PosLinkState.LINKING)
        }
    }

    @Test
    fun `keeps a live sibling LINKED when its brand link is already active`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        unlinkPointerPosLink()
        val liveSiblingPosLinkToken = createLiveSiblingPosLink()
        createLinkedBrandLink(liveSiblingPosLinkToken)

        val posLinkToken = brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
            userToken = userToken,
        )

        assertThat(posLinkToken).isEqualTo(liveSiblingPosLinkToken)
        transactor.callPrimaryReadOnly { session ->
            val dbLiveSiblingPosLink =
                PosLinkQueries.findByToken(session, liveSiblingPosLinkToken, excludeUnlinked = false)
            assertThat(dbLiveSiblingPosLink.linkState).isEqualTo(PosLinkState.LINKED)
            val dbBrandLink = BrandLinkQueries.findByPosLinkTokenAndBrandToken(
                session = session,
                posLinkToken = liveSiblingPosLinkToken,
                brandToken = brandToken,
            )!!
            assertThat(dbBrandLink.linkState).isEqualTo(BrandLinkState.LINKED)
        }
    }

    @Test
    fun `unlinks the inbound application from the unlinked pointer when linking against the live sibling`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        val pointerPosLinkToken = createInboundApplicationLinkOnPointer()
        unlinkPointerPosLink()
        val liveSiblingPosLinkToken = createLiveSiblingPosLink()

        brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
            userToken = userToken,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(
                    session = session,
                    posLinkToken = pointerPosLinkToken,
                ),
            ).isNull()
            assertThat(
                BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(
                    session = session,
                    posLinkToken = liveSiblingPosLinkToken,
                ),
            ).isNull()
        }
    }

    @Test
    fun `linking an existing brand link recreates a missing default user token`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        val brandLinkId = createBrandLinkWithoutDefaultUserInfo()

        brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
            userToken = userToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbDefaultUserInfo = BrandLinkDefaultUserTokenQueries.findDefaultUserToken(session, brandLinkId)!!
            assertThat(dbDefaultUserInfo.userToken).isEqualTo(userToken)
        }
    }

    @Test
    fun `cannot link a brand that is blacklisted from being active`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        testSetupHelper.publishBrandBlacklistEvent(brandToken)

        assertThatThrownBy {
            brandLinkManager.linkBrandToShopifySalesChannelPosLink(
                brandToken = brandToken,
                shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
                userToken = userToken,
            )
        }.isBadRequest(BLACKLISTED_BRAND_MESSAGE)

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandLinkQueries.findAllActiveByBrandToken(session, brandToken)).isEmpty()
        }
    }

    @Test
    fun `cannot relink an existing brand link for a brand that is blacklisted from being active`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        val brandLinkId = createUnlinkedBrandLink()
        testSetupHelper.publishBrandBlacklistEvent(brandToken)

        assertThatThrownBy {
            brandLinkManager.linkBrandToShopifySalesChannelPosLink(
                brandToken = brandToken,
                shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
                userToken = userToken,
            )
        }.isBadRequest(BLACKLISTED_BRAND_MESSAGE)

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.load(brandLinkId).linkState).isEqualTo(BrandLinkState.UNLINKED)
        }
    }

    @Test
    fun `links a brand once it is removed from the blacklist`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        val blacklistToken = testSetupHelper.publishBrandBlacklistEvent(brandToken, version = 1L)
        testSetupHelper.publishBrandBlacklistEvent(
            brandToken = brandToken,
            deleted = true,
            blacklistToken = blacklistToken,
            version = 2L,
        )

        brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
            userToken = userToken,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandLinkQueries.findAllActiveByBrandToken(session, brandToken)).hasSize(1)
        }
    }

    @Test
    fun `linking a new brand link creates import rule defaults when the toggle is on`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_IMPORT_RULE_DEFAULTS_261116, true)
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)

        linkBrand()

        assertThat(liveImportRules()).containsExactlyInAnyOrder(
            LiveImportRule(ImportRuleField.MIN_ORDER_QUANTITY, ImportRuleConditionType.DEFAULT, 0, "1"),
            LiveImportRule(ImportRuleField.CASE_PACK_SIZE, ImportRuleConditionType.DEFAULT, 0, "1"),
        )
    }

    @Test
    fun `linking a new brand link creates no import rules when the toggle is off`() {
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)

        linkBrand()

        assertThat(liveImportRules()).isEmpty()
    }

    @Test
    fun `relinking an existing brand link creates no import rules when the toggle is on`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_IMPORT_RULE_DEFAULTS_261116, true)
        testSetupHelper.createBrand(brandToken = brandToken)
        shopifyAppLinker.installSalesChannelApp(DEFAULT_TEST_SHOP_ID)
        createUnlinkedBrandLink()

        linkBrand()

        assertThat(liveImportRules()).isEmpty()
    }

    private fun linkBrand() {
        brandLinkManager.linkBrandToShopifySalesChannelPosLink(
            brandToken = brandToken,
            shopifyStoreId = DEFAULT_SHOPIFY_STORE_ID,
            userToken = userToken,
        )
    }

    private fun liveImportRules(): List<LiveImportRule> {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)!!
            PosBrandImportRuleQueries.findActiveByBrandLinkId(session, dbBrandLink.id).map {
                LiveImportRule(it.faireFieldName, it.conditionType, it.position, it.faireFieldValue)
            }
        }
    }

    private fun createUnlinkedBrandLink(): Id<DbBrandLink> {
        val brandLinkId = createBrandLinkWithoutDefaultUserInfo()
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.moveToUnlinkedState()
            session.save(dbBrandLink)
        }
        return brandLinkId
    }

    private fun createBrandLinkWithoutDefaultUserInfo(): Id<DbBrandLink> {
        return transactor.callPrimary { session ->
            brandLinkFactory.create(
                session = session,
                dbPosLink = ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(
                    session,
                    DEFAULT_SHOPIFY_STORE_ID,
                )!!,
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            ).id
        }
    }

    private fun createInboundApplicationLinkOnPointer(): Token<RETAILER_POS_LINK> {
        return transactor.callPrimary { session ->
            val dbPointerPosLink =
                ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, DEFAULT_SHOPIFY_STORE_ID)!!
            brandInboundApplicationLinkFactory.create(
                session = session,
                dbPosLink = dbPointerPosLink,
                applicationToken = Token.generate(),
            )
            dbPointerPosLink.token
        }
    }

    private fun createLinkedBrandLink(posLinkToken: Token<RETAILER_POS_LINK>) {
        transactor.callPrimary { session ->
            val dbBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = PosLinkQueries.findByToken(session, posLinkToken, excludeUnlinked = false),
                dbFaireBrand = FaireBrandQueries.findByToken(session, brandToken),
                importProductsToFaireAsPublished = false,
            )
            dbBrandLink.moveToLinkedState()
            session.save(dbBrandLink)
        }
    }

    private fun unlinkPointerPosLink() {
        val pointerPosLinkToken = transactor.callPrimary { session ->
            ShopifySalesChannelPosLinkQueries.findShopifySalesChannelPosLink(session, DEFAULT_SHOPIFY_STORE_ID)!!.token
        }
        posLinker.unlink(posLinkToken = pointerPosLinkToken, reason = UnlinkReason.UNLINKED_BY_USER)
    }

    private fun createLiveSiblingPosLink(): Token<RETAILER_POS_LINK> {
        return transactor.callPrimary { session ->
            val dbLiveSiblingPosLink = posLinker.createLink(
                session = session,
                posType = RetailerPosType.SHOPIFY,
                linkingData = LinkingData(
                    source = SHOPIFY_SALES_CHANNEL_BRAND,
                    merchantId = DEFAULT_TEST_SHOP_ID,
                    accessToken = "live-sibling-access-token",
                    accessTokenExpiresAt = null,
                    accessRefreshToken = null,
                    abilities = shopifyBrandOAuthService.getDefaultShopifySalesChannelLinkCapabilities(),
                    appInstalledAt = clock.currentInstant(),
                ),
            )
            posLinker.advanceStateFromLinkingToLinked(session, dbLiveSiblingPosLink)
            dbLiveSiblingPosLink.token
        }
    }

    private data class LiveImportRule(
        val field: ImportRuleField,
        val conditionType: ImportRuleConditionType,
        val position: Int,
        val fieldValue: String,
    )
}
