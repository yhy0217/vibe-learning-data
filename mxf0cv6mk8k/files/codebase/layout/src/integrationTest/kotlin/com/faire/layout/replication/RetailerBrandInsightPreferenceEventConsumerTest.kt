package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerBrandInsightPreference
import com.faire.layout.persistence.DbRetailerBrandInsightPreferenceTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerBrandInsightPreferenceEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerBrandInsightPreferenceEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var originalEvent: RetailerBrandInsightPreferenceEvent

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        brandToken = Token.generate()

        originalEvent = RetailerBrandInsightPreferenceEvent(
            retailerToken = retailerToken,
            brandToken = brandToken,
            isMuted = false,
            version = 1L,
        )

        eventBus.simulatePublish(originalEvent)
    }

    @Test
    fun `retailer brand insight preference rows are created`() {
        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerBrandInsightPreference(session, retailerToken, brandToken)
            assertThat(dbRow).isNotNull()
            assertThat(dbRow!!.cid.retailerToken).isEqualTo(retailerToken)
            assertThat(dbRow.cid.brandToken).isEqualTo(brandToken)
            assertThat(dbRow.isMuted).isFalse()
            assertThat(dbRow.sourceVersion).isEqualTo(1L)
        }
    }

    @Test
    fun `retailer brand insight preference rows are updated`() {
        eventBus.simulatePublish(
            originalEvent.copy(
                isMuted = true,
                version = 2L,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRow = getRetailerBrandInsightPreference(session, retailerToken, brandToken)
            assertThat(dbRow).isNotNull()
            assertThat(dbRow!!.isMuted).isTrue()
            assertThat(dbRow.sourceVersion).isEqualTo(2L)
        }
    }

    private fun getRetailerBrandInsightPreference(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): DbRetailerBrandInsightPreference? {
        return session.createYawnCriteria(DbRetailerBrandInsightPreferenceTable) { row ->
            addEq(row.cid.retailerToken, retailerToken)
            addEq(row.cid.brandToken, brandToken)
        }.uniqueResult()
    }
}
