package com.faire.carts.replication

import com.faire.brand.minimums.BrandMinimumPreferencesEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandMinimumPreferencesTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandMinimumPreferencesEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var eventBus: TestEventBus
    @Inject private lateinit var transactor: Transactor

    @Test
    fun `creating and updating a preference converges to the latest grouping`() {
        val brandToken = Token.generate<BRAND>()
        assertThat(findStored(brandToken)).isNull()

        testSetupHelper.updateBrandMinimumPreferences(brandToken, PER_SHIP_DATE)

        assertThat(findStored(brandToken)).isEqualTo(StoredPreference(PER_SHIP_DATE, sourceVersion = 1L))

        testSetupHelper.updateBrandMinimumPreferences(brandToken, WITH_ATS_ORDERS)

        assertThat(findStored(brandToken)).isEqualTo(StoredPreference(WITH_ATS_ORDERS, sourceVersion = 2L))
    }

    @Test
    fun `stale events do not regress state and replayed events are idempotent`() {
        val brandToken = Token.generate<BRAND>()
        eventBus.simulatePublish(
            BrandMinimumPreferencesEvent(brandToken = brandToken, version = 5L, preorderMinimumGrouping = PER_SHIP_DATE),
        )

        eventBus.simulatePublish(
            BrandMinimumPreferencesEvent(brandToken = brandToken, version = 3L, preorderMinimumGrouping = WITH_ATS_ORDERS),
        )
        assertThat(findStored(brandToken)).isEqualTo(StoredPreference(PER_SHIP_DATE, sourceVersion = 5L))

        eventBus.simulatePublish(
            BrandMinimumPreferencesEvent(brandToken = brandToken, version = 5L, preorderMinimumGrouping = PER_SHIP_DATE),
        )
        assertThat(findStored(brandToken)).isEqualTo(StoredPreference(PER_SHIP_DATE, sourceVersion = 5L))

        eventBus.simulatePublish(
            BrandMinimumPreferencesEvent(brandToken = brandToken, version = 6L, preorderMinimumGrouping = WITH_ATS_ORDERS),
        )
        assertThat(findStored(brandToken)).isEqualTo(StoredPreference(WITH_ATS_ORDERS, sourceVersion = 6L))
    }

    private fun findStored(brandToken: Token<BRAND>): StoredPreference? {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBrandMinimumPreferencesTable) { preferences ->
                addEq(preferences.brandToken, brandToken)
            }.uniqueResult()?.let { StoredPreference(it.preorderMinimumGrouping, it.sourceVersion) }
        }
    }

    private data class StoredPreference(val preorderMinimumGrouping: PreorderMinimumGrouping, val sourceVersion: Long)
}
