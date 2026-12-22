package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.LAYOUT_SERVICE
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbRetailerTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.data.Membership
import com.faire.proto.data.Membership.State.TRIALING
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val FIRST_ORDER_AT = DateTime(2026, 3, 4, 5, 6)

@MiskTest(startService = true)
@TagProductArea(LAYOUT_SERVICE)
internal class RetailerEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Test
    fun `upserting retailers works correctly`() {
        val originalEvent = testSetupHelper.createRetailer()
        val retailerToken = originalEvent.token
        val expectedReportedCreationTime = Retailer.ReportedCreationTime.STARTED_BETWEEN_5_AND_2_YEAR_AGO
        val updatedEvent = testSetupHelper.updateRetailer(originalEvent.token) { event ->
            event.copy(
                name = "New Name",
                latestMembership = Membership(
                    membershipVersion = 4L,
                    state = TRIALING,
                ),
                bestAddressPostalCode = "12345",
                businessType = "store",
                isSocialSeller = true,
                ownerTokens = listOf("u_honcho".toToken()),
                websiteUrl = "https://trung.com",
                url = "https://business.trung.com",
                reportedCreationTime = expectedReportedCreationTime,
            )
        }
        testSetupHelper.updateRetailer(originalEvent.token, 0L) { event ->
            event.copy(name = "Outdated Name")
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()!!

            assertThat(dbRetailer.token).isEqualTo(updatedEvent.token)
            assertThat(dbRetailer.name).isEqualTo(updatedEvent.name)
            assertThat(dbRetailer.country).isEqualTo(updatedEvent.country)
            assertThat(dbRetailer.bestAddressCountry).isEqualTo(updatedEvent.bestAddressCountry)
            assertThat(dbRetailer.bestAddressState).isEqualTo(updatedEvent.bestAddressState)
            assertThat(dbRetailer.bestAddressPostalCode).isEqualTo(updatedEvent.bestAddressPostalCode)
            assertThat(dbRetailer.insiderExperimentState).isEqualTo(updatedEvent.insiderExperimentState)
            assertThat(dbRetailer.lastOrderAt).isEqualTo(updatedEvent.lastOrderAt)
            assertThat(dbRetailer.latestMembershipState).isEqualTo(TRIALING)
            assertThat(dbRetailer.latestMembershipVersion).isEqualTo(4L)
            assertThat(dbRetailer.cartToken).isEqualTo(updatedEvent.cartToken)
            assertThat(dbRetailer.identityConfirmed).isTrue()
            assertThat(dbRetailer.currency).isEqualTo(CurrencyUnit.USD)
            assertThat(dbRetailer.businessType).isEqualTo("store")
            assertThat(dbRetailer.isSocialSeller).isTrue()
            assertThat(dbRetailer.ownerUserToken?.id).isEqualTo("u_honcho")
            assertThat(dbRetailer.websiteUrl).isEqualTo("https://trung.com")
            assertThat(dbRetailer.url).isEqualTo("https://business.trung.com")
            assertThat(dbRetailer.reportedCreationTime).isEqualTo(expectedReportedCreationTime)
        }
    }

    @Test
    fun `isReseller is synced from RetailerEvent to DbRetailer`() {
        val event = testSetupHelper.createRetailer(isReseller = false)

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, event.token)
            }.uniqueResult()!!
            assertThat(dbRetailer.isReseller).isFalse()
        }
    }

    @Test
    fun `addressToken is synced from the storefront address on RetailerEvent`() {
        val addressToken = Token.generate<ADDRESS>()
        val event = testSetupHelper.createRetailer(
            address = Address(token = addressToken.id, country = "USA"),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, event.token)
            }.uniqueResult()!!
            assertThat(dbRetailer.addressToken).isEqualTo(addressToken)
        }
    }

    @Test
    fun `the storefront coordinates are synced independently of the best address coordinates`() {
        val event = testSetupHelper.createRetailer(
            address = Address(
                token = Token.generate<ADDRESS>().id,
                country = "USA",
                latitude = 45.4215,
                longitude = -75.6972,
            ),
            bestAddressLatitude = 43.4723,
            bestAddressLongitude = -80.5449,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, event.token)
            }.uniqueResult()!!
            assertThat(dbRetailer.addressLatitude).isEqualTo(45.4215)
            assertThat(dbRetailer.addressLongitude).isEqualTo(-75.6972)
            assertThat(dbRetailer.bestAddressLatitude).isEqualTo(43.4723)
            assertThat(dbRetailer.bestAddressLongitude).isEqualTo(-80.5449)
        }
    }

    @Test
    fun `addressToken is null when RetailerEvent carries no storefront address`() {
        val event = testSetupHelper.createRetailer()

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, event.token)
            }.uniqueResult()!!
            assertThat(dbRetailer.addressToken).isNull()
        }
    }

    @Test
    fun `isReseller is null when absent from RetailerEvent`() {
        val event = testSetupHelper.createRetailer(isReseller = null)

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, event.token)
            }.uniqueResult()!!
            assertThat(dbRetailer.isReseller).isNull()
        }
    }

    @Test
    fun `first order free shipping fields are synced from RetailerEvent to DbRetailer and LayoutRetailer`() {
        val originalEvent = testSetupHelper.createRetailer()
        testSetupHelper.updateRetailer(originalEvent.token) { event ->
            event.copy(
                firstOrderAt = FIRST_ORDER_AT,
                firstOrderFreeShippingEnabled = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, originalEvent.token)
            }.uniqueResult()!!

            with(dbRetailer) {
                assertThat(firstOrderAt).isEqualTo(FIRST_ORDER_AT)
                assertThat(firstOrderFreeShippingEnabled).isTrue()
            }
            with(wireAdapter.toWire(dbRetailer)) {
                assertThat(firstOrderAtMillis).isEqualTo(FIRST_ORDER_AT.millis)
                assertThat(firstOrderFreeShippingEnabled).isTrue()
            }
        }
    }

    @Test
    fun `first order free shipping fields fall back to unset when absent from RetailerEvent`() {
        val event = testSetupHelper.createRetailer()

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, event.token)
            }.uniqueResult()!!

            with(dbRetailer) {
                assertThat(firstOrderAt).isNull()
                assertThat(firstOrderFreeShippingEnabled).isNull()
            }
            with(wireAdapter.toWire(dbRetailer)) {
                assertThat(firstOrderAtMillis).isNull()
                assertThat(firstOrderFreeShippingEnabled).isNull()
            }
        }
    }

    @Test
    fun `an event omitting the first order free shipping fields does not clear already synced values`() {
        val originalEvent = testSetupHelper.createRetailer()
        testSetupHelper.updateRetailer(originalEvent.token) { event ->
            event.copy(
                firstOrderAt = FIRST_ORDER_AT,
                firstOrderFreeShippingEnabled = true,
            )
        }

        testSetupHelper.updateRetailer(originalEvent.token) { event ->
            event.copy(
                firstOrderAt = null,
                firstOrderFreeShippingEnabled = null,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, originalEvent.token)
            }.uniqueResult()!!

            with(dbRetailer) {
                assertThat(firstOrderAt).isEqualTo(FIRST_ORDER_AT)
                assertThat(firstOrderFreeShippingEnabled).isTrue()
            }
        }
    }

    @Test
    fun `an explicit false in the event still overwrites a previously synced true`() {
        val originalEvent = testSetupHelper.createRetailer()
        testSetupHelper.updateRetailer(originalEvent.token) { event ->
            event.copy(firstOrderFreeShippingEnabled = true)
        }

        testSetupHelper.updateRetailer(originalEvent.token) { event ->
            event.copy(firstOrderFreeShippingEnabled = false)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, originalEvent.token)
            }.uniqueResult()!!

            assertThat(dbRetailer.firstOrderFreeShippingEnabled).isFalse()
        }
    }

    @Test
    fun `replicates the retailer's time zone`() {
        val retailer = testSetupHelper.createRetailer(timeZone = "America/Denver")
        val retailerWithoutTimeZone = testSetupHelper.createRetailer()

        transactor.callReplicaReadOnly { session ->
            val dbRetailers = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, listOf(retailer.token, retailerWithoutTimeZone.token))
            }.list().associateBy { it.token }

            assertThat(dbRetailers.getValue(retailer.token).timeZone).isEqualTo(DateTimeZone.forID("America/Denver"))
            assertThat(dbRetailers.getValue(retailerWithoutTimeZone.token).timeZone).isNull()
        }
    }
}
