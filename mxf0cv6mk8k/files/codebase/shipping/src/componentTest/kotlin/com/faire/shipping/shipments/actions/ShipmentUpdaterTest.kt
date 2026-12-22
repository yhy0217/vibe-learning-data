package com.faire.shipping.shipments.actions

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.cache.WireAdapter
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.data.Shipment
import com.faire.proto.easypost.EasyPostTracker
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.ShippingShipmentSetting.ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.DbMigratingShippingAddressViewById
import com.faire.shipments.backend_views.DbMigratingShippingBrandViewById
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.backend_views.DbShippingRetailerViewById
import com.faire.shipments.backend_views.DbShippingShipmentView
import com.faire.shipments.jobs.ShipmentRefreshPublisher
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.ShipmentTrackingDataUpdate
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentUpdaterTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            EntitiesModule(
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbMonolithReplicatedShipment::class,
                DbEasyPostShipment::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingRetailerViewById::class,
                DbShippingShipment::class,
                DbShippingShipmentView::class,
            ),
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `resolves a typed pallet carrier name to the provider when the setting is on`() {
        val stored = updateWithTypedName(Shipment.ShipmentType.PALLET, "AAACOOPER", enabled = true)

        assertThat(stored.provider).isEqualTo(ShipmentCarrier.AAA_COOPER)
        assertThat(stored.brandProvidedName).isEqualTo("AAACOOPER")
    }

    @Test
    fun `resolves a typed parcel carrier name to the provider when the setting is on`() {
        val stored = updateWithTypedName(Shipment.ShipmentType.PARCEL, "Canada Post", enabled = true)

        assertThat(stored.provider).isEqualTo(ShipmentCarrier.CANADA_POST)
        assertThat(stored.brandProvidedName).isEqualTo("Canada Post")
    }

    @Test
    fun `leaves provider null for a pallet-only carrier name on a parcel shipment`() {
        val stored = updateWithTypedName(Shipment.ShipmentType.PARCEL, "AAACOOPER", enabled = true)

        assertThat(stored.provider).isNull()
        assertThat(stored.brandProvidedName).isEqualTo("AAACOOPER")
    }

    @Test
    fun `clears the provider for a typed carrier name when the setting is off`() {
        val stored = updateWithTypedName(Shipment.ShipmentType.PALLET, "AAACOOPER", enabled = false)

        assertThat(stored.provider).isNull()
        assertThat(stored.brandProvidedName).isEqualTo("AAACOOPER")
    }

    @Test
    fun `recomputes the brand-provided tracking code validity against the resolved provider`() {
        val invalid = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "Canada Post",
            enabled = true,
            trackingCode = "NOT-A-VALID-CODE",
        )
        val valid = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "Canada Post",
            enabled = true,
            trackingCode = "123456789012",
        )

        assertThat(invalid.provider).isEqualTo(ShipmentCarrier.CANADA_POST)
        assertThat(invalid.isTrackingCodeValid).isFalse()
        assertThat(valid.isTrackingCodeValid).isTrue()
    }

    @Test
    fun `clears the brand-provided tracking code validity when the edit leaves no resolvable carrier`() {
        val stored = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "Bob's Couriers",
            enabled = true,
            initialValidity = true,
        )

        assertThat(stored.provider).isNull()
        assertThat(stored.isTrackingCodeValid).isNull()
    }

    @Test
    fun `refreshes the brand-provided tracking code validity when the setting is off`() {
        val stored = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = null,
            enabled = false,
            trackingCode = "NOT-A-VALID-CODE",
            initialValidity = true,
        )

        assertThat(stored.provider).isEqualTo(ShipmentCarrier.UPS)
        assertThat(stored.isTrackingCodeValid).isFalse()
    }

    @Test
    fun `ignores the stored tracker's carrier when the brand changes the carrier`() {
        val stored = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "Bob's Couriers",
            enabled = true,
            initialValidity = true,
            provider = null,
            easyPostTracker = EasyPostTracker(id = "trk_previous", carrier = "USPS"),
        )

        assertThat(stored.provider).isNull()
        assertThat(stored.isTrackingCodeValid).isNull()
    }

    @Test
    fun `keeps the validity when the same typed carrier name is resubmitted`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129, true)
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "TRACK123",
                provider = ShipmentCarrier.USPS,
                easyPostTracker = EasyPostTracker(id = "trk_existing", carrier = "USPS"),
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                brandProvidedShippingProviderName = "Bob's Couriers",
            )
            dbShipment.setOwningEntity(brandToken)
            dbShipment.isBrandProvidedTrackingCodeValid = true
            session.update(dbShipment)
            dbShipment.token
        }

        shipmentUpdater().updateShipmentTracking(
            listOf(
                ShipmentTrackingDataUpdate(
                    token = shipmentToken.id,
                    userProvidedShippingProviderName = "Bob's Couriers",
                ),
            ),
        )

        assertThat(readStoredCarrier(shipmentToken).isTrackingCodeValid).isTrue()
    }

    private fun updateWithTypedName(
        shipmentType: Shipment.ShipmentType,
        name: String?,
        enabled: Boolean,
        trackingCode: String? = null,
        initialValidity: Boolean? = null,
        provider: ShipmentCarrier? = ShipmentCarrier.UPS,
        easyPostTracker: EasyPostTracker? = null,
    ): StoredCarrier {
        settingsMutator.writeSingleValue(ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129, enabled)
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session = session,
                trackingCode = "TRACK123",
                provider = provider,
                easyPostTracker = easyPostTracker,
                shipmentType = shipmentType,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
            )
            dbShipment.setOwningEntity(brandToken)
            dbShipment.isBrandProvidedTrackingCodeValid = initialValidity
            session.update(dbShipment)
            dbShipment.token
        }

        shipmentUpdater().updateShipmentTracking(
            listOf(
                ShipmentTrackingDataUpdate(
                    token = shipmentToken.id,
                    userProvidedShippingProviderName = name,
                    trackingCode = trackingCode,
                ),
            ),
        )

        return readStoredCarrier(shipmentToken)
    }

    private fun readStoredCarrier(shipmentToken: Token<SHIPMENT>): StoredCarrier {
        return transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            StoredCarrier(
                provider = dbShipment.provider,
                brandProvidedName = dbShipment.brandProvidedShippingProviderName,
                isTrackingCodeValid = dbShipment.isBrandProvidedTrackingCodeValid,
            )
        }
    }

    private fun shipmentUpdater(): ShipmentUpdater = ShipmentUpdater(
        transactor = transactor,
        clock = TestClock(),
        shipmentRefreshPublisher = mockk<ShipmentRefreshPublisher>(relaxed = true),
        wireAdapter = mockk<WireAdapter>(relaxed = true),
        shippingOwnershipVerifier = mockk<ShippingOwnershipVerifier>(relaxed = true),
        env = FakeEnv(),
        settings = settings,
    )

    private data class StoredCarrier(
        val provider: ShipmentCarrier?,
        val brandProvidedName: String?,
        val isTrackingCodeValid: Boolean?,
    )
}
