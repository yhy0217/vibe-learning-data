package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_PERSONALIZATION_SIGNALS
import com.faire.common.mapToSet
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailerPersonalizationSignalBrandTable
import com.faire.layout.persistence.DbRetailerPersonalizationSignalCategoryTable
import com.faire.layout.persistence.DbRetailerPersonalizationSignalTable
import com.faire.layout.persistence.RetailerPersonalizationSignalQueries
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.GoogleStoreTypeSource
import com.faire.retailers.RetailerPersonalizationSignalsEvent
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_PROFILE_INFO)
internal class RetailerPersonalizationSignalsEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate retailer personalization signals`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)

        val event = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = true,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
        )

        eventBus.simulatePublish(event)
        eventBus.simulatePublish(event) // test idempotency

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerPersonalizationSignalTable) { signals ->
                addEq(signals.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(token).isEqualTo(event.token)
                assertThat(retailerToken).isEqualTo(event.retailerToken)
                assertThat(googleStoreType).isEqualTo(event.googleStoreType)
                assertThat(translatedGoogleStoreType).isEqualTo(event.translatedGoogleStoreType)
                assertThat(storeTypeDescription).isEqualTo(event.storeTypeDescription)
                assertThat(isPrimary).isEqualTo(event.isPrimary)
                assertThat(source).isEqualTo(event.source)
                assertThat(customStoreType).isEqualTo(event.customStoreType)
                assertThat(createdAt).isEqualTo(event.createdAt)
                assertThat(updatedAt).isEqualTo(event.updatedAt)
                assertThat(sourceVersion).isEqualTo(event.version)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can update retailer personalization signals`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)

        val originalEvent = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = false,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
        )

        eventBus.simulatePublish(originalEvent)

        val updatedEvent = originalEvent.copy(
            version = 2L,
            googleStoreType = "boutique",
            translatedGoogleStoreType = "Boutique",
            storeTypeDescription = "A small boutique",
            isPrimary = true,
            source = GoogleStoreTypeSource.RETAILER_ENTERED,
            updatedAt = now.plusHours(1),
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerPersonalizationSignalTable) { signals ->
                addEq(signals.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(googleStoreType).isEqualTo(updatedEvent.googleStoreType)
                assertThat(translatedGoogleStoreType).isEqualTo(updatedEvent.translatedGoogleStoreType)
                assertThat(storeTypeDescription).isEqualTo(updatedEvent.storeTypeDescription)
                assertThat(isPrimary).isEqualTo(updatedEvent.isPrimary)
                assertThat(source).isEqualTo(updatedEvent.source)
                assertThat(updatedAt).isEqualTo(updatedEvent.updatedAt)
                assertThat(sourceVersion).isEqualTo(updatedEvent.version)
                assertThat(createdAt).isEqualTo(originalEvent.createdAt)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ignores out of order events`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)

        val newerEvent = RetailerPersonalizationSignalsEvent(
            version = 2L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "boutique",
            translatedGoogleStoreType = "Boutique",
            storeTypeDescription = "A boutique",
            isPrimary = true,
            source = GoogleStoreTypeSource.RETAILER_ENTERED,
            customStoreType = null,
            createdAt = now,
            updatedAt = now.plusHours(1),
        )

        eventBus.simulatePublish(newerEvent)

        val olderEvent = newerEvent.copy(
            version = 1L,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            updatedAt = now,
        )

        eventBus.simulatePublish(olderEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerPersonalizationSignalTable) { signals ->
                addEq(signals.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(googleStoreType).isEqualTo(newerEvent.googleStoreType)
                assertThat(translatedGoogleStoreType).isEqualTo(newerEvent.translatedGoogleStoreType)
                assertThat(sourceVersion).isEqualTo(newerEvent.version)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate categories`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)

        val event = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = true,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
            categories = listOf(
                RetailerPersonalizationSignalsEvent.CategoryEvent(
                    categoryPath = "Home",
                    categoryLevel = 1,
                ),
                RetailerPersonalizationSignalsEvent.CategoryEvent(
                    categoryPath = "Home > Furniture",
                    categoryLevel = 2,
                ),
            ),
        )

        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val categories = session.createYawnCriteria(
                DbRetailerPersonalizationSignalCategoryTable,
            ) { row ->
                addEq(row.retailerPersonalizationSignalToken, token)
            }.list()

            assertThat(categories).hasSize(2)
            assertThat(categories.first { it.categoryPath == "Home" }.categoryLevel).isNull()
            assertThat(categories.first { it.categoryPath == "Home > Furniture" }.categoryLevel).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can update categories`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)

        val originalEvent = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = true,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
            categories = listOf(
                RetailerPersonalizationSignalsEvent.CategoryEvent(
                    categoryPath = "Home",
                    categoryLevel = 1,
                ),
                RetailerPersonalizationSignalsEvent.CategoryEvent(
                    categoryPath = "Home > Furniture",
                    categoryLevel = 2,
                ),
            ),
        )

        eventBus.simulatePublish(originalEvent)

        val updatedEvent = originalEvent.copy(
            version = 2L,
            updatedAt = now.plusHours(1),
            categories = listOf(
                RetailerPersonalizationSignalsEvent.CategoryEvent(
                    categoryPath = "Home",
                    categoryLevel = 1,
                ),
                RetailerPersonalizationSignalsEvent.CategoryEvent(
                    categoryPath = "Clothing",
                    categoryLevel = 1,
                ),
            ),
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val categories = session.createYawnCriteria(
                DbRetailerPersonalizationSignalCategoryTable,
            ) { row ->
                addEq(row.retailerPersonalizationSignalToken, token)
            }.list()

            assertThat(categories).hasSize(2)
            val paths = categories.mapToSet { it.categoryPath }
            assertThat(paths).containsExactlyInAnyOrder("Home", "Clothing")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `removes categories when updated event has empty categories`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)

        val originalEvent = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = true,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
            categories = listOf(
                RetailerPersonalizationSignalsEvent.CategoryEvent(
                    categoryPath = "Home",
                    categoryLevel = 1,
                ),
            ),
        )

        eventBus.simulatePublish(originalEvent)

        val updatedEvent = originalEvent.copy(
            version = 2L,
            updatedAt = now.plusHours(1),
            categories = listOf(),
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val categories = session.createYawnCriteria(
                DbRetailerPersonalizationSignalCategoryTable,
            ) { row ->
                addEq(row.retailerPersonalizationSignalToken, token)
            }.list()

            assertThat(categories).isEmpty()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate brands`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)
        val firstBrandToken = Token.generate<BRAND>()
        val secondBrandToken = Token.generate<BRAND>()

        val event = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = true,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
            brands = listOf(
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = firstBrandToken),
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = secondBrandToken),
            ),
        )

        eventBus.simulatePublish(event)
        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val brands = session.createYawnCriteria(
                DbRetailerPersonalizationSignalBrandTable,
            ) { row ->
                addEq(row.retailerPersonalizationSignalToken, token)
            }.list()

            assertThat(brands).hasSize(2)
            assertThat(brands.mapToSet { it.brandToken }).containsExactlyInAnyOrder(firstBrandToken, secondBrandToken)
            assertThat(
                RetailerPersonalizationSignalQueries.findSignUpBrandsByRetailerToken(session, retailer.token),
            ).containsExactlyInAnyOrder(firstBrandToken, secondBrandToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can update brands`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)
        val keptBrandToken = Token.generate<BRAND>()
        val removedBrandToken = Token.generate<BRAND>()
        val addedBrandToken = Token.generate<BRAND>()

        val originalEvent = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = true,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
            brands = listOf(
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = keptBrandToken),
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = removedBrandToken),
            ),
        )

        eventBus.simulatePublish(originalEvent)

        val updatedEvent = originalEvent.copy(
            version = 2L,
            updatedAt = now.plusHours(1),
            brands = listOf(
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = keptBrandToken),
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = addedBrandToken),
            ),
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val brands = session.createYawnCriteria(
                DbRetailerPersonalizationSignalBrandTable,
            ) { row ->
                addEq(row.retailerPersonalizationSignalToken, token)
            }.list()

            assertThat(brands.mapToSet { it.brandToken }).containsExactlyInAnyOrder(keptBrandToken, addedBrandToken)
            assertThat(
                RetailerPersonalizationSignalQueries.findSignUpBrandsByRetailerToken(session, retailer.token),
            ).containsExactlyInAnyOrder(keptBrandToken, addedBrandToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `removes brands when updated event has empty brands`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)

        val originalEvent = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = true,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
            brands = listOf(
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = Token.generate<BRAND>()),
            ),
        )

        eventBus.simulatePublish(originalEvent)

        val updatedEvent = originalEvent.copy(
            version = 2L,
            updatedAt = now.plusHours(1),
            brands = listOf(),
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val brands = session.createYawnCriteria(
                DbRetailerPersonalizationSignalBrandTable,
            ) { row ->
                addEq(row.retailerPersonalizationSignalToken, token)
            }.list()

            assertThat(brands).isEmpty()
            assertThat(
                RetailerPersonalizationSignalQueries.findSignUpBrandsByRetailerToken(session, retailer.token),
            ).isEmpty()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate the same brand from multiple events for one retailer`() {
        val retailer = testSetupHelper.createRetailer()
        val now = clock.currentDateTime().withMillisOfSecond(0)
        val sharedBrandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()

        val firstEvent = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>(),
            retailerToken = retailer.token,
            googleStoreType = "store",
            translatedGoogleStoreType = "Store",
            storeTypeDescription = "A retail store",
            isPrimary = true,
            source = GoogleStoreTypeSource.SERP_API,
            customStoreType = null,
            createdAt = now,
            updatedAt = now,
            brands = listOf(
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = sharedBrandToken),
            ),
        )
        val secondEvent = firstEvent.copy(
            token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>(),
            isPrimary = false,
            brands = listOf(
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = sharedBrandToken),
                RetailerPersonalizationSignalsEvent.BrandEvent(brandToken = otherBrandToken),
            ),
        )

        eventBus.simulatePublish(firstEvent)
        eventBus.simulatePublish(secondEvent)

        transactor.callReplicaReadOnly { session ->
            assertThat(
                RetailerPersonalizationSignalQueries.findSignUpBrandsByRetailerToken(session, retailer.token),
            ).containsExactlyInAnyOrder(sharedBrandToken, otherBrandToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate with custom store type`() {
        val retailer = testSetupHelper.createRetailer()
        val token = Token.generate<RETAILER_PERSONALIZATION_SIGNALS>()
        val now = clock.currentDateTime().withMillisOfSecond(0)

        val event = RetailerPersonalizationSignalsEvent(
            version = 1L,
            token = token,
            retailerToken = retailer.token,
            googleStoreType = "",
            translatedGoogleStoreType = null,
            storeTypeDescription = "Custom description",
            isPrimary = false,
            source = GoogleStoreTypeSource.RETAILER_ENTERED,
            customStoreType = "Specialty Shop",
            createdAt = now,
            updatedAt = now,
        )

        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerPersonalizationSignalTable) { signals ->
                addEq(signals.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(customStoreType).isEqualTo(event.customStoreType)
                assertThat(source).isEqualTo(GoogleStoreTypeSource.RETAILER_ENTERED)
                assertThat(storeTypeDescription).isEqualTo(event.storeTypeDescription)
            }
        }
    }
}
