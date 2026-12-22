package com.faire.shipments.event_consumers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.retailers.RetailerEvent
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingRetailer
import com.faire.shipping.persistence.entities.DbShippingRetailerTable
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val RETAILER_NAME = "test retailer"
private const val USD = "USD"
private val EVENT_TIME = DateTime.parse("2026-09-08T00:00:00Z")

@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ShippingRetailerBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var consumer: ShippingRetailerBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new retailer to the shipping CRDB table`() {
        val token = Token.generate<RETAILER>()

        consumer.consumeBatch(listOf(retailerEvent(token = token, version = 1)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.token).isEqualTo(token)
        assertThat(saved.sourceVersion).isEqualTo(1L)
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val token = Token.generate<RETAILER>()
        consumer.consumeBatch(listOf(retailerEvent(token = token, version = 1)))

        consumer.consumeBatch(listOf(retailerEvent(token = token, version = 2)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.token).isEqualTo(token)
        assertThat(saved.sourceVersion).isEqualTo(2L)
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val token = Token.generate<RETAILER>()
        consumer.consumeBatch(listOf(retailerEvent(token = token, version = 2)))

        consumer.consumeBatch(listOf(retailerEvent(token = token, version = 1)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.token).isEqualTo(token)
        assertThat(saved.sourceVersion).isEqualTo(2L)
    }

    private fun fetch(session: ReadSession, token: Token<RETAILER>): DbShippingRetailer {
        return session.createYawnCriteria(DbShippingRetailerTable) {
            addEq(it.token, token)
        }.uniqueResult()!!
    }

    private fun retailerEvent(token: Token<RETAILER>, version: Long): RetailerEvent {
        return RetailerEvent(
            id = 1L,
            token = token,
            version = version,
            name = RETAILER_NAME,
            identityConfirmed = false,
            createdAt = EVENT_TIME,
            updatedAt = EVENT_TIME,
            blacklisted = false,
            ownerTokens = listOf(),
            isOnlineOnly = false,
            isSocialSeller = false,
            country = Country.USA,
            bestAddressState = null,
            bestAddressCountry = null,
            bestAddressPostalCode = null,
            bestAddressH3Index = null,
            insiderExperimentState = null,
            lastOrderAt = null,
            latestMembership = null,
            cartToken = null,
            currency = USD,
        )
    }
}
