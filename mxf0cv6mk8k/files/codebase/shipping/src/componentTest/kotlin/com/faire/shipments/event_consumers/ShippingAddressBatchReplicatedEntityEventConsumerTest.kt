package com.faire.shipments.event_consumers

import com.faire.address.AddressEvent
import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingAddress
import com.faire.shipping.persistence.entities.DbShippingAddressTable
import com.faire.shipping.persistence.queries.ShippingAddressQueries
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTimeZone
import org.junit.Rule
import org.junit.Test

private const val ADDRESS1 = "123 Main St"
private const val POSTAL_CODE = "60601"
private const val CHICAGO = "Chicago"
private const val DENVER = "Denver"
private const val TIME_ZONE_ID = "America/Chicago"
private const val EASY_POST_ADDRESS_ID = "adr_abc123"
private const val H3_INDEX_CELL = "025264403330177777"

@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ShippingAddressBatchReplicatedEntityEventConsumerTest {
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
    private lateinit var consumer: ShippingAddressBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new address to the shipping CRDB table`() {
        val token = Token.generate<ADDRESS>()

        consumer.consumeBatch(
            listOf(
                addressEvent(
                    token = token,
                    version = 1,
                    city = CHICAGO,
                    timeZone = TIME_ZONE_ID,
                    easyPostAddressId = EASY_POST_ADDRESS_ID,
                    h3IndexCell = H3_INDEX_CELL,
                ),
            ),
        )

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.city).isEqualTo(CHICAGO)
        assertThat(saved.sourceVersion).isEqualTo(1L)
        assertThat(saved.timeZone).isEqualTo(DateTimeZone.forID(TIME_ZONE_ID))
        assertThat(saved.easyPostAddressId).isEqualTo(EASY_POST_ADDRESS_ID)
        assertThat(saved.h3IndexCell).isEqualTo(FaireEncodedH3Index(H3_INDEX_CELL))
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val token = Token.generate<ADDRESS>()
        consumer.consumeBatch(
            listOf(
                addressEvent(
                    token = token,
                    version = 1,
                    city = CHICAGO,
                    timeZone = TIME_ZONE_ID,
                    easyPostAddressId = EASY_POST_ADDRESS_ID,
                    h3IndexCell = H3_INDEX_CELL,
                ),
            ),
        )

        consumer.consumeBatch(listOf(addressEvent(token = token, version = 2, city = DENVER)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.city).isEqualTo(DENVER)
        assertThat(saved.sourceVersion).isEqualTo(2L)
        assertThat(saved.timeZone).isNull()
        assertThat(saved.easyPostAddressId).isNull()
        assertThat(saved.h3IndexCell).isNull()
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val token = Token.generate<ADDRESS>()
        consumer.consumeBatch(listOf(addressEvent(token = token, version = 2, city = DENVER)))

        consumer.consumeBatch(listOf(addressEvent(token = token, version = 1, city = CHICAGO)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.city).isEqualTo(DENVER)
        assertThat(saved.sourceVersion).isEqualTo(2L)
    }

    @Test
    fun `consumeBatch replicates a deactivated address`() {
        val token = Token.generate<ADDRESS>()

        consumer.consumeBatch(listOf(addressEvent(token = token, version = 1, city = CHICAGO, active = false)))

        val saved = transactor.callPrimaryReadOnly { fetch(it, token) }
        assertThat(saved.active).isFalse()
        assertThat(saved.city).isEqualTo(CHICAGO)
    }

    @Test
    fun `consumeBatch stores the owning retailer token and clears it when a later event has none`() {
        val token = Token.generate<ADDRESS>()
        val retailerToken = Token.generate<RETAILER>()

        consumer.consumeBatch(
            listOf(addressEvent(token = token, version = 1, city = CHICAGO, retailerToken = retailerToken)),
        )
        assertThat(transactor.callPrimaryReadOnly { fetch(it, token) }.retailerToken).isEqualTo(retailerToken)

        consumer.consumeBatch(listOf(addressEvent(token = token, version = 2, city = CHICAGO)))
        assertThat(transactor.callPrimaryReadOnly { fetch(it, token) }.retailerToken).isNull()
    }

    @Test
    fun `listActiveForRetailer returns the retailer's active addresses ordered by token up to the limit`() {
        val retailerToken = Token.generate<RETAILER>()
        val otherRetailerToken = Token.generate<RETAILER>()
        val activeTokens = List(3) { Token.generate<ADDRESS>() }
        val inactiveToken = Token.generate<ADDRESS>()
        val otherRetailerAddressToken = Token.generate<ADDRESS>()
        val unownedToken = Token.generate<ADDRESS>()

        consumer.consumeBatch(
            activeTokens.map { addressEvent(token = it, version = 1, city = CHICAGO, retailerToken = retailerToken) } +
                addressEvent(
                    token = inactiveToken,
                    version = 1,
                    city = CHICAGO,
                    active = false,
                    retailerToken = retailerToken,
                ) +
                addressEvent(
                    token = otherRetailerAddressToken,
                    version = 1,
                    city = CHICAGO,
                    retailerToken = otherRetailerToken,
                ) +
                addressEvent(token = unownedToken, version = 1, city = CHICAGO),
        )

        val listed = transactor.callPrimaryReadOnly {
            ShippingAddressQueries.listActiveForRetailer(it, retailerToken, maxResults = 10)
        }
        assertThat(listed.map { it.token }).isEqualTo(activeTokens.sortedBy { it.id })

        val limited = transactor.callPrimaryReadOnly {
            ShippingAddressQueries.listActiveForRetailer(it, retailerToken, maxResults = 2)
        }
        assertThat(limited.map { it.token }).isEqualTo(activeTokens.sortedBy { it.id }.take(2))
    }

    @Test
    fun `findActiveRetailerShippingAddress matches only an active address owned by the retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        val ownedToken = Token.generate<ADDRESS>()
        val inactiveToken = Token.generate<ADDRESS>()
        val otherRetailerAddressToken = Token.generate<ADDRESS>()

        consumer.consumeBatch(
            listOf(
                addressEvent(token = ownedToken, version = 1, city = CHICAGO, retailerToken = retailerToken),
                addressEvent(
                    token = inactiveToken,
                    version = 1,
                    city = CHICAGO,
                    active = false,
                    retailerToken = retailerToken,
                ),
                addressEvent(
                    token = otherRetailerAddressToken,
                    version = 1,
                    city = CHICAGO,
                    retailerToken = Token.generate<RETAILER>(),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(ShippingAddressQueries.findActiveRetailerShippingAddress(session, retailerToken, ownedToken)?.token)
                .isEqualTo(ownedToken)
            assertThat(ShippingAddressQueries.findActiveRetailerShippingAddress(session, retailerToken, inactiveToken))
                .isNull()
            assertThat(
                ShippingAddressQueries.findActiveRetailerShippingAddress(session, retailerToken, otherRetailerAddressToken),
            ).isNull()
        }
    }

    private fun fetch(session: ReadSession, token: Token<ADDRESS>): DbShippingAddress {
        return session.createYawnCriteria(DbShippingAddressTable) {
            addEq(it.token, token)
        }.uniqueResult()!!
    }

    private fun addressEvent(
        token: Token<ADDRESS>,
        version: Long,
        city: String,
        active: Boolean = true,
        timeZone: String? = null,
        easyPostAddressId: String? = null,
        h3IndexCell: String? = null,
        retailerToken: Token<RETAILER>? = null,
    ): AddressEvent {
        return AddressEvent(
            token = token,
            version = version,
            active = active,
            retailerToken = retailerToken,
            source = Address.Source.USER,
            name = null,
            address1 = ADDRESS1,
            address2 = null,
            postalCode = POSTAL_CODE,
            city = city,
            stateOrProvince = null,
            country = Country.USA,
            instructions = null,
            timeZone = timeZone,
            easyPostAddressId = easyPostAddressId,
            h3IndexCell = h3IndexCell,
        )
    }
}
