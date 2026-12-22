package com.faire.exclusivity

import com.faire.address.AddressFixtures.UWATERLOO_ADDRESS
import com.faire.address.AddressFixtures.WILLIAMS_UWATERLOO_ADDRESS
import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.address.UberH3Index
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.exclusivity_agreement.exclusivity_map.ExclusivityDynamoFetcher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.retailers.retailerToken
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.ExclusivityAgreement
import com.faire.retailers.RadiusCalculator
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.settings.Settings
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.recreateTable
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class LayoutRadiusCalculatorTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var radiusCalculator: RadiusCalculator

    @Inject
    private lateinit var exclusivityAreaBlockCalculator: ExclusivityAreaBlockCalculator

    @Inject
    private lateinit var exclusivityAgreementDynamoFetcher: ExclusivityDynamoFetcher

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var exclusivityCRUDService: TestExclusivityCRUDService

    @Inject
    private lateinit var zipCodeProtector: RetailerZipCodeProtector

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settings: Settings

    fun setup() {
        dynamoDBTableFactory.recreateTable(
            tableName = exclusivityAgreementDynamoFetcher.dynamoTableEntry.tableName,
            key = exclusivityAgreementDynamoFetcher.dynamoTableEntry.getKeySchema(),
        )
    }

    @Test
    fun `protected zip codes are restricted for nam retailers only`() {
        // upload restricted zipcode
        val noExpiryDateZipcode = testSetupHelper.createProtectedZipCode(
            zipCode = "12345",
            brandToken = Token.generate<BRAND>(),
        )
        val usRetailer = retailerUserTesterFactory.create(country = Country.USA, bestPostalCode = "12345")
        val ukRetailer = retailerUserTesterFactory.create(country = Country.GBR, bestPostalCode = "12345")

        // only nam retailer is restricted
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(usRetailer.token)).containsExactly(
            noExpiryDateZipcode.brandToken,
        )
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(ukRetailer.token)).isEmpty()

        // expired zipcode is not restricted
        val withExpiryDateZipcode = testSetupHelper.createProtectedZipCode(
            zipCode = "12345",
            brandToken = Token.generate<BRAND>(),
            expiresAt = clock.currentDateTime().minusDays(1),
        )
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(usRetailer.token)).doesNotContain(
            withExpiryDateZipcode.brandToken,
        )
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(ukRetailer.token)).isEmpty()
    }

    @Test
    fun `brands from neighbour agreements are restricted`() {
        val sameZone1H3Index = radiusCalculator.getValidatedH3FromLatLong(
            UWATERLOO_ADDRESS.latitude,
            UWATERLOO_ADDRESS.longitude,
        )!!
        val sameZone2H3Index = radiusCalculator.getValidatedH3FromLatLong(
            WILLIAMS_UWATERLOO_ADDRESS.latitude,
            WILLIAMS_UWATERLOO_ADDRESS.longitude,
        )!!
        val usRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            bestAddressH3Index = sameZone1H3Index,
        )
        val usBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)

        val exclusivityAgreement = createExclusivityAgreement(usBrand, usRetailer, sameZone1H3Index)

        // same zone us retailer is blocked
        val sameZoneUsRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            bestAddressH3Index = sameZone2H3Index,
        )
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(sameZoneUsRetailer.token)).containsExactly(
            exclusivityAgreement.brandToken,
        )

        // us retailer is blocked by the uk retailer's agreement
        val sameZoneUkRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            bestAddressH3Index = sameZone2H3Index,
        )
        val ukBrand = testSetupHelper.createBrand(basedInCountry = Country.GBR)
        createExclusivityAgreement(ukBrand, sameZoneUkRetailer, sameZone2H3Index)
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(sameZoneUsRetailer.token)).containsExactlyInAnyOrder(
            exclusivityAgreement.brandToken,
            ukBrand.token,
        )

        // cancelled exclusivity agreements are not protected
        cancelExclusivityAgreement(exclusivityAgreement.token)
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(sameZoneUsRetailer.token)).containsExactly(
            ukBrand.token,
        )
    }

    @Test
    fun `brands from neighbour agreements are not restricted for online-only retailers`() {
        val sameZone1H3Index = radiusCalculator.getValidatedH3FromLatLong(
            UWATERLOO_ADDRESS.latitude,
            UWATERLOO_ADDRESS.longitude,
        )!!
        val sameZone2H3Index = radiusCalculator.getValidatedH3FromLatLong(
            WILLIAMS_UWATERLOO_ADDRESS.latitude,
            WILLIAMS_UWATERLOO_ADDRESS.longitude,
        )!!
        val usRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            bestAddressH3Index = sameZone1H3Index,
        )
        val usBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)

        val exclusivityAgreement = createExclusivityAgreement(usBrand, usRetailer, sameZone1H3Index)

        // only brick and mortar retailer is blocked
        val brickAndMortarRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            bestAddressH3Index = sameZone2H3Index,
        )
        val onlineRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            bestAddressH3Index = sameZone2H3Index,
            businessType = "ONLINE ONLY",
        )
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(brickAndMortarRetailer.token)).containsExactly(
            exclusivityAgreement.brandToken,
        )
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(onlineRetailer.token)).isEmpty()
    }

    @Test
    fun `fd retailer bypass blocked zipcode, do not bypass agreement`() {
        val h3Index = radiusCalculator.getValidatedH3FromLatLong(
            UWATERLOO_ADDRESS.latitude,
            UWATERLOO_ADDRESS.longitude,
        )!!
        val faireDirectRetailer1 = retailerUserTesterFactory.create(
            country = Country.USA,
            bestPostalCode = "12345",
            bestAddressH3Index = h3Index,
        )
        val faireDirectRetailer2 = retailerUserTesterFactory.create(
            country = Country.USA,
            bestPostalCode = "12345",
            bestAddressH3Index = h3Index,
        )
        val noRelationshipRetailer = retailerUserTesterFactory.create(
            country = Country.USA,
            bestPostalCode = "12345",
            bestAddressH3Index = h3Index,
        )
        val usBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)

        // upload restricted zipcode
        testSetupHelper.createProtectedZipCode(
            zipCode = "12345",
            brandToken = usBrand.token,
        )

        testSetupHelper.createFaireDirectRelationship(
            brandToken = usBrand.token,
            retailerToken = faireDirectRetailer1.getRetailer().retailerToken()!!,
            confirmedAt = clock.currentDateTime(),
            confirmationReason = BrandRelationship.ConfirmationReason.SIGNED_UP,
        )
        testSetupHelper.createFaireDirectRelationship(
            brandToken = usBrand.token,
            retailerToken = faireDirectRetailer2.getRetailer().retailerToken()!!,
            confirmedAt = clock.currentDateTime(),
            confirmationReason = BrandRelationship.ConfirmationReason.SIGNED_UP,
        )

        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(faireDirectRetailer1.token)).isEmpty()
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(faireDirectRetailer2.token)).isEmpty()

        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(noRelationshipRetailer.token))
            .containsExactly(usBrand.token)

        createExclusivityAgreement(usBrand, faireDirectRetailer1, h3Index)
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(faireDirectRetailer2.token))
            .containsExactly(usBrand.token)
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `brand restrictions are empty for retailers not replicated to the layout service without error`() {
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer("r_123".toToken())).isNull()
        assertThat(
            TestWarningAppender.takeLastMessagesContaining(
                "Retailer exclusivity calculation before replicated to layout service: r_123",
            ),
        ).isNotEmpty()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `retailer cache invalidation event`() {
        val exclusivityH3Index = FaireEncodedH3Index("025264403330177777")
        val retailer = retailerUserTesterFactory.create(bestAddressH3Index = exclusivityH3Index)
        val brand1 = testSetupHelper.createBrand(basedInCountry = Country.USA)
        val brand2 = testSetupHelper.createBrand(basedInCountry = Country.USA)

        // locked brands are generated correctly after creation
        createExclusivityAgreement(
            brand = brand1,
            retailer = retailerUserTesterFactory.create(bestAddressH3Index = exclusivityH3Index),
            h3Index = exclusivityH3Index,
        )
        assertThat(zipCodeProtector.getBrands(retailer.token)).containsExactly(brand1.token)

        // before cache invalidation after a new agreement is signed, there is stale data
        createExclusivityAgreement(
            brand = brand2,
            retailer = retailerUserTesterFactory.create(bestAddressH3Index = exclusivityH3Index),
            h3Index = exclusivityH3Index,
        )
        assertThat(zipCodeProtector.getBrands(retailer.token)).containsExactly(brand1.token)

        // after cache invalidation, blocked brands are updated
        eventBus.simulatePublish(InvalidateRetailerExclusivityEvent(retailer.token))
        assertThat(zipCodeProtector.getBrands(retailer.token)).containsExactlyInAnyOrder(brand1.token, brand2.token)
    }

    @ParameterizedTest
    @EnumSource(value = ExclusivityAgreement.State::class, names = ["ACTIVE", "PENDING"])
    fun `active and pending agreement holders are never area-blocked for their own brand`(
        state: ExclusivityAgreement.State,
    ) {
        val h3Index = waterlooH3Index()
        val holder = retailerUserTesterFactory.create(country = Country.USA, bestAddressH3Index = h3Index)
        val neighbour = retailerUserTesterFactory.create(country = Country.USA, bestAddressH3Index = h3Index)
        val brand = testSetupHelper.createBrand(basedInCountry = Country.USA)

        createExclusivityAgreement(brand, holder, h3Index, state = state)

        assertThat(exclusivityAreaBlockCalculator.getBlockedBrandsForRetailer(holder.token)!!.areaBlocked)
            .doesNotContain(brand.token)
        assertThat(radiusCalculator.getRestrictedBrandsForRetailer(holder.token))
            .doesNotContain(brand.token)
        assertThat(exclusivityAreaBlockCalculator.getBlockedBrandsForRetailer(neighbour.token)!!.areaBlocked)
            .contains(brand.token)
    }

    @ParameterizedTest
    @EnumSource(
        value = ExclusivityAgreement.State::class,
        names = [
            "CONCLUDED",
            "CANCELED",
            "REJECTED",
            "RETAILER_PAYMENT_FAILED",
            "BRAND_PAYOUT_FAILED",
            "PROCESSING_PAYMENTS",
        ],
    )
    fun `stale DynamoDB entries for agreements without exclusivity protection do not area-block neighbours`(
        staleState: ExclusivityAgreement.State,
    ) {
        val h3Index = waterlooH3Index()
        val holder = retailerUserTesterFactory.create(country = Country.USA, bestAddressH3Index = h3Index)
        val neighbour = retailerUserTesterFactory.create(country = Country.USA, bestAddressH3Index = h3Index)
        val staleBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)
        val activeBrand = testSetupHelper.createBrand(basedInCountry = Country.USA)

        createExclusivityAgreement(staleBrand, holder, h3Index, state = staleState)
        createExclusivityAgreement(activeBrand, holder, h3Index, state = ExclusivityAgreement.State.ACTIVE)

        val blocked = exclusivityAreaBlockCalculator.getBlockedBrandsForRetailer(neighbour.token)!!
        assertThat(blocked.areaBlocked)
            .contains(activeBrand.token)
            .doesNotContain(staleBrand.token)
    }

    @Test
    fun `protected zip code still reports zipCodeBlocked when retailer holds an active agreement without Faire Direct`() {
        val h3Index = waterlooH3Index()
        val protectedZipCode = "54321"
        val holder = retailerUserTesterFactory.create(
            country = Country.USA,
            bestPostalCode = protectedZipCode,
            bestAddressH3Index = h3Index,
        )
        val brand = testSetupHelper.createBrand(basedInCountry = Country.USA)
        testSetupHelper.createProtectedZipCode(zipCode = protectedZipCode, brandToken = brand.token)
        createExclusivityAgreement(brand, holder, h3Index, state = ExclusivityAgreement.State.ACTIVE)

        with(exclusivityAreaBlockCalculator.getBlockedBrandsForRetailer(holder.token)!!) {
            assertThat(areaBlocked).doesNotContain(brand.token)
            assertThat(zipCodeBlocked).contains(brand.token)
        }
    }

    private fun waterlooH3Index(): FaireEncodedH3Index {
        return radiusCalculator.getValidatedH3FromLatLong(
            UWATERLOO_ADDRESS.latitude,
            UWATERLOO_ADDRESS.longitude,
        )!!
    }

    private fun createExclusivityAgreement(
        brand: BrandEvent,
        retailer: RetailerUserTester,
        h3Index: FaireEncodedH3Index,
        state: ExclusivityAgreement.State = ExclusivityAgreement.State.ACTIVE,
    ): ExclusivityAgreementEvent {
        val agreement = testSetupHelper.createExclusivityAgreement(
            brandToken = brand.token,
            retailerToken = retailer.token,
            state = state,
            startAt = clock.currentDateTime(),
            endAt = clock.currentDateTime().plusYears(1),
            applicableGeoIndex = h3Index,
        )
        val (retailerH3Index, impactedH3Indexes) = transactor.callPrimary { session ->
            val faireH3Index = RetailerQueries.findByToken(session, retailer.token).bestAddressH3Index!!
            val retailerH3Index = radiusCalculator.decodeToH3StringFormat(faireH3Index)
            Pair(retailerH3Index, getImpactedDynamoCellKeysForRetailer(session, retailer.token))
        }
        exclusivityCRUDService.addAgreementToNodes(
            originIndex = retailerH3Index,
            brandToken = brand.token,
            agreementToken = agreement.token,
            h3Indexes = impactedH3Indexes,
        )
        return agreement
    }

    private fun getImpactedDynamoCellKeysForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): List<UberH3Index> {
        val dbRetailer = RetailerQueries.findByToken(session, retailerToken)
        val uberH3Index = radiusCalculator.decodeToH3StringFormat(dbRetailer.bestAddressH3Index!!)
        return radiusCalculator.getRawH3IndexesBasedOnZoneData(
            h3Index = uberH3Index,
            faireProtectionZoneParameters = radiusCalculator.getDefaultProtectionZoneData(null, settings),
        )
    }

    private fun cancelExclusivityAgreement(token: Token<EXCLUSIVITY_AGREEMENT>) {
        val exclusivityAgreement = testSetupHelper.updateExclusivityAgreement(token) { oldAgreement ->
            oldAgreement.copy(
                state = ExclusivityAgreement.State.CANCELED,
                endAt = clock.currentDateTime().plusYears(1),
            )
        }
        val protectedCells = transactor.callReplicaReadOnly { session ->
            getImpactedDynamoCellKeysForRetailer(session, exclusivityAgreement.retailerToken!!)
        }
        exclusivityCRUDService
            .removeAgreementFromNodes(exclusivityAgreement.brandToken, exclusivityAgreement.token, protectedCells)
    }
}
