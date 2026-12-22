package com.faire.shipping.shipments.actions

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.Address
import com.faire.settings.SettingsMutator
import com.faire.settings.ShippingShipmentSetting.EASYPOST_END_SHIPPER_PER_BRAND_ENABLED
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipments.backend_views.DbMigratingShippingBrandView
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.TestShippingBrandCrdbEventSeedModule
import com.faire.shipping.persistence.entities.DbShippingBrand
import com.faire.vendor.easypost.DbEasyPostEndShipper
import com.faire.vendor.easypost.EasyPostEndShipperQueries
import com.faire.vendor.easypost.api.EasyPostShippingClient
import com.faire.vendor.easypost.api.FakeEasyPostShippingClient
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val END_SHIPPER_ID = "es_test_end_shipper"
private val ADDRESS = Address(
    name = "Brand Owner",
    address1 = "123 Main St",
    city = "San Francisco",
    state = "CA",
    postalCode = "94105",
    country = "US",
)
private val CANADA_ADDRESS = Address(
    name = "Brand Owner",
    address1 = "100 Queen St W",
    city = "Toronto",
    state = "ON",
    postalCode = "M5H 2N2",
    country = "CA",
)

@TagProductArea(ProductArea.SHIPPING)
internal class EndShipperAddressUpdaterTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            EntitiesModule(
                DbShippingBrand::class,
                DbMigratingShippingBrandView::class,
                DbEasyPostEndShipper::class,
            ),
            EasyPostClientModule,
            TestShippingBrandCrdbEventSeedModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    private object EasyPostClientModule : KAbstractModule() {
        override fun configure() {
            bind<EasyPostShippingClient>().to<FakeEasyPostShippingClient>()
            // The test rule's default transactor is CockroachDB, so the custom CRDB transactor is aliased to it.
            bind<Transactor>().annotatedWith(CrdbDefaultCustom::class.java).to<Transactor>()
        }
    }

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbEasyPostEndShipperFactory: DbEasyPostEndShipper.Factory

    @Inject
    private lateinit var easyPostShippingClient: FakeEasyPostShippingClient

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var endShipperAddressUpdater: EndShipperAddressUpdater

    @Test
    fun `updates the EasyPost end shipper when the brand has an existing one`() {
        val brandToken = shippingBrandSeeder.create()
        createEndShipper(brandToken, addressToken = null)

        endShipperAddressUpdater.updateEndShipperAddress(brandToken, ADDRESS)

        assertUpdatedToAddress(ADDRESS)
        assertEndShipperRow(brandToken, addressToken = null)
    }

    @Test
    fun `updates the brand's end shipper even when it was registered under a different address`() {
        val brandToken = shippingBrandSeeder.create()
        val registeredAddressToken = Token.generate<TokenType.ADDRESS>()
        createEndShipper(brandToken, addressToken = registeredAddressToken)

        endShipperAddressUpdater.updateEndShipperAddress(
            brandToken,
            ADDRESS.copy(token = Token.generate<TokenType.ADDRESS>().id),
        )

        assertUpdatedToAddress(ADDRESS)
        assertEndShipperRow(brandToken, addressToken = registeredAddressToken)
    }

    @Test
    fun `only updates the end shipper registered under the address when per-brand keying is disabled`() {
        settingsMutator.writeSingleValue(EASYPOST_END_SHIPPER_PER_BRAND_ENABLED, false)
        val brandToken = shippingBrandSeeder.create()
        val registeredAddressToken = Token.generate<TokenType.ADDRESS>()
        createEndShipper(brandToken, addressToken = registeredAddressToken)

        endShipperAddressUpdater.updateEndShipperAddress(
            brandToken,
            ADDRESS.copy(token = Token.generate<TokenType.ADDRESS>().id),
        )
        assertThat(easyPostShippingClient.endShipperUpdates).isEmpty()

        endShipperAddressUpdater.updateEndShipperAddress(brandToken, ADDRESS.copy(token = registeredAddressToken.id))
        assertUpdatedToAddress(ADDRESS)
    }

    @Test
    fun `does not call EasyPost when the brand has no existing end shipper`() {
        val brandToken = shippingBrandSeeder.create()

        endShipperAddressUpdater.updateEndShipperAddress(brandToken, ADDRESS)

        assertThat(easyPostShippingClient.endShipperUpdates).isEmpty()
    }

    @Test
    fun `does not update the end shipper to a non-US address`() {
        val brandToken = shippingBrandSeeder.create()
        createEndShipper(brandToken, addressToken = null)

        endShipperAddressUpdater.updateEndShipperAddress(brandToken, CANADA_ADDRESS)

        assertThat(easyPostShippingClient.endShipperUpdates).isEmpty()
    }

    private fun createEndShipper(brandToken: Token<BRAND>, addressToken: Token<TokenType.ADDRESS>?) {
        transactor.callPrimary { session ->
            dbEasyPostEndShipperFactory.create(
                session = session,
                endShipperId = END_SHIPPER_ID,
                userToken = brandToken.id,
                addressToken = addressToken,
            )
        }
    }

    private fun assertUpdatedToAddress(address: Address) {
        val endShipperUpdate = easyPostShippingClient.endShipperUpdates.single()
        assertThat(endShipperUpdate.endShipperId).isEqualTo(END_SHIPPER_ID)
        with(endShipperUpdate.request.address!!) {
            assertThat(street1).isEqualTo(address.address1)
            assertThat(city).isEqualTo(address.city)
            assertThat(state).isEqualTo(address.state)
            assertThat(zip).isEqualTo(address.postalCode)
            assertThat(country).isEqualTo(address.country)
        }
    }

    private fun assertEndShipperRow(brandToken: Token<BRAND>, addressToken: Token<TokenType.ADDRESS>?) {
        transactor.callPrimaryReadOnly { session ->
            val dbEndShipper = EasyPostEndShipperQueries.getEasyPostEndShipper(session, brandToken)!!
            assertThat(dbEndShipper.endShipperId).isEqualTo(END_SHIPPER_ID)
            assertThat(dbEndShipper.userToken).isEqualTo(brandToken.id)
            assertThat(dbEndShipper.addressToken).isEqualTo(addressToken)
        }
    }
}
