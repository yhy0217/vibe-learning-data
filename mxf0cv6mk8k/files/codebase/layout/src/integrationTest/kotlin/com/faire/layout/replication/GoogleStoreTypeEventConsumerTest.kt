package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.GOOGLE_STORE_TYPE
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbGoogleStoreTypeTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class GoogleStoreTypeEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate google store type`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()

        val event = GoogleStoreTypeEvent(
            version = 1L,
            token = token,
            googleStoreType = "Bakery",
            googleStoreTypePluralForm = "Bakeries",
            active = true,
            activeInContinents = listOf("NA", "EU"),
            globalRetailerCount = 100L,
        )

        eventBus.simulatePublish(event)
        eventBus.simulatePublish(event) // test idempotency

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreTypeTable) { gst ->
                addEq(gst.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(this.token).isEqualTo(event.token)
                assertThat(googleStoreType).isEqualTo(event.googleStoreType)
                assertThat(googleStoreTypePluralForm).isEqualTo(event.googleStoreTypePluralForm)
                assertThat(active).isEqualTo(event.active)
                assertThat(activeInContinents).isEqualTo(event.activeInContinents)
                assertThat(globalRetailerCount).isEqualTo(event.globalRetailerCount)
                assertThat(sourceVersion).isEqualTo(event.version)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can update google store type`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()

        val originalEvent = GoogleStoreTypeEvent(
            version = 1L,
            token = token,
            googleStoreType = "Bakery",
            googleStoreTypePluralForm = "Bakeries",
            active = true,
            activeInContinents = listOf("NA"),
            globalRetailerCount = 100L,
        )

        eventBus.simulatePublish(originalEvent)

        val updatedEvent = GoogleStoreTypeEvent(
            version = 2L,
            token = token,
            googleStoreType = "Bakery",
            googleStoreTypePluralForm = "Bakeries",
            active = true,
            activeInContinents = listOf("NA", "EU", "AS"),
            globalRetailerCount = 250L,
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreTypeTable) { gst ->
                addEq(gst.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(activeInContinents).isEqualTo(updatedEvent.activeInContinents)
                assertThat(globalRetailerCount).isEqualTo(updatedEvent.globalRetailerCount)
                assertThat(sourceVersion).isEqualTo(updatedEvent.version)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ignores out of order events`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()

        val newerEvent = GoogleStoreTypeEvent(
            version = 2L,
            token = token,
            googleStoreType = "Boutique",
            googleStoreTypePluralForm = "Boutiques",
            active = true,
            activeInContinents = listOf("NA", "EU"),
            globalRetailerCount = 200L,
        )

        eventBus.simulatePublish(newerEvent)

        val olderEvent = GoogleStoreTypeEvent(
            version = 1L,
            token = token,
            googleStoreType = "Store",
            googleStoreTypePluralForm = "Stores",
            active = false,
            activeInContinents = listOf("NA"),
            globalRetailerCount = 100L,
        )

        eventBus.simulatePublish(olderEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreTypeTable) { gst ->
                addEq(gst.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(googleStoreType).isEqualTo(newerEvent.googleStoreType)
                assertThat(googleStoreTypePluralForm).isEqualTo(newerEvent.googleStoreTypePluralForm)
                assertThat(active).isEqualTo(newerEvent.active)
                assertThat(activeInContinents).isEqualTo(newerEvent.activeInContinents)
                assertThat(globalRetailerCount).isEqualTo(newerEvent.globalRetailerCount)
                assertThat(sourceVersion).isEqualTo(newerEvent.version)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate inactive google store type`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()

        val event = GoogleStoreTypeEvent(
            version = 1L,
            token = token,
            googleStoreType = "Antique Shop",
            googleStoreTypePluralForm = "Antique Shops",
            active = false,
            activeInContinents = listOf(),
            globalRetailerCount = 0L,
        )

        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreTypeTable) { gst ->
                addEq(gst.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(active).isFalse()
                assertThat(activeInContinents).isEmpty()
                assertThat(globalRetailerCount).isEqualTo(0L)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate google store type with null plural form`() {
        val token = Token.generate<GOOGLE_STORE_TYPE>()

        val event = GoogleStoreTypeEvent(
            version = 1L,
            token = token,
            googleStoreType = "Other",
            googleStoreTypePluralForm = null,
            active = true,
            activeInContinents = listOf("NA"),
            globalRetailerCount = 50L,
        )

        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbGoogleStoreTypeTable) { gst ->
                addEq(gst.token, token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(googleStoreTypePluralForm).isNull()
            }
        }
    }
}
