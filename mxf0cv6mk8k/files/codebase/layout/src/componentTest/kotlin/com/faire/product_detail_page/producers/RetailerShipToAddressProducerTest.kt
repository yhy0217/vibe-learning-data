package com.faire.product_detail_page.producers

import com.faire.address.AddressEvent
import com.faire.address.Country
import com.faire.address.LatLong
import com.faire.address.createAddress
import com.faire.brand.BrandMinimums
import com.faire.brand.FakeBrandMinimums
import com.faire.brand.createUser
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.LayoutAppConfig
import com.faire.layout.LayoutEntitiesModule
import com.faire.layout.LayoutIndexSuppressionsTestModule
import com.faire.layout.migrating.LayoutServiceConstants.LAYOUT_APP_NAME
import com.faire.layout.persistence.DbAddress
import com.faire.layout.persistence.DbRetailerStore
import com.faire.layout.replication.RetailerEventConsumer
import com.faire.layout.replication.RetailerStoreDefaultsEventConsumer
import com.faire.layout.replication.UserEventConsumer
import com.faire.layout.shipments.RetailerShipToAddressPrecedenceContractTest
import com.faire.layout.shipments.RetailerShipToAddressScenario
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.proto.data.Address
import com.faire.proto.data.Retailer
import com.faire.proto.data.StateOrProvince
import com.faire.retailers.LayoutAvailableMembershipDataLoader
import com.faire.retailers.RetailerStoreEvent
import com.faire.retailers.createRetailer
import com.faire.retailers.createRetailerStore
import com.faire.retailers.createRetailerStoreDefaults
import com.faire.retailers.insider.CoreInsiderEligibilityService
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private const val OWNER_POSTAL_CODE = "02108"
private const val DETAIL_CITY = "Brooklyn"
private const val DETAIL_POSTAL_CODE = "11201"
private const val DETAIL_LATITUDE = 40.6932
private const val DETAIL_LONGITUDE = -73.9897

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RetailerShipToAddressProducerTest : RetailerShipToAddressPrecedenceContractTest() {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<LayoutAppConfig>(LAYOUT_APP_NAME, TESTING)
            install(ConfigModule.create(LAYOUT_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = LAYOUT_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(LAYOUT_APP_NAME))
            install(LayoutEntitiesModule)
            install(LayoutIndexSuppressionsTestModule)
            install(ServiceEventFixtureModule)
            bind<BrandMinimums>().toInstance(FakeBrandMinimums())
            bind<CoreInsiderEligibilityService.DataLoader>().to<LayoutAvailableMembershipDataLoader>()
            install(
                BatchEventConsumerModule.create<
                    BatchReplicatedExposedEntityEventConsumer<DbAddress, AddressEvent, ADDRESS>,
                    >(
                    productArea = ProductArea.SHIPPING,
                ),
            )
            install(
                BatchEventConsumerModule.create<
                    BatchReplicatedExposedEntityEventConsumer<DbRetailerStore, RetailerStoreEvent, RETAILER_STORE>,
                    >(
                    productArea = ProductArea.SHIPPING,
                ),
            )
            install(BatchEventConsumerModule.create<RetailerStoreDefaultsEventConsumer>())
            install(BatchEventConsumerModule.create<UserEventConsumer>())
            install(BatchEventConsumerModule.create<RetailerEventConsumer>())
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var producer: RetailerShipToAddressProducer

    override fun resolvePostalCode(scenario: RetailerShipToAddressScenario): String? {
        val retailerToken = Token.generate<RETAILER>()
        val activeAddressToken = serviceEventFixture.createAddress(
            postalCode = ACTIVE_POSTAL_CODE,
            country = Country.USA,
        ).token.takeIf { scenario.userHasActiveAddress }
        val user = serviceEventFixture.createUser(
            retailerToken = retailerToken,
            defaultShippingAddressToken = activeAddressToken,
        )
        serviceEventFixture.createRetailer(eventIdentifier = retailerToken)
        if (scenario.retailerHasDefaultAddress) {
            val defaultAddress = serviceEventFixture.createAddress(
                postalCode = DEFAULT_POSTAL_CODE,
                country = Country.USA,
            )
            val defaultStore = serviceEventFixture.createRetailerStore(retailerToken = retailerToken, default = true)
            serviceEventFixture.createRetailerStoreDefaults(
                retailerStoreToken = defaultStore.token,
                defaultShippingAddress = Address(token = defaultAddress.token.id, country = Country.USA.name),
            )
        }

        val sessionData = if (scenario.isLoggedIn) {
            FakeRetailerSessionData(retailerToken = retailerToken, userToken = user.token)
        } else {
            FakeLoggedOutSessionData
        }

        return producer.produces(
            retailer = retailerOf(scenario, retailerToken),
            sessionData = sessionData,
        ).value?.postalCode
    }

    @Test
    fun `resolves the session user's active address rather than the retailer owner's`() {
        val retailerToken = Token.generate<RETAILER>()
        val activeAddress = serviceEventFixture.createAddress(postalCode = ACTIVE_POSTAL_CODE, country = Country.USA)
        val ownerAddress = serviceEventFixture.createAddress(postalCode = OWNER_POSTAL_CODE, country = Country.USA)
        val sessionUser = serviceEventFixture.createUser(
            retailerToken = retailerToken,
            defaultShippingAddressToken = activeAddress.token,
        )
        val ownerUser = serviceEventFixture.createUser(
            retailerToken = retailerToken,
            defaultShippingAddressToken = ownerAddress.token,
        )
        serviceEventFixture.createRetailer(eventIdentifier = retailerToken, ownerTokens = listOf(ownerUser.token))

        val result = producer.produces(
            retailer = Retailer(token = retailerToken.id, ownerUserToken = ownerUser.token.id),
            sessionData = FakeRetailerSessionData(retailerToken = retailerToken, userToken = sessionUser.token),
        )

        assertThat(result.value!!.postalCode).isEqualTo(ACTIVE_POSTAL_CODE)
    }

    @Test
    fun `produces no address when neither replicated tables nor the retailer supplies one`() {
        val retailerToken = Token.generate<RETAILER>()
        serviceEventFixture.createRetailer(eventIdentifier = retailerToken)

        val result = producer.produces(
            retailer = Retailer(token = retailerToken.id),
            sessionData = FakeRetailerSessionData(retailerToken = retailerToken),
        )

        assertThat(result.value).isNull()
    }

    @Test
    fun `preserves all ShippingCostAddressData fields from replicated DbAddress`() {
        val retailerToken = Token.generate<RETAILER>()
        val address = serviceEventFixture.createAddress(
            country = Country.USA,
            postalCode = DETAIL_POSTAL_CODE,
            city = DETAIL_CITY,
            stateOrProvince = StateOrProvince.USA_NY,
            latitude = DETAIL_LATITUDE,
            longitude = DETAIL_LONGITUDE,
            uspsType = Address.UspsType.COMMERCIAL,
        )
        val user = serviceEventFixture.createUser(
            retailerToken = retailerToken,
            defaultShippingAddressToken = address.token,
        )
        serviceEventFixture.createRetailer(eventIdentifier = retailerToken)

        val result = producer.produces(
            retailer = Retailer(token = retailerToken.id),
            sessionData = FakeRetailerSessionData(retailerToken = retailerToken, userToken = user.token),
        ).value!!

        with(result) {
            assertThat(token).isEqualTo(address.token)
            assertThat(country).isEqualTo(Country.USA)
            assertThat(state).isEqualTo(StateOrProvince.USA_NY)
            assertThat(city).isEqualTo(DETAIL_CITY)
            assertThat(postalCode).isEqualTo(DETAIL_POSTAL_CODE)
            assertThat(latLong).isEqualTo(LatLong(latitude = DETAIL_LATITUDE, longitude = DETAIL_LONGITUDE))
            assertThat(uspsType).isEqualTo(Address.UspsType.COMMERCIAL)
        }
    }
}
