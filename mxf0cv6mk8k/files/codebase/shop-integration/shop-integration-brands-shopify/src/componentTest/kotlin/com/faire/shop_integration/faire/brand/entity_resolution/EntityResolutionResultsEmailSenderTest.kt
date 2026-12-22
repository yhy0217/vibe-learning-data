package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_RESULTS_EMAIL_261119
import com.faire.shop_integration.faire.brand.BrandLinkDefaultUserTokenQueries
import com.faire.shop_integration.link.brand.DbBrandLinkDefaultUserInfo
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionResultsEmailSenderTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var defaultUserInfoFactory: DbBrandLinkDefaultUserInfo.Factory

    @Inject
    private lateinit var internalOutgoingEmailServiceApi: FakeInternalOutgoingEmailServiceApi

    @Inject
    private lateinit var sender: EntityResolutionResultsEmailSender

    private lateinit var results: EntityResolutionResults

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        val brandLinkId = brandsPosTester.getBrandLinkId()
        internalOutgoingEmailServiceApi.reset()
        transactor.callPrimary { session ->
            defaultUserInfoFactory.createIfAbsent(session, brandLinkId, Token.generate())
        }
        results = EntityResolutionResults(
            brandToken = brandsPosTester.brandToken,
            brandLinkId = brandLinkId,
            requestToken = Token.generate(),
            shopifyStoreId = ShopifyStoreId.fromMerchantId("test-store"),
            linkedOptionCount = 3,
            pendingOptionCount = 2,
            importedOptionCount = 1,
        )
    }

    @Test
    fun `sends the email when there are pending links`() {
        assertThat(sender.send(results)).isEqualTo(EntityResolutionNudgeOutcome.Sent)
        assertThat(internalOutgoingEmailServiceApi.outgoingEmails).hasSize(1)
    }

    @Test
    fun `skips when the email toggle is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_RESULTS_EMAIL_261119, false)

        assertSkipped("ENABLE_SHOPIFY_ENTITY_RESOLUTION_RESULTS_EMAIL_261119 is off for this brand.")
    }

    @Test
    fun `skips when there are no pending links`() {
        results = results.copy(pendingOptionCount = 0)

        assertSkipped("No pending links to review.")
    }

    @Test
    fun `skips when the brand link has no default user`() {
        transactor.callPrimary { session ->
            session.delete(BrandLinkDefaultUserTokenQueries.findDefaultUserToken(session, results.brandLinkId)!!)
        }

        assertSkipped("Brand link has no default user.")
    }

    private fun assertSkipped(expectedReason: String) {
        assertThat(sender.send(results)).isEqualTo(EntityResolutionNudgeOutcome.Skipped(expectedReason))
        assertThat(internalOutgoingEmailServiceApi.outgoingEmails).isEmpty()
    }
}
