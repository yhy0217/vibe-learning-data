package com.faire.shipping.shipments.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.Address
import com.faire.shipments.backend_views.DbMigratingShippingBrandView
import com.faire.shipping.backend_views.DbTestShippingBrand
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.TestShippingBrandEventSeedModule
import com.faire.shipping.proto.UpdateEndShipperAddressRpcRequest
import com.faire.vendor.easypost.DbEasyPostEndShipper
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

@TagProductArea(ProductArea.SHIPPING)
internal class UpdateEndShipperAddressRPCActionTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withMigrationResourcePath("db/migration/com/faire/backend")
        .extraModules(
            EntitiesModule(
                DbTestShippingBrand::class,
                DbMigratingShippingBrandView::class,
                DbEasyPostEndShipper::class,
            ),
            EasyPostClientModule,
            TestShippingBrandEventSeedModule,
        )
        .build()

    private object EasyPostClientModule : KAbstractModule() {
        override fun configure() {
            bind<EasyPostShippingClient>().to<FakeEasyPostShippingClient>()
            // This test runs on MySQL, so the custom CRDB transactor is aliased to the default one.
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
    private lateinit var action: UpdateEndShipperAddressRPCAction

    @Test
    fun `updates the end shipper for a session-less backend caller such as a job`() {
        val brandToken = shippingBrandSeeder.create()
        transactor.callPrimary { session ->
            dbEasyPostEndShipperFactory.create(
                session = session,
                endShipperId = END_SHIPPER_ID,
                userToken = brandToken.id,
                addressToken = null,
            )
        }

        action.UpdateEndShipperAddress(
            UpdateEndShipperAddressRpcRequest(brandToken = brandToken.id, address = ADDRESS),
        )

        val endShipperUpdate = easyPostShippingClient.endShipperUpdates.single()
        assertThat(endShipperUpdate.endShipperId).isEqualTo(END_SHIPPER_ID)
        assertThat(endShipperUpdate.request.address?.street1).isEqualTo(ADDRESS.address1)
    }
}
