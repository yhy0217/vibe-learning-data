package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.TestClock
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Arm
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Selected
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.DISABLED
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.POS_LINKED
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.Suppressed
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.products.AdminDelistedProductEvent
import com.faire.proto.data.OrderItem
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.recommendations.data_providers.CrEarlyCandidates
import com.faire.recommendations.data_providers.CrEarlyCandidatesDynamoBackedDataProvider
import com.faire.recommendations.data_providers.CrEarlyProduct
import com.faire.settings.SettingsMutator
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksSelectionProducerGraphTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var crEarlyCandidatesProvider: CrEarlyCandidatesDynamoBackedDataProvider

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var inferencePipelineServiceClient: FakeInferencePipelineServiceClient

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var graph: CriticalRestocksSelectionProducerGraphImplementation

    @Inject
    private lateinit var feedGraph: CriticalRestocksFeedSelectionProducerGraphImplementation

    private val retailerToken = Token.generate<RETAILER>()

    @BeforeEach
    fun setUp() {
        faireDynamoDBClient.createTableForProvider(crEarlyCandidatesProvider)
    }

    @Test
    fun `a retailer gets its early products ranked then backfill, without delisted or stale ones`() {
        val now = clock.currentDateTime()
        val brandToken = testSetupHelper.createBrand().token
        val brandByProduct = alternatingBrandProducts(brandToken)
        val products = brandByProduct.keys.toList()
        val delisted = testSetupHelper.createProductForBrand(brandToken).token
        val backfill = testSetupHelper.createProductForBrand(brandToken).token
        val delistedBackfill = testSetupHelper.createProductForBrand(brandToken).token
        val inCart = testSetupHelper.createProductForBrand(brandToken).token
        val checkedOut = testSetupHelper.createProductForBrand(brandToken).token
        val staleBackfill = testSetupHelper.createProductForBrand(brandToken).token
        for ((product, brand) in brandByProduct) {
            order(product, brand)
        }
        for (product in listOf(delisted, backfill, delistedBackfill, inCart, checkedOut)) {
            order(product, brandToken)
        }
        order(staleBackfill, brandToken, orderedAt = now.minusMonths(13))
        val dueFinals = products.mapIndexed { index, product -> product to 0.3 - index * 0.01 } +
            listOf(
                delisted to 0.9,
                inCart to 0.8,
                checkedOut to 0.05,
                backfill to 0.1,
                delistedBackfill to 0.12,
                staleBackfill to 0.11,
            )
        crEarlyCandidatesProvider.putItem(
            retailerToken,
            CrEarlyCandidates(
                products = dueFinals.associate { (product, dueFinal) ->
                    product to CrEarlyProduct(brandByProduct[product] ?: brandToken, dueFinal)
                },
                brands = mapOf(),
                computedAt = now.minusHours(6),
            ),
        )
        delist(brandToken, delisted)
        delist(brandToken, delistedBackfill)
        testSetupHelper.createRetailer(token = retailerToken)
        streamingFeatureStoreServiceClient.setCartedProducts(
            listOf(carted(inCart), carted(checkedOut, isCheckedOut = true)),
        )

        val selection = graph.produces(context(FakeRetailerSessionData(retailerToken = retailerToken))) as Selected

        assertThat(selection.arm).isEqualTo(Arm.TREATMENT)
        assertThat(selection.products.map { it.productToken }).isEqualTo(products + backfill + checkedOut)
    }

    @Test
    fun `a pos-linked retailer with due products is suppressed`() {
        val now = clock.currentDateTime()
        val brandToken = testSetupHelper.createBrand().token
        val products = List(7) { testSetupHelper.createProductForBrand(brandToken).token }
        for (product in products) {
            order(product, brandToken)
        }
        crEarlyCandidatesProvider.putItem(
            retailerToken,
            CrEarlyCandidates(
                products = products.mapIndexed { index, product ->
                    product to CrEarlyProduct(brandToken, 0.3 - index * 0.01)
                }.toMap(),
                brands = mapOf(),
                computedAt = now.minusHours(6),
            ),
        )
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createRetailerPosLink(retailerToken, RetailerPosType.SQUARE)

        val selection = graph.produces(context(FakeRetailerSessionData(retailerToken = retailerToken)))

        assertThat(selection).isEqualTo(Suppressed(POS_LINKED))
    }

    @Test
    fun `a disabled feature is suppressed as disabled even for a pos-linked retailer`() {
        settingsMutator.writeSingleValue(HOMEPAGE_CRITICAL_RESTOCKS_ENABLED_261014, false)
        testSetupHelper.createRetailer(token = retailerToken)
        testSetupHelper.createRetailerPosLink(retailerToken, RetailerPosType.SQUARE)

        val selection = graph.produces(context(FakeRetailerSessionData(retailerToken = retailerToken)))

        assertThat(selection).isEqualTo(Suppressed(DISABLED))
    }

    @Test
    fun `dlv2 scores from the inference pipeline order the selection`() {
        val now = clock.currentDateTime()
        val retailerUser = retailerUserTesterFactory.create()
        val brandByProduct = alternatingBrandProducts(testSetupHelper.createBrand().token)
        val products = brandByProduct.keys.toList()
        for ((product, brand) in brandByProduct) {
            order(product, brand, retailer = retailerUser.token)
        }
        crEarlyCandidatesProvider.putItem(
            retailerUser.token,
            CrEarlyCandidates(
                products = products.mapIndexed { index, product ->
                    product to CrEarlyProduct(brandByProduct.getValue(product), 0.3 - index * 0.01)
                }.toMap(),
                brands = mapOf(),
                computedAt = now.minusHours(6),
            ),
        )
        inferencePipelineServiceClient.productScores = {
            products.mapIndexed { index, product -> product to index * 0.1 }.toMap()
        }

        val selection = retailerUser.inSession {
            graph.produces(
                context(FakeRetailerSessionData(retailerToken = retailerUser.token), requestId = "request-id"),
            )
        } as Selected

        assertThat(selection.products.map { it.productToken }).isEqualTo(products.reversed())
    }

    @Test
    fun `the feed reuses the homepage's dlv2 scores without calling the inference pipeline`() {
        val retailerUser = retailerUserTesterFactory.create()
        val products = dueCandidates(retailerUser.token)
        inferencePipelineServiceClient.productScores = {
            products.mapIndexed { index, product -> product to index * 0.1 }.toMap()
        }
        val session = FakeRetailerSessionData(retailerToken = retailerUser.token)
        retailerUser.inSession { graph.produces(context(session, requestId = "home-request-id")) }
        inferencePipelineServiceClient.productScores = { error("the feed must not call the inference pipeline") }

        val feedSelection = retailerUser.inSession { feedGraph.produces(context(session)) } as Selected

        assertThat(feedSelection.products.map { it.productToken }).isEqualTo(products.reversed())
    }

    @Test
    fun `without homepage scores the feed keeps the due order`() {
        val retailerUser = retailerUserTesterFactory.create()
        val products = dueCandidates(retailerUser.token)
        inferencePipelineServiceClient.productScores = { error("the feed must not call the inference pipeline") }

        val feedSelection = retailerUser.inSession {
            feedGraph.produces(context(FakeRetailerSessionData(retailerToken = retailerUser.token)))
        } as Selected

        assertThat(feedSelection.products.map { it.productToken }).isEqualTo(products)
    }

    private fun dueCandidates(retailer: Token<RETAILER>): List<Token<PRODUCT>> {
        val brandByProduct = alternatingBrandProducts(testSetupHelper.createBrand().token)
        val products = brandByProduct.keys.toList()
        for ((product, brand) in brandByProduct) {
            order(product, brand, retailer = retailer)
        }
        crEarlyCandidatesProvider.putItem(
            retailer,
            CrEarlyCandidates(
                products = products.mapIndexed { index, product ->
                    product to CrEarlyProduct(brandByProduct.getValue(product), 0.3 - index * 0.01)
                }.toMap(),
                brands = mapOf(),
                computedAt = clock.currentDateTime().minusHours(6),
            ),
        )
        return products
    }

    private fun alternatingBrandProducts(firstBrand: Token<BRAND>): Map<Token<PRODUCT>, Token<BRAND>> {
        val brands = listOf(firstBrand, testSetupHelper.createBrand().token)
        return List(7) { index ->
            val brand = brands[index % 2]
            testSetupHelper.createProductForBrand(brand).token to brand
        }.toMap()
    }

    private fun order(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        orderedAt: DateTime = clock.currentDateTime().minusDays(10),
        retailer: Token<RETAILER> = retailerToken,
    ) {
        val option = testSetupHelper.createProductOption(productToken = productToken, brandToken = brandToken)
        testSetupHelper.createOrderItemEvent(
            retailerToken = retailer,
            productToken = productToken,
            productOptionToken = option.token,
            brandToken = brandToken,
            now = orderedAt,
            state = OrderItem.State.DELIVERED,
        )
    }

    private fun carted(productToken: Token<PRODUCT>, isCheckedOut: Boolean = false): StreamingCartedProduct =
        StreamingCartedProduct(
            product = ProductForStreamingCartedProduct(
                productToken = productToken.id,
                isCheckedOut = isCheckedOut,
                quantity = 1L,
            ),
        )

    private fun delist(brandToken: Token<BRAND>, productToken: Token<PRODUCT>) {
        eventBus.simulatePublish(
            AdminDelistedProductEvent(
                version = 0L,
                brandToken = brandToken,
                productToken = productToken,
                delistedAt = clock.currentDateTime().minusDays(1),
                relistedAt = null,
                delistReason = MISPRICED_RESOLD_PRODUCT,
                delistComment = null,
                relistComment = null,
                delistedByUserToken = Token.generate(),
                relistedByUserToken = null,
                reportingPartyToken = null,
            ),
        )
    }

    private fun context(session: SessionData, requestId: String? = null): LayoutCompilerContext {
        val context = object : UnimplementedLayoutCompilerContext() {
            override val sessionData: SessionData = session
        }
        if (requestId != null) {
            context.setRequestId(requestId)
        }
        return context.setPageNumber(1)
    }
}
