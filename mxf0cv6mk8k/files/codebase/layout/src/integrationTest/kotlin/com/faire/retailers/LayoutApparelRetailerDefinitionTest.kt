package com.faire.retailers

import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.IS_APPAREL_RETAILER_HEADER
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.retailers.apparel.ApparelRetailerDefinition
import com.faire.retailers.apparel.IsApparelRetailerDynamoBackedDataProvider
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.BOOKSTORE
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.CLOTHING_STORE
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.GROCERY_OR_LIQUOR_STORE
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.OTHER_STORE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS
import java.util.concurrent.TimeUnit.HOURS
import java.util.concurrent.TimeUnit.MINUTES

@MiskTest(startService = true)
@TagProductArea(ProductArea.APPAREL_BRAND)
internal class LayoutApparelRetailerDefinitionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var apparelRetailerDefinition: ApparelRetailerDefinition

    @Inject
    private lateinit var isApparelRetailerDynamoBackedDataProvider: IsApparelRetailerDynamoBackedDataProvider

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `isApparelRetailer checks style quiz`() {
        val retailerUserTester = makeApparelRetailer(retailerUserTesterFactory.create())
        assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isTrue()
    }

    @Test
    fun `isApparelRetailer only counts the retailer's default store`() {
        val retailer = makeApparelRetailer(retailerUserTesterFactory.create())

        testSetupHelper.createStyleQuiz(
            retailerToken = retailer.token,
            storeType = GROCERY_OR_LIQUOR_STORE.value,
            isDefaultStore = false,
        )

        assertThat(apparelRetailerDefinition.isApparelRetailer(retailer.token)).isTrue()
    }

    @Test
    fun `isApparelRetailer changes immediately when style quiz changes`() {
        val retailerUserTester = makeApparelRetailer(retailerUserTesterFactory.create())
        assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isTrue()

        clock.advance(1, MINUTES) // style quiz is sorted by last updated time
        testSetupHelper.createStyleQuiz(
            retailerToken = retailerUserTester.token,
            storeType = GROCERY_OR_LIQUOR_STORE.value,
        )

        assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isFalse()

        clock.advance(1, MINUTES) // style quiz is sorted by last updated time
        testSetupHelper.createStyleQuiz(
            retailerToken = retailerUserTester.token,
            storeType = CLOTHING_STORE.value,
        )

        assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isTrue()
    }

    @Test
    fun `isApparelRetailer checks dynamo table`() {
        val retailerUserTester1 = retailerUserTesterFactory.create()
        val retailerToken1 = retailerUserTester1.token
        val retailerUserTester2 = retailerUserTesterFactory.create()
        val retailerToken2 = retailerUserTester2.token

        env.of(PRODUCTION) {
            dataProviderTester.insertIntoDynamo(
                isApparelRetailerDynamoBackedDataProvider,
                mapOf(
                    retailerToken1.id to 1,
                    retailerToken2.id to 0,
                ),
            )

            clock.advance(1, DAYS) // invalidate any caches
            assertThat(apparelRetailerDefinition.isApparelRetailer(retailerToken1)).isTrue()

            clock.advance(1, DAYS) // invalidate any caches
            assertThat(apparelRetailerDefinition.isApparelRetailer(retailerToken2)).isFalse()
        }
    }

    @Test
    fun `isApparelRetailer always returns true for CLOTHING_BOUTIQUE_STORE_TYPE`() {
        val retailerUserTester = makeApparelRetailer(retailerUserTesterFactory.create())

        env.of(PRODUCTION) {
            dataProviderTester.insertIntoDynamo(
                isApparelRetailerDynamoBackedDataProvider,
                mapOf(
                    retailerUserTester.token.id to 0,
                ),
            )

            clock.advance(1, DAYS) // invalidate any caches
            assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isTrue()
        }
    }

    @Test
    fun `isApparelRetailer always returns false for different store type, even if dynamo says true`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        testSetupHelper.createStyleQuiz(retailerToken = retailerUserTester.token, storeType = BOOKSTORE.value)

        env.of(PRODUCTION) {
            dataProviderTester.insertIntoDynamo(
                isApparelRetailerDynamoBackedDataProvider,
                mapOf(
                    retailerUserTester.token.id to 1,
                ),
            )

            clock.advance(1, DAYS) // invalidate any caches
            assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isFalse()
        }
    }

    @Test
    fun `isApparelRetailer checks dynamo for OTHER store type`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        testSetupHelper.createStyleQuiz(retailerToken = retailerUserTester.token, storeType = OTHER_STORE.value)

        env.of(PRODUCTION) {
            dataProviderTester.insertIntoDynamo(
                isApparelRetailerDynamoBackedDataProvider,
                mapOf(
                    retailerUserTester.token.id to 0,
                ),
            )

            clock.advance(1, DAYS) // invalidate any caches
            assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isFalse()

            dataProviderTester.insertIntoDynamo(
                isApparelRetailerDynamoBackedDataProvider,
                mapOf(
                    retailerUserTester.token.id to 1,
                ),
            )

            clock.advance(1, DAYS) // invalidate any caches
            assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isTrue()
        }
    }

    @Test
    fun `isApparelRetailer checks header value`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        // expire the isApparelRetailerCache
        clock.advance(5, HOURS)

        env.of(PRODUCTION) {
            dataProviderTester.insertIntoDynamo(
                isApparelRetailerDynamoBackedDataProvider,
                mapOf(retailerUserTester.token.id to 0),
            )

            actionScopedRequestInformationProvider.withRequestInformationOverride(
                headers = mapOf(IS_APPAREL_RETAILER_HEADER to "true"),
                enterActionScope = true,
            ) {
                assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isTrue()
            }

            dataProviderTester.insertIntoDynamo(
                isApparelRetailerDynamoBackedDataProvider,
                mapOf(retailerUserTester.token.id to 1),
            )

            actionScopedRequestInformationProvider.withRequestInformationOverride(
                headers = mapOf(IS_APPAREL_RETAILER_HEADER to "false"),
                enterActionScope = true,
            ) {
                assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isFalse()
            }

            actionScopedRequestInformationProvider.withRequestInformationOverride(
                headers = mapOf(IS_APPAREL_RETAILER_HEADER to "fake"),
                enterActionScope = true,
            ) {
                assertThat(apparelRetailerDefinition.isApparelRetailer(retailerUserTester.token)).isTrue()
            }
        }
    }

    private fun makeApparelRetailer(retailerUserTester: RetailerUserTester): RetailerUserTester {
        testSetupHelper.createStyleQuiz(retailerToken = retailerUserTester.token, storeType = CLOTHING_STORE.value)

        return retailerUserTester
    }
}
