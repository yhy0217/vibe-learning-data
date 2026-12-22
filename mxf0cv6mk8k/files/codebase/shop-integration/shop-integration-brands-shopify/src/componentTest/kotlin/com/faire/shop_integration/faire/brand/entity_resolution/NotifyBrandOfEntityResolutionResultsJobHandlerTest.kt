package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.USER
import com.faire.common.fromJson
import com.faire.core.env.ConfigVars
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.email.EmailTemplate
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.retailers.internal_service.BrandShopifyEntityResolutionResultsReady
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkDefaultUserInfo
import com.faire.shop_integration.pos.shopify.ShopifyApiKeyProvider
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val LINKED_OPTION_COUNT = 3
private const val PENDING_OPTION_COUNT = 2
private const val IMPORTED_OPTION_COUNT = 1
private const val SALES_CHANNEL_APP_KEY = "sales-channel-app-key"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class NotifyBrandOfEntityResolutionResultsJobHandlerTest {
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
    private lateinit var requestFactory: DbBrandEntityResolutionRequest.Factory

    @Inject
    private lateinit var requestStateFactory: DbBrandEntityResolutionRequestState.Factory

    @Inject
    private lateinit var defaultUserInfoFactory: DbBrandLinkDefaultUserInfo.Factory

    @Inject
    private lateinit var internalOutgoingEmailServiceApi: FakeInternalOutgoingEmailServiceApi

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var shopifyApiKeyProvider: ShopifyApiKeyProvider

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var handler: NotifyBrandOfEntityResolutionResultsJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkId: Id<DbBrandLink>
    private lateinit var brandLinkToken: Token<RETAILER_POS_BRAND_LINK>
    private lateinit var requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>
    private lateinit var merchantId: String
    private lateinit var userToken: Token<USER>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
        brandLinkToken = brandsPosTester.brandLinkToken!!
        internalOutgoingEmailServiceApi.reset()
        configVars.overrideConfigValue(
            shopifyApiKeyProvider.getSalesChannelAppApiKeys().publicKey,
            SALES_CHANNEL_APP_KEY,
        )
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            merchantId = dbBrandLink.pos_link.merchantId!!
            userToken = defaultUserInfoFactory.createIfAbsent(session, brandLinkId, Token.generate()).userToken
            val dbRequest = requestFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                scheduledAt = DateTime(2026, 11, 19, 9, 30, DateTimeZone.UTC),
                shopifyOptionCount = 0,
                faireOptionCount = 0,
            )
            val dbState = requestStateFactory.create(session, dbRequest)
            dbState.status = BrandEntityResolutionRequestStatus.DONE
            dbState.matchedOptionCount = LINKED_OPTION_COUNT
            dbState.pendingOptionCount = PENDING_OPTION_COUNT
            dbState.importedOptionCount = IMPORTED_OPTION_COUNT
            session.update(dbState)
            requestToken = dbRequest.token
        }
    }

    @Test
    fun `sends the results email to the brand's default user`() {
        val jobRun = handle()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(jobRun.message).isEqualTo("Results email sent")
        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()
        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_SHOPIFY_ENTITY_RESOLUTION_RESULTS_READY.name)
            assertThat(toUserToken).isEqualTo(userToken.id)
            assertThat(idempotenceToken)
                .isEqualTo("${requestToken.id}:BRAND_SHOPIFY_ENTITY_RESOLUTION_RESULTS_READY")
            assertThat(intendedEmailRecipients.map { it.userToken }).containsExactly(userToken.id)
        }
        assertThat(gson.fromJson<BrandShopifyEntityResolutionResultsReady>(email.data_!!)).isEqualTo(
            BrandShopifyEntityResolutionResultsReady(
                brandToken = brandsPosTester.brandToken.id,
                requestToken = requestToken.id,
                linkedOptionCount = LINKED_OPTION_COUNT,
                pendingOptionCount = PENDING_OPTION_COUNT,
                importedOptionCount = IMPORTED_OPTION_COUNT,
                shopifyStoreDomain = "$merchantId.myshopify.com",
                linkingUrl = "https://$merchantId.myshopify.com/admin/apps/$SALES_CHANNEL_APP_KEY/products?state=unlinked",
            ),
        )
    }

    @Test
    fun `skips when the request is not done`() {
        updateStatus(BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED)

        assertSkipped("Entity resolution request is ENTITY_RESOLUTION_COMPLETED, not DONE.")
    }

    @Test
    fun `skips when the matching toggle is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106, false)

        assertSkipped("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand.")
    }

    @Test
    fun `skips when the brand link is not linked`() {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandLinkId)
            dbBrandLink.moveToUnlinkedState()
            session.update(dbBrandLink)
        }

        assertSkipped("Brand link is UNLINKED, not LINKED.")
    }

    private fun assertSkipped(expectedMessage: String) {
        val jobRun = handle()

        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo(expectedMessage)
        }
        assertThat(internalOutgoingEmailServiceApi.outgoingEmails).isEmpty()
    }

    private fun updateStatus(status: BrandEntityResolutionRequestStatus) {
        transactor.callPrimary { session ->
            val dbState = BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, requestToken)!!
            dbState.status = status
            session.update(dbState)
        }
    }

    private fun handle(): JobRun {
        return handler.handle(
            NotifyBrandOfEntityResolutionResultsJob(brandLinkToken = brandLinkToken, requestToken = requestToken),
        )
    }
}
