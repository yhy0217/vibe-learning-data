package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.RetailerGooglePlaceQueries.singleOrNullByRetailerAndRetailerStoreToken
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerGooglePlaceEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `inserting works correctly`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val expectedRetailerStoreToken = Token.generate<RETAILER_STORE>()

        val expectedPlaceTypes = listOf("health", "point_of_interest", "establishment")
        val expectedInferredStyleQuizStoreType = "Spa / Salon / Beauty Store"
        val expectedGooglePlaceId = "ChIJdQH_WbY_tokRpBn2rumweY4"
        val expectedGoogleStoreTypes = listOf("Medical laboratory", "Drug testing service", "Specialized clinic")
        val expectedPrimaryGoogleStoreType = "Medical laboratory"
        val expectedGoogleStoreTypeForStyleQuizStoreType = "Specialized clinic"
        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedRetailerStoreToken = expectedRetailerStoreToken,
            expectedPlaceTypes = expectedPlaceTypes,
            expectedInferredStyleQuizStoreType = expectedInferredStyleQuizStoreType,
            expectedGooglePlaceId = expectedGooglePlaceId,
            expectedGoogleStoreTypes = expectedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = expectedPrimaryGoogleStoreType,
            expectedGoogleStoreTypeForStyleQuizStoreType = expectedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 0,
        )

        val updatedPlaceTypes = listOf("restaurant", "food", "bar", "point_of_interest", "establishment")
        val updatedInferredStyleQuizStoreType = "Cafe / Restaurant"
        val updatedGooglePlaceId = "ChIJV1JaH9JdtokRPUjEHACwZaA"
        val updatedGoogleStoreTypes = listOf("Brewery", "American restaurant", "Beer garden", "Chicken wings restaurant")
        val updatedPrimaryGoogleStoreType = "Brewery"
        val updatedGoogleStoreTypeForStyleQuizStoreType = "Brewery"

        clock.advance(
            1,
            TimeUnit.HOURS,
        )

        // update google place id and related fields for the same retailer and store
        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedRetailerStoreToken = expectedRetailerStoreToken,
            expectedPlaceTypes = updatedPlaceTypes,
            expectedInferredStyleQuizStoreType = updatedInferredStyleQuizStoreType,
            expectedGooglePlaceId = updatedGooglePlaceId,
            expectedGoogleStoreTypes = updatedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = updatedPrimaryGoogleStoreType,
            expectedGoogleStoreTypeForStyleQuizStoreType = updatedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 1,
        )

        clock.advance(
            1,
            TimeUnit.HOURS,
        )

        // update a random field for the same retailer and store
        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedRetailerStoreToken = expectedRetailerStoreToken,
            expectedPlaceTypes = updatedPlaceTypes,
            expectedInferredStyleQuizStoreType = updatedInferredStyleQuizStoreType,
            expectedGooglePlaceId = updatedGooglePlaceId,
            expectedGoogleStoreTypes = updatedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = "Bar",
            expectedGoogleStoreTypeForStyleQuizStoreType = updatedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 2,
        )
    }

    @Test
    fun `updating works correctly`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val expectedRetailerStoreToken = Token.generate<RETAILER_STORE>()

        val expectedPlaceTypes = listOf("health", "point_of_interest", "establishment")
        val expectedInferredStyleQuizStoreType = "Spa / Salon / Beauty Store"
        val expectedGooglePlaceId = "ChIJdQH_WbY_tokRpBn2rumweY4"
        val expectedGoogleStoreTypes = listOf("Medical laboratory", "Drug testing service", "Specialized clinic")
        val expectedPrimaryGoogleStoreType = "Medical laboratory"
        val expectedGoogleStoreTypeForStyleQuizStoreType = "Specialized clinic"

        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedRetailerStoreToken = expectedRetailerStoreToken,
            expectedPlaceTypes = expectedPlaceTypes,
            expectedInferredStyleQuizStoreType = expectedInferredStyleQuizStoreType,
            expectedGooglePlaceId = expectedGooglePlaceId,
            expectedGoogleStoreTypes = expectedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = expectedPrimaryGoogleStoreType,
            expectedGoogleStoreTypeForStyleQuizStoreType = expectedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 0,
        )

        val updatedPlaceTypes = listOf("restaurant", "food", "bar", "point_of_interest", "establishment")
        val updatedInferredStyleQuizStoreType = "Cafe / Restaurant"
        val updatedGooglePlaceId = "ChIJV1JaH9JdtokRPUjEHACwZaA"
        val updatedGoogleStoreTypes = listOf("Brewery", "American restaurant", "Beer garden", "Chicken wings restaurant")
        val updatedPrimaryGoogleStoreType = "Brewery"
        val updatedGoogleStoreTypeForStyleQuizStoreType = "Brewery"

        // update google place id and related fields for the same retailer and store
        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedRetailerStoreToken = expectedRetailerStoreToken,
            expectedPlaceTypes = updatedPlaceTypes,
            expectedInferredStyleQuizStoreType = updatedInferredStyleQuizStoreType,
            expectedGooglePlaceId = updatedGooglePlaceId,
            expectedGoogleStoreTypes = updatedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = updatedPrimaryGoogleStoreType,
            expectedGoogleStoreTypeForStyleQuizStoreType = updatedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 1,
        )

        // update a random field for the same retailer and store
        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedRetailerStoreToken = expectedRetailerStoreToken,
            expectedPlaceTypes = updatedPlaceTypes,
            expectedInferredStyleQuizStoreType = updatedInferredStyleQuizStoreType,
            expectedGooglePlaceId = updatedGooglePlaceId,
            expectedGoogleStoreTypes = updatedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = "Bar",
            expectedGoogleStoreTypeForStyleQuizStoreType = updatedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 2,
        )
    }

    @Test
    fun `create new records for unmatched retailer token and store token`() {
        val expectedRetailerToken = Token.generate<RETAILER>()
        val expectedRetailerStoreToken = Token.generate<RETAILER_STORE>()

        val expectedPlaceTypes = listOf("health", "point_of_interest", "establishment")
        val expectedInferredStyleQuizStoreType = "Spa / Salon / Beauty Store"
        val expectedGooglePlaceId = "ChIJdQH_WbY_tokRpBn2rumweY4"
        val expectedGoogleStoreTypes = listOf("Medical laboratory", "Drug testing service", "Specialized clinic")
        val expectedPrimaryGoogleStoreType = "Medical laboratory"
        val expectedGoogleStoreTypeForStyleQuizStoreType = "Specialized clinic"

        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedRetailerStoreToken = expectedRetailerStoreToken,
            expectedPlaceTypes = expectedPlaceTypes,
            expectedInferredStyleQuizStoreType = expectedInferredStyleQuizStoreType,
            expectedGooglePlaceId = expectedGooglePlaceId,
            expectedGoogleStoreTypes = expectedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = expectedPrimaryGoogleStoreType,
            expectedGoogleStoreTypeForStyleQuizStoreType = expectedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 0,
        )

        // update the retailer store token field, result a new record
        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = expectedRetailerToken,
            expectedRetailerStoreToken = Token.generate<RETAILER_STORE>(),
            expectedPlaceTypes = expectedPlaceTypes,
            expectedInferredStyleQuizStoreType = expectedInferredStyleQuizStoreType,
            expectedGooglePlaceId = expectedGooglePlaceId,
            expectedGoogleStoreTypes = expectedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = expectedPrimaryGoogleStoreType,
            expectedGoogleStoreTypeForStyleQuizStoreType = expectedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 0,
        )

        // update the retailer token field, result a new record
        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = Token.generate<RETAILER>(),
            expectedRetailerStoreToken = expectedRetailerStoreToken,
            expectedPlaceTypes = expectedPlaceTypes,
            expectedInferredStyleQuizStoreType = expectedInferredStyleQuizStoreType,
            expectedGooglePlaceId = expectedGooglePlaceId,
            expectedGoogleStoreTypes = expectedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = expectedPrimaryGoogleStoreType,
            expectedGoogleStoreTypeForStyleQuizStoreType = expectedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 0,
        )

        // create with different retailer token and retailer store token field, result a new record
        simulatePublishRetailerGooglePlaceEventAndAssertDb(
            expectedRetailerToken = Token.generate<RETAILER>(),
            expectedRetailerStoreToken = Token.generate<RETAILER_STORE>(),
            expectedPlaceTypes = expectedPlaceTypes,
            expectedInferredStyleQuizStoreType = expectedInferredStyleQuizStoreType,
            expectedGooglePlaceId = expectedGooglePlaceId,
            expectedGoogleStoreTypes = expectedGoogleStoreTypes,
            expectedPrimaryGoogleStoreType = expectedPrimaryGoogleStoreType,
            expectedGoogleStoreTypeForStyleQuizStoreType = expectedGoogleStoreTypeForStyleQuizStoreType,
            expectedVersion = 0,
        )
    }

    private fun simulatePublishRetailerGooglePlaceEventAndAssertDb(
        expectedRetailerToken: Token<RETAILER>,
        expectedRetailerStoreToken: Token<RETAILER_STORE>,
        expectedPlaceTypes: List<String>?,
        expectedInferredStyleQuizStoreType: String?,
        expectedGooglePlaceId: String?,
        expectedGoogleStoreTypes: List<String>?,
        expectedPrimaryGoogleStoreType: String?,
        expectedGoogleStoreTypeForStyleQuizStoreType: String?,
        expectedVersion: Long,
    ) {
        val event = testSetupHelper.createRetailerGooglePlace(
            retailerToken = expectedRetailerToken,
            retailerStoreToken = expectedRetailerStoreToken,
            placeTypes = expectedPlaceTypes,
            inferredStyleQuizStoreType = expectedInferredStyleQuizStoreType,
            googlePlaceId = expectedGooglePlaceId,
            googleStoreTypes = expectedGoogleStoreTypes,
            primaryGoogleStoreType = expectedPrimaryGoogleStoreType,
            googleStoreTypeForStyleQuizStoreType = expectedGoogleStoreTypeForStyleQuizStoreType,
            version = expectedVersion,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRetailerGooglePlace = singleOrNullByRetailerAndRetailerStoreToken(
                session,
                expectedRetailerToken,
                expectedRetailerStoreToken,
            )!!

            with(dbRetailerGooglePlace) {
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(retailerStoreToken).isEqualTo(expectedRetailerStoreToken)
                assertThat(placeTypes).containsAll(expectedPlaceTypes ?: listOf())
                assertThat(inferredStyleQuizStoreType).isEqualTo(expectedInferredStyleQuizStoreType)
                assertThat(googlePlaceId).isEqualTo(expectedGooglePlaceId)
                assertThat(googleStoreTypes).containsAll(expectedGoogleStoreTypes ?: listOf())
                assertThat(primaryGoogleStoreType).isEqualTo(expectedPrimaryGoogleStoreType)
                assertThat(googleStoreTypeForStyleQuizStoreType).isEqualTo(expectedGoogleStoreTypeForStyleQuizStoreType)
                assertThat(createdAt).isEqualTo(event.createdAt)
                assertThat(updatedAt).isEqualTo(event.updatedAt)
                assertThat(version).isEqualTo(expectedVersion)
            }
        }
    }
}
