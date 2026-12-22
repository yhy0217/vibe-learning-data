package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerBrandFollow
import com.faire.layout.persistence.DbRetailerBrandFollowTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerBrandFollowEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerBrandFollowConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var originalEvent: RetailerBrandFollowEvent

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        retailerToken = Token.generate()

        originalEvent = RetailerBrandFollowEvent(
            version = 0L,
            retailerToken = retailerToken,
            brandToken = brandToken,
            deleted = false,
            updatedAt = clock.currentDateTime(),
        )

        eventBus.simulatePublish(originalEvent)
    }

    @Test
    fun `retailer brand followed rows are created`() {
        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerBrandFollowed(session, retailerToken, brandToken)
            assertThat(dbRow).isNotNull()
            assertThat(dbRow!!.deleted).isFalse()
            assertThat(dbRow.version).isEqualTo(0L)
        }
    }

    @Test
    fun `retailer brand follow rows are updated`() {
        eventBus.simulatePublish(originalEvent.copy(version = 1L, deleted = true))

        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerBrandFollowed(session, retailerToken, brandToken)
            assertThat(dbRow).isNotNull()
            assertThat(dbRow!!.deleted).isTrue()
            assertThat(dbRow.version).isEqualTo(1L)
        }
    }

    private fun getRetailerBrandFollowed(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): DbRetailerBrandFollow? {
        return session.createYawnCriteria(DbRetailerBrandFollowTable) { retailerBrandFollow ->
            addEq(retailerBrandFollow.cid.retailerToken, retailerToken)
            addEq(retailerBrandFollow.cid.brandToken, brandToken)
        }.uniqueResult()
    }
}
