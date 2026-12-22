package com.faire.retailers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.retailers.knowledge_graph.RetailerGooglePlaceEvent
import com.faire.retailers.nux.NuxRetailerGoogleStoreTypeDataProvider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SIGNUP_FLOW)
internal class LayoutRetailerGoogleStoreTypeFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var retailerGoogleStoreTypeFetcher: RetailerGoogleStoreTypeFetcher

    @Inject
    private lateinit var nuxRetailerGoogleStoreTypeDataProvider: NuxRetailerGoogleStoreTypeDataProvider

    @Inject
    private lateinit var retailerOfflineIdDynamoBackedDataProvider: RetailerOfflineIdDynamoBackedDataProvider

    @Inject
    private lateinit var preScrapedRetailerProfilesDynamoBackedDataProvider: PreScrapedRetailerProfilesDynamoBackedDataProvider

    @Test
    fun `prioritize google store type from nux Dynamo provider if available`() {
        val retailerToken = Token.generate<RETAILER>()
        dataProviderTester.insertIntoDynamo(
            dataProvider = nuxRetailerGoogleStoreTypeDataProvider,
            keyToValue = mapOf(retailerToken.id to "special clothing store"),
        )
        simulatePublishRetailerGooglePlaceEvent(retailerToken, "sport clothing store")
        setupPreScrapedRetailerProfilesDynamoBackedDataProvider(retailerToken)

        assertThat(retailerGoogleStoreTypeFetcher.getGoogleStoreType(retailerToken)).isEqualTo("special clothing store")
    }

    @Test
    fun `prioritize google store type from database when nux Dynamo provider is not available`() {
        val retailerToken = Token.generate<RETAILER>()
        simulatePublishRetailerGooglePlaceEvent(retailerToken, "jean clothing store")
        setupPreScrapedRetailerProfilesDynamoBackedDataProvider(retailerToken)

        assertThat(retailerGoogleStoreTypeFetcher.getGoogleStoreType(retailerToken)).isEqualTo("jean clothing store")
    }

    @Test
    fun `return google store type from pre-scraped retailer profile data provider as fallback case`() {
        val retailerToken = Token.generate<RETAILER>()
        setupPreScrapedRetailerProfilesDynamoBackedDataProvider(retailerToken)

        assertThat(retailerGoogleStoreTypeFetcher.getGoogleStoreType(retailerToken)).isEqualTo("seasonal clothing store")
    }

    private fun simulatePublishRetailerGooglePlaceEvent(
        expectedRetailerToken: Token<RETAILER>,
        expectedPrimaryGoogleStoreType: String,
    ) {
        eventBus.simulatePublish(
            RetailerGooglePlaceEvent(
                retailerToken = expectedRetailerToken,
                retailerStoreToken = Token.generate<RETAILER_STORE>(),
                placeTypes = null,
                inferredStyleQuizStoreType = null,
                googlePlaceId = null,
                googleStoreTypes = null,
                primaryGoogleStoreType = expectedPrimaryGoogleStoreType,
                googleStoreTypeForStyleQuizStoreType = null,
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
                version = 0,
            ),
        )
    }

    private fun setupPreScrapedRetailerProfilesDynamoBackedDataProvider(
        retailerToken: Token<RETAILER>,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = retailerOfflineIdDynamoBackedDataProvider,
            keyToValue = mapOf(retailerToken to RetailerOfflineIdDynamoBackedDataProvider.OfflineIdData(offlineId = "abc")),
        )

        dataProviderTester.insertIntoDynamo(
            dataProvider = preScrapedRetailerProfilesDynamoBackedDataProvider,
            keyToValue = mapOf(
                "abc" to PreScrapedRetailerProfilesRawData(
                    googleType = "seasonal clothing store",
                    isLatest = true,
                ),
            ),
        )
    }
}
