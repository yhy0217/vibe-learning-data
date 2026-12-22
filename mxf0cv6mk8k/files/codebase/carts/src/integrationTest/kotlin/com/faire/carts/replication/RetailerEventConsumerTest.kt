package com.faire.carts.replication

import com.faire.address.Country.USA
import com.faire.address.FaireEncodedH3Index
import com.faire.address.LegacyStateOrProvince.CA
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbAddressTable
import com.faire.carts.persistence.DbRetailerTable
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.data.MembershipBenefit
import com.faire.proto.data.StateOrProvince
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.idv.BusinessIdentifier.IdentifierState.DELETED
import com.faire.proto.idv.BusinessIdentifier.IdentifierState.VALID
import com.faire.proto.idv.BusinessIdentifier.IdentifierType.VAT
import com.faire.proto.idv.BusinessIdentifier.ValidationStatusEnum.IdentifierValidationStatus
import com.faire.retailers.BusinessIdentifierEvent
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.MembershipEligibility
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class RetailerEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var insiderEligibilityService: CoreInsiderEligibilityService

    @Test
    fun `upserting retailer`() {
        val retailerToken = Token.generate<RETAILER>()
        val addressToken = Token.generate<ADDRESS>()
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()
        val time1 = clock.currentDateTime()
        val bestLocation = Address(
            token = addressToken.id,
            address1 = "300 California St",
            city = "San Francisco",
            state = "California",
            stateOrProvince = USA_CA,
            postalCode = "94105",
            country = "USA",
            latitude = 37.793450,
            longitude = -122.400340,
        )
        val businessIdentifierEvents = listOf(
            BusinessIdentifierEvent(
                type = VAT,
                value = "12345",
                state = VALID,
                isForDefaultStore = true,
                vatValidationStatus = IdentifierValidationStatus.VALID,
                viesValidationStatus = IdentifierValidationStatus.VALID,
            ),
            BusinessIdentifierEvent(type = VAT, value = null, state = DELETED, isForDefaultStore = true),
            BusinessIdentifierEvent(type = VAT, value = "67890", state = VALID, isForDefaultStore = false),
        )
        val defaultStoreBusinessIdentifierEvent = businessIdentifierEvents
            .single { it.isForDefaultStore == true && it.state == VALID }
        val overrideTokens = listOf(
            brandToken,
        )

        testSetupHelper.createBrand(
            token = brandToken,
        )

        testSetupHelper.createRetailer(
            token = retailerToken,
            bestLocation = bestLocation,
            businessIdentifiers = businessIdentifierEvents,
            overrideBrandTokens = overrideTokens,
            ownerUserToken = userToken,
            bestAddressH3Index = FaireEncodedH3Index("123"),
        )

        clock.advance(3, TimeUnit.HOURS)

        transactor.callReplicaReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()!!
            with(dbRetailer) {
                assertThat(name).isEqualTo("Retailer 1")
                assertThat(token).isEqualTo(retailerToken)
                assertThat(country).isEqualTo(USA)
                assertThat(stateOrProvince).isEqualTo(CA)
                assertThat(shippingCountry).isEqualTo(USA)
                assertThat(shippingStateOrProvince).isEqualTo(USA_CA)
                assertThat(addressCountry).isEqualTo(USA)
                assertThat(addressStateOrProvince).isEqualTo(USA_CA)
                assertThat(bestAddressPostalCode).isEqualTo("94105")
                assertThat(bestAddressH3Index?.h3Index).isEqualTo("123")
                assertThat(currencyUnit).isEqualTo(CurrencyUnit.USD)
                assertThat(firstOrderAt).isNull()
                assertThat(lastOrderAt).isNull()
                assertThat(firstOrderFreeShippingEnabled).isTrue()
                assertThat(employeeGrantedFreeShippingEndAt).isNull()
                assertThat(insiderExperimentState).isNull()
                assertThat(createdAt).isEqualTo(time1)
                assertThat(ownerUserToken).isEqualTo(userToken)
                assertThat(identityConfirmed).isTrue()
                assertThat(isReseller).isNull()
            }

            val businessIdentifier = dbRetailer.businessIdentifiers.first().toBusinessIdentifier()
            assertThat(businessIdentifier.identifierValue).isEqualTo(defaultStoreBusinessIdentifierEvent.value)
            assertThat(businessIdentifier.identifierType).isEqualTo(defaultStoreBusinessIdentifierEvent.type)
            assertThat(businessIdentifier.state).isEqualTo(defaultStoreBusinessIdentifierEvent.state)
            assertThat(businessIdentifier.vatValidationStatus).isEqualTo(IdentifierValidationStatus.VALID)
            assertThat(businessIdentifier.viesValidationStatus).isEqualTo(IdentifierValidationStatus.VALID)

            val consumedLocation = dbRetailer.bestLocation!!
            assertThat(consumedLocation.stateOrProvince).isEqualTo(USA_CA)
            assertThat(consumedLocation.country).isEqualTo(USA)
            assertThat(consumedLocation.postalCode).isEqualTo("94105")
            assertThat(consumedLocation.latitude).isEqualTo(37.793450)
            assertThat(consumedLocation.longitude).isEqualTo(-122.400340)
            assertThat(consumedLocation.city).isEqualTo("San Francisco")

            val overriddenBrand = dbRetailer.orderMinimumOverrideBrands.first()
            assertThat(overriddenBrand.token).isEqualTo(brandToken)
        }

        val time2 = clock.currentDateTime()

        testSetupHelper.updateRetailer(retailerToken) { event ->
            event.copy(
                orderMinimumOverrideBrandTokens = listOf(),
                bestLocation = null,
                lastOrderAt = time2,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()!!
            with(dbRetailer) {
                assertThat(name).isEqualTo("Retailer 1")
                assertThat(token).isEqualTo(retailerToken)
                assertThat(country).isEqualTo(USA)
                assertThat(stateOrProvince).isEqualTo(CA)
                assertThat(shippingCountry).isEqualTo(USA)
                assertThat(shippingStateOrProvince).isEqualTo(StateOrProvince.USA_CA)
                assertThat(addressCountry).isEqualTo(USA)
                assertThat(addressStateOrProvince).isEqualTo(StateOrProvince.USA_CA)
                assertThat(currencyUnit).isEqualTo(CurrencyUnit.USD)
                assertThat(firstOrderAt).isNull()
                assertThat(lastOrderAt).isEqualTo(time2)
                assertThat(firstOrderFreeShippingEnabled).isTrue()
                assertThat(employeeGrantedFreeShippingEndAt).isNull()
                assertThat(insiderExperimentState).isNull()
                assertThat(createdAt).isEqualTo(time1)
                assertThat(ownerUserToken).isEqualTo(userToken)
            }

            val businessIdentifier = dbRetailer.businessIdentifiers.first().toBusinessIdentifier()
            assertThat(businessIdentifier.identifierValue).isEqualTo("12345")
            assertThat(businessIdentifier.identifierType).isEqualTo(VAT)
            assertThat(businessIdentifier.state).isEqualTo(VALID)

            val consumedLocation = dbRetailer.bestLocation
            assertThat(consumedLocation).isNull()

            val overriddenBrands = dbRetailer.orderMinimumOverrideBrands
            assertThat(overriddenBrands).isEmpty()
        }
    }

    @Test
    fun `multiple retailers with the same best location`() {
        // This only happens in staging, due to historic test data.
        val retailerToken1 = Token.generate<RETAILER>()
        val retailerToken2 = Token.generate<RETAILER>()

        val addressToken = Token.generate<ADDRESS>()
        val brandToken = Token.generate<BRAND>()
        val userToken = Token.generate<USER>()
        val bestLocation = Address(
            token = addressToken.id,
            address1 = "300 California St",
            city = "San Francisco",
            state = "California",
            stateOrProvince = USA_CA,
            postalCode = "94105",
            country = "USA",
            latitude = 37.793450,
            longitude = -122.400340,
        )

        testSetupHelper.createBrand(
            token = brandToken,
        )

        val retailer1 = testSetupHelper.createRetailer(
            token = retailerToken1,
            bestLocation = null,
            businessIdentifiers = listOf(),
            overrideBrandTokens = listOf(),
            ownerUserToken = userToken,
        )

        val retailer2 = testSetupHelper.createRetailer(
            token = retailerToken2,
            bestLocation = null,
            businessIdentifiers = listOf(),
            overrideBrandTokens = listOf(),
            ownerUserToken = userToken,
        )

        testSetupHelper.publishBatch(
            retailer1.copy(version = retailer1.version + 1, bestLocation = bestLocation),
            retailer2.copy(version = retailer2.version + 1, bestLocation = bestLocation),
        )

        transactor.callReplicaReadOnly { session ->
            val dbRetailers = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addIn(retailers.token, listOf(retailerToken1, retailerToken2))
            }.list()

            assertThat(dbRetailers.map { it.bestLocation?.token }).containsExactly(addressToken, addressToken)
            assertThat(session.withoutIndexChecking { createYawnCriteria(DbAddressTable).rowCount() }).isEqualTo(1)
        }
    }

    @Test
    fun `replicating a retailer publishes a batch upsert flattened retailer job`() {
        val retailerToken = Token.generate<RETAILER>()

        jobPublisher.clearJobs<BatchUpsertDbRetailerFlattenedJob>()

        testSetupHelper.createRetailer(token = retailerToken)

        assertThat(jobPublisher.publishedJobs<BatchUpsertDbRetailerFlattenedJob>().single().retailerTokens)
            .containsExactly(retailerToken)
    }

    @Test
    fun `updating membership invalidates the cache`() {
        val retailer = testSetupHelper.createRetailer()
        testSetupHelper.grantMembershipEligibility(
            retailer.token,
            MembershipEligibility.MOCK_V4_1999,
            MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_SELECTED,
                freeDutyType = MembershipBenefit.FreeDutyType.FREE_DUTY_SELECTED,
            ),
        )

        val mockBenefit = insiderEligibilityService.getEligibleMembershipBenefit(retailer.token)
        assertThat(mockBenefit!!.freeDutyType).isEqualTo(MembershipBenefit.FreeDutyType.FREE_DUTY_SELECTED)

        testSetupHelper.updateRetailer(retailer.token) { event ->
            event.copy(membershipEligibility = MembershipEligibility.NOT_ELIGIBLE.name)
        }

        val noBenefit = insiderEligibilityService.getEligibleMembershipBenefit(retailer.token)
        assertThat(noBenefit).isNull()
    }

    @Test
    fun `isReseller is synced from RetailerEvent to DbRetailer`() {
        val retailerToken = Token.generate<RETAILER>()

        testSetupHelper.createRetailer(token = retailerToken, isReseller = false)

        transactor.callReplicaReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()!!
            assertThat(dbRetailer.isReseller).isFalse()
            assertThat(dbRetailer.toCartRetailer().isReseller).isFalse()
        }
    }

    @Test
    fun `isReseller is null when absent from RetailerEvent`() {
        val retailerToken = Token.generate<RETAILER>()

        testSetupHelper.createRetailer(token = retailerToken, isReseller = null)

        transactor.callReplicaReadOnly { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, retailerToken)
            }.uniqueResult()!!
            assertThat(dbRetailer.isReseller).isNull()
            assertThat(dbRetailer.toCartRetailer().isReseller).isNull()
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

            assertThat(dbRetailers.getValue(retailer.token).timeZone)
                .isEqualTo(DateTimeZone.forID("America/Denver"))
            assertThat(dbRetailers.getValue(retailerWithoutTimeZone.token).timeZone).isNull()
        }
    }
}
