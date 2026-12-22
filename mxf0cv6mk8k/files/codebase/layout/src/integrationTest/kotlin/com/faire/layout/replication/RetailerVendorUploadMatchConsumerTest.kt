package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.RETAILER_VENDOR_UPLOAD_MATCH
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerVendorUploadMatchTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerVendorUploadMatchEvent
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_BRAND_CONSOLIDATION)
internal class RetailerVendorUploadMatchConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can replicate retailer vendor upload matches`() {
        val now = clock.currentDateTime()

        val event = RetailerVendorUploadMatchEvent(
            token = Token.generate<RETAILER_VENDOR_UPLOAD_MATCH>(),
            retailerToken = Token.generate<TokenType.RETAILER>(),
            brandToken = Token.generate<TokenType.BRAND>(),
            deleted = false,
            version = 1L,
            createdAt = now,
            updatedAt = now,
        )

        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerVendorUploadMatchTable) { match ->
                addEq(match.token, event.token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(token).isEqualTo(event.token)
                assertThat(retailerToken).isEqualTo(event.retailerToken)
                assertThat(brandToken).isEqualTo(event.brandToken)
                assertThat(deleted).isFalse()
                assertThat(sourceVersion).isEqualTo(event.version)
                assertThat(createdAt).isEqualTo(now)
                assertThat(updatedAt).isEqualTo(now)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can update retailer vendor upload matches`() {
        val now = clock.currentDateTime()

        val originalEvent = RetailerVendorUploadMatchEvent(
            token = Token.generate<RETAILER_VENDOR_UPLOAD_MATCH>(),
            retailerToken = Token.generate<TokenType.RETAILER>(),
            brandToken = Token.generate<TokenType.BRAND>(),
            deleted = false,
            version = 1L,
            createdAt = now,
            updatedAt = now,
        )

        eventBus.simulatePublish(originalEvent)

        val updatedBrandToken = Token.generate<TokenType.BRAND>()
        val updatedEvent = originalEvent.copy(
            brandToken = updatedBrandToken,
            deleted = true,
            version = 2L,
        )

        eventBus.simulatePublish(updatedEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEntity = session.createYawnCriteria(DbRetailerVendorUploadMatchTable) { match ->
                addEq(match.token, originalEvent.token)
            }.uniqueResult()

            assertThat(dbEntity).isNotNull()
            with(dbEntity!!) {
                assertThat(brandToken).isEqualTo(updatedBrandToken)
                assertThat(deleted).isTrue()
                assertThat(sourceVersion).isEqualTo(updatedEvent.version)
            }
        }
    }
}
