package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.proto.easypost.EasyPostTracker
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.SettingsMutator
import com.faire.settings.ShippingShipmentSetting.ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentPhysicalMeasurementsQueries
import com.faire.shipments.factory.ShipmentEntityWriteRequest
import com.faire.shipments.factory.ShipmentEntityWriter
import com.faire.shipments.jobs.UpdateOrderShipmentJob
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.shipping.proto.ShipmentToUpdate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentEntityWriterTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var shipmentEntityWriter: ShipmentEntityWriter

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `updateShipment enqueues a tracker-refresh job directly when the tracking code changes`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    trackingCode = "1Z-NEW-CODE",
                ),
            )
        }

        val job = jobPublisher.lastPublishedJob(UpdateOrderShipmentJob::class.java)
        assertThat(job.shipmentTokens).containsExactly(shipmentToken)
    }

    @Test
    fun `applyService writes when shipment service is null`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    service = "Ground",
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.service).isEqualTo("Ground")
        }
    }

    @Test
    fun `applyService leaves value alone on mismatch`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session, service = "Ground").token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    service = "Express",
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.service).isEqualTo("Ground")
        }
    }

    @Test
    fun `createShipment marks brand-provided tracking code valid for a supported carrier`() {
        val shipmentToken = transactor.callPrimary { session ->
            createBrandProvidedShipment(session, provider = ShipmentCarrier.FEDEX, trackingCode = "9999 9999 9999")
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.isBrandProvidedTrackingCodeValid).isTrue()
        }
    }

    @Test
    fun `createShipment marks brand-provided tracking code invalid for a supported carrier`() {
        val shipmentToken = transactor.callPrimary { session ->
            createBrandProvidedShipment(session, provider = ShipmentCarrier.FEDEX, trackingCode = "ABCD EFGH IJKL")
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.isBrandProvidedTrackingCodeValid).isFalse()
        }
    }

    @Test
    fun `createShipment leaves tracking validity null when no carrier can be resolved`() {
        val shipmentToken = transactor.callPrimary { session ->
            createBrandProvidedShipment(session, provider = null, trackingCode = "9999 9999 9999")
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.isBrandProvidedTrackingCodeValid).isNull()
        }
    }

    @Test
    fun `createShipment does not compute tracking validity when the label is not brand-purchased`() {
        val shipmentToken = transactor.callPrimary { session ->
            createBrandProvidedShipment(
                session,
                provider = ShipmentCarrier.FEDEX,
                trackingCode = "9999 9999 9999",
                labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.isBrandProvidedTrackingCodeValid).isNull()
        }
    }

    @Test
    fun `updateShipment applies trackingCodeHasAssociatedShipments and measurements`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        val result = transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    trackingCodeHasAssociatedShipments = true,
                    measurements = Measurements(
                        weight = 5.0,
                        massUnit = MassUnit.POUNDS,
                        length = 12.0,
                        width = 8.0,
                        height = 6.0,
                        distanceUnit = DistanceUnit.INCHES,
                    ),
                    measurementsSource = ShipmentDataSource.FEDEX_TRACK_API,
                ),
            )
        }

        assertThat(result.wroteNewMeasurements).isTrue()
        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.trackingCodeHasAssociatedShipments).isTrue()

            val measurements = checkNotNull(dbShipment.physicalMeasurements).toWire(wireAdapter)
            assertThat(measurements.weight).isEqualTo(5.0)
            assertThat(measurements.massUnit).isEqualTo(MassUnit.POUNDS)
            assertThat(measurements.length).isEqualTo(12.0)
            assertThat(measurements.width).isEqualTo(8.0)
            assertThat(measurements.height).isEqualTo(6.0)
            assertThat(measurements.distanceUnit).isEqualTo(DistanceUnit.INCHES)

            val links = ShipmentPhysicalMeasurementsQueries.findByShipmentToken(session, shipmentToken)
            assertThat(links.single().source).isEqualTo(ShipmentDataSource.FEDEX_TRACK_API)
        }
    }

    @Test
    fun `updateShipment preserves existing dimensions on a weight-only update`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    measurements = Measurements(
                        weight = 5.0,
                        massUnit = MassUnit.POUNDS,
                        length = 12.0,
                        width = 8.0,
                        height = 6.0,
                        distanceUnit = DistanceUnit.INCHES,
                    ),
                    measurementsSource = ShipmentDataSource.FEDEX_TRACK_API,
                ),
            )
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    measurements = Measurements(weight = 9.0, massUnit = MassUnit.POUNDS),
                    measurementsSource = ShipmentDataSource.FEDEX_TRACK_API,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val measurements = ShippingShipmentQueries.findByToken(session, shipmentToken)
                .physicalMeasurements!!.toWire(wireAdapter)
            assertThat(measurements.weight).isEqualTo(9.0)
            assertThat(measurements.massUnit).isEqualTo(MassUnit.POUNDS)
            assertThat(measurements.length).isEqualTo(12.0)
            assertThat(measurements.width).isEqualTo(8.0)
            assertThat(measurements.height).isEqualTo(6.0)
            assertThat(measurements.distanceUnit).isEqualTo(DistanceUnit.INCHES)
        }
    }

    @Test
    fun `updateShipment preserves existing weight on a dimension-only update`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    measurements = Measurements(
                        weight = 5.0,
                        massUnit = MassUnit.POUNDS,
                        length = 12.0,
                        width = 8.0,
                        height = 6.0,
                        distanceUnit = DistanceUnit.INCHES,
                    ),
                    measurementsSource = ShipmentDataSource.FEDEX_TRACK_API,
                ),
            )
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    measurements = Measurements(
                        length = 20.0,
                        width = 8.0,
                        height = 6.0,
                        distanceUnit = DistanceUnit.INCHES,
                    ),
                    measurementsSource = ShipmentDataSource.FEDEX_TRACK_API,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val measurements = ShippingShipmentQueries.findByToken(session, shipmentToken)
                .physicalMeasurements!!.toWire(wireAdapter)
            assertThat(measurements.weight).isEqualTo(5.0)
            assertThat(measurements.massUnit).isEqualTo(MassUnit.POUNDS)
            assertThat(measurements.length).isEqualTo(20.0)
            assertThat(measurements.distanceUnit).isEqualTo(DistanceUnit.INCHES)
        }
    }

    @Test
    fun `updateShipment applies retailerCurrency when set`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session, retailerCurrency = USD).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    retailerCurrency = "CAD",
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.retailerCurrency).isEqualTo(CAD)
        }
    }

    @Test
    fun `updateShipment leaves retailerCurrency alone when unset`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session, retailerCurrency = USD).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(shipmentToken = shipmentToken.id),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.retailerCurrency).isEqualTo(USD)
        }
    }

    @Test
    fun `createShipment persists palletCount`() {
        val shipmentToken = transactor.callPrimary { session ->
            shipmentEntityWriter.createShipment(
                session,
                ShipmentEntityWriteRequest(
                    provider = null,
                    trackingCode = null,
                    trackingCodeUpdatedAt = clock.currentDateTime(),
                    isShipWithFaire = false,
                    labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                    fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                    retailerCurrency = USD,
                    brandCurrency = USD,
                    destinationAddressToken = null,
                    palletCount = 2,
                ),
            ).token
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.palletCount).isEqualTo(2)
        }
    }

    @Test
    fun `updateShipment applies palletCount when set`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session, palletCount = 1).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    palletCount = 4,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.palletCount).isEqualTo(4)
        }
    }

    @Test
    fun `updateShipment leaves palletCount alone when unset`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session, palletCount = 1).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(shipmentToken = shipmentToken.id),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.palletCount).isEqualTo(1)
        }
    }

    @Test
    fun `createShipment persists shipmentType and defaults it to PARCEL`() {
        val (palletToken, parcelToken) = transactor.callPrimary { session ->
            val pallet = shipmentEntityWriter.createShipment(
                session,
                soyoWriteRequest().copy(shipmentType = Shipment.ShipmentType.PALLET),
            )
            val parcel = shipmentEntityWriter.createShipment(session, soyoWriteRequest())
            pallet.token to parcel.token
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(ShippingShipmentQueries.findByToken(session, palletToken).shipmentType)
                .isEqualTo(Shipment.ShipmentType.PALLET)
            assertThat(ShippingShipmentQueries.findByToken(session, parcelToken).shipmentType)
                .isEqualTo(Shipment.ShipmentType.PARCEL)
        }
    }

    @Test
    fun `createShipment puts shipmentType on the replication event`() {
        val event = transactor.callPrimary { session ->
            shipmentEntityWriter.createShipment(
                session,
                soyoWriteRequest().copy(shipmentType = Shipment.ShipmentType.PALLET),
            )
        }

        assertThat(event.shipmentType).isEqualTo(Shipment.ShipmentType.PALLET)
    }

    @Test
    fun `updateShipment applies shipmentType when set`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    shipmentType = Shipment.ShipmentType.PALLET,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.shipmentType).isEqualTo(Shipment.ShipmentType.PALLET)
        }
    }

    @Test
    fun `updateShipment leaves shipmentType alone when unset or unknown`() {
        val shipmentToken = transactor.callPrimary { session ->
            dbShipmentFactory.create(session, shipmentType = Shipment.ShipmentType.PALLET).token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(session, ShipmentToUpdate(shipmentToken = shipmentToken.id))
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    shipmentType = Shipment.ShipmentType.SHIPMENT_TYPE_UNKNOWN,
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            assertThat(dbShipment.shipmentType).isEqualTo(Shipment.ShipmentType.PALLET)
        }
    }

    @Test
    fun `createShipment resolves a typed pallet carrier name to the provider and keeps the typed name`() {
        val stored = createWithTypedName(Shipment.ShipmentType.PALLET, "AAACOOPER")

        assertThat(stored.provider).isEqualTo(ShipmentCarrier.AAA_COOPER)
        assertThat(stored.brandProvidedName).isEqualTo("AAACOOPER")
    }

    @Test
    fun `createShipment resolves a typed parcel carrier name to the provider and keeps the typed name`() {
        val stored = createWithTypedName(Shipment.ShipmentType.PARCEL, "fedex")

        assertThat(stored.provider).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(stored.brandProvidedName).isEqualTo("fedex")
    }

    @Test
    fun `createShipment leaves provider null for a pallet-only carrier name on a parcel shipment`() {
        val stored = createWithTypedName(Shipment.ShipmentType.PARCEL, "AAACOOPER")

        assertThat(stored.provider).isNull()
        assertThat(stored.brandProvidedName).isEqualTo("AAACOOPER")
    }

    @Test
    fun `createShipment does not resolve a typed carrier name when the setting is off`() {
        val pallet = createWithTypedName(Shipment.ShipmentType.PALLET, "AAACOOPER", enabled = false)
        val parcel = createWithTypedName(Shipment.ShipmentType.PARCEL, "fedex", enabled = false)

        assertThat(pallet.provider).isNull()
        assertThat(pallet.brandProvidedName).isEqualTo("AAACOOPER")
        assertThat(parcel.provider).isNull()
        assertThat(parcel.brandProvidedName).isEqualTo("fedex")
    }

    @Test
    fun `createShipment keeps an explicit provider when the setting is off`() {
        val stored = createWithTypedName(
            Shipment.ShipmentType.PARCEL,
            "fedex",
            enabled = false,
            provider = ShipmentCarrier.UPS,
        )

        assertThat(stored.provider).isEqualTo(ShipmentCarrier.UPS)
    }

    @Test
    fun `updateShipment resolves a typed pallet carrier name using the stored shipment type`() {
        val stored = updateWithTypedName(Shipment.ShipmentType.PALLET, "AAACOOPER")

        assertThat(stored.provider).isEqualTo(ShipmentCarrier.AAA_COOPER)
        assertThat(stored.brandProvidedName).isEqualTo("AAACOOPER")
    }

    @Test
    fun `updateShipment resolves a typed parcel carrier name using the stored shipment type`() {
        val stored = updateWithTypedName(Shipment.ShipmentType.PARCEL, "FedEx")

        assertThat(stored.provider).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(stored.brandProvidedName).isEqualTo("FedEx")
    }

    @Test
    fun `updateShipment leaves provider null for a pallet-only carrier name on a parcel shipment`() {
        val stored = updateWithTypedName(Shipment.ShipmentType.PARCEL, "AAACOOPER")

        assertThat(stored.provider).isNull()
        assertThat(stored.brandProvidedName).isEqualTo("AAACOOPER")
    }

    @Test
    fun `updateShipment does not resolve a typed carrier name when the setting is off`() {
        val pallet = updateWithTypedName(Shipment.ShipmentType.PALLET, "AAACOOPER", enabled = false)
        val parcel = updateWithTypedName(Shipment.ShipmentType.PARCEL, "FedEx", enabled = false)

        assertThat(pallet.provider).isNull()
        assertThat(pallet.brandProvidedName).isEqualTo("AAACOOPER")
        assertThat(parcel.provider).isNull()
        assertThat(parcel.brandProvidedName).isEqualTo("FedEx")
    }

    @Test
    fun `updateShipment resolves a typed carrier name using the shipment type in the request over the stored one`() {
        val parcelToPallet = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "AAACOOPER",
            requestShipmentType = Shipment.ShipmentType.PALLET,
        )
        val palletToParcel = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PALLET,
            name = "AAACOOPER",
            requestShipmentType = Shipment.ShipmentType.PARCEL,
        )

        assertThat(parcelToPallet.provider).isEqualTo(ShipmentCarrier.AAA_COOPER)
        assertThat(palletToParcel.provider).isNull()
    }

    @Test
    fun `createShipment validates the tracking code against a carrier resolved from a typed display name`() {
        val enabled = createWithTypedName(Shipment.ShipmentType.PARCEL, "Canada Post", trackingCode = "INVALID")
        val disabled = createWithTypedName(
            Shipment.ShipmentType.PARCEL,
            "Canada Post",
            enabled = false,
            trackingCode = "INVALID",
        )

        assertThat(enabled.provider).isEqualTo(ShipmentCarrier.CANADA_POST)
        assertThat(enabled.isTrackingCodeValid).isFalse()
        assertThat(disabled.provider).isNull()
        assertThat(disabled.isTrackingCodeValid).isNull()
    }

    @Test
    fun `updateShipment validates the tracking code against a carrier resolved from a typed display name`() {
        val enabled = updateWithTypedName(Shipment.ShipmentType.PARCEL, "Canada Post", trackingCode = "INVALID")
        val disabled = updateWithTypedName(
            Shipment.ShipmentType.PARCEL,
            "Canada Post",
            enabled = false,
            trackingCode = "INVALID",
        )

        assertThat(enabled.provider).isEqualTo(ShipmentCarrier.CANADA_POST)
        assertThat(enabled.isTrackingCodeValid).isFalse()
        assertThat(disabled.provider).isNull()
        assertThat(disabled.isTrackingCodeValid).isNull()
    }

    @Test
    fun `updateShipment clears the brand-provided tracking code validity when the edit leaves no resolvable carrier`() {
        val settingOn = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "Bob's Couriers",
            enabled = true,
            initialValidity = true,
        )
        val settingOff = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "Bob's Couriers",
            enabled = false,
            initialValidity = false,
        )

        assertThat(settingOn.provider).isNull()
        assertThat(settingOn.isTrackingCodeValid).isNull()
        assertThat(settingOff.provider).isNull()
        assertThat(settingOff.isTrackingCodeValid).isNull()
    }

    @Test
    fun `updateShipment ignores the stored tracker's carrier when the brand changes the carrier`() {
        val stored = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "Bob's Couriers",
            initialValidity = true,
            easyPostTracker = EasyPostTracker(id = "trk_previous", carrier = "USPS"),
        )

        assertThat(stored.provider).isNull()
        assertThat(stored.isTrackingCodeValid).isNull()
    }

    @Test
    fun `updateShipment keeps the cleared validity on a later update that does not change the carrier`() {
        val stored = updateWithTypedName(
            shipmentType = Shipment.ShipmentType.PARCEL,
            name = "Bob's Couriers",
            initialValidity = true,
            easyPostTracker = EasyPostTracker(id = "trk_previous", carrier = "USPS"),
            nonCarrierFollowUp = true,
        )

        assertThat(stored.isTrackingCodeValid).isNull()
    }

    @Test
    fun `updateShipment keeps the validity when the same typed carrier name is resubmitted`() {
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session,
                provider = ShipmentCarrier.USPS,
                easyPostTracker = EasyPostTracker(id = "trk_existing", carrier = "USPS"),
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                brandOwnerToken = Token.generate<BRAND>(),
                brandProvidedShippingProviderName = "Bob's Couriers",
            )
            dbShipment.isBrandProvidedTrackingCodeValid = true
            session.update(dbShipment)
            dbShipment.token
        }

        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    brandProvidedShippingProviderName = "Bob's Couriers",
                ),
            )
        }

        assertThat(readStoredCarrier(shipmentToken).isTrackingCodeValid).isTrue()
    }

    @Test
    fun `typed carrier names are not resolved for a brand that is not enabled`() {
        settingsMutator.writeConfiguration(ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129) {
            segments {
                testSegment("enabled") { directValue { true } }
                default { directValue { false } }
            }
        }
        val enabledBrand = Token.generate<BRAND>()
        val otherBrand = Token.generate<BRAND>()
        settingsMutator.override(enabledBrand, ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129, "enabled")

        val enabled = createWithTypedName(Shipment.ShipmentType.PARCEL, "fedex", brandToken = enabledBrand, configure = false)
        val other = createWithTypedName(Shipment.ShipmentType.PARCEL, "fedex", brandToken = otherBrand, configure = false)

        assertThat(enabled.provider).isEqualTo(ShipmentCarrier.FEDEX)
        assertThat(other.provider).isNull()
    }

    private data class StoredCarrier(
        val provider: ShipmentCarrier?,
        val brandProvidedName: String?,
        val isTrackingCodeValid: Boolean? = null,
    )

    private fun createWithTypedName(
        shipmentType: Shipment.ShipmentType,
        name: String,
        enabled: Boolean = true,
        provider: ShipmentCarrier? = null,
        brandToken: Token<BRAND> = Token.generate(),
        configure: Boolean = true,
        trackingCode: String? = null,
    ): StoredCarrier {
        if (configure) settingsMutator.writeSingleValue(ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129, enabled)
        val shipmentToken = transactor.callPrimary { session ->
            shipmentEntityWriter.createShipment(
                session,
                soyoWriteRequest().copy(
                    provider = provider,
                    trackingCode = trackingCode,
                    brandOwnerToken = brandToken,
                    shipmentType = shipmentType,
                    palletCount = if (shipmentType == Shipment.ShipmentType.PALLET) 1 else null,
                    brandProvidedShippingProviderName = name,
                ),
            ).token
        }
        return readStoredCarrier(shipmentToken)
    }

    private fun updateWithTypedName(
        shipmentType: Shipment.ShipmentType,
        name: String,
        enabled: Boolean = true,
        requestShipmentType: Shipment.ShipmentType? = null,
        trackingCode: String? = null,
        initialValidity: Boolean? = null,
        easyPostTracker: EasyPostTracker? = null,
        nonCarrierFollowUp: Boolean = false,
    ): StoredCarrier {
        settingsMutator.writeSingleValue(ENABLE_BRAND_PROVIDED_CARRIER_PROVIDER_RESOLUTION_261129, enabled)
        val shipmentToken = transactor.callPrimary { session ->
            val dbShipment = dbShipmentFactory.create(
                session,
                easyPostTracker = easyPostTracker,
                shipmentType = shipmentType,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                brandOwnerToken = Token.generate<BRAND>(),
            )
            dbShipment.isBrandProvidedTrackingCodeValid = initialValidity
            session.update(dbShipment)
            dbShipment.token
        }
        transactor.callPrimary { session ->
            shipmentEntityWriter.updateShipment(
                session,
                ShipmentToUpdate(
                    shipmentToken = shipmentToken.id,
                    brandProvidedShippingProviderName = name,
                    shipmentType = requestShipmentType,
                    trackingCode = trackingCode,
                ),
            )
        }
        if (nonCarrierFollowUp) {
            transactor.callPrimary { session ->
                shipmentEntityWriter.updateShipment(
                    session,
                    ShipmentToUpdate(shipmentToken = shipmentToken.id, palletCount = 2),
                )
            }
        }
        return readStoredCarrier(shipmentToken)
    }

    private fun readStoredCarrier(shipmentToken: Token<SHIPMENT>): StoredCarrier {
        return transactor.callReplicaReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByToken(session, shipmentToken)
            StoredCarrier(
                provider = dbShipment.provider,
                brandProvidedName = dbShipment.brandProvidedShippingProviderName,
                isTrackingCodeValid = dbShipment.isBrandProvidedTrackingCodeValid,
            )
        }
    }

    private fun soyoWriteRequest(): ShipmentEntityWriteRequest {
        return ShipmentEntityWriteRequest(
            provider = null,
            trackingCode = null,
            trackingCodeUpdatedAt = clock.currentDateTime(),
            isShipWithFaire = false,
            labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
            fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
            retailerCurrency = USD,
            brandCurrency = USD,
            destinationAddressToken = null,
        )
    }

    private fun createBrandProvidedShipment(
        session: WriteSession,
        provider: ShipmentCarrier?,
        trackingCode: String?,
        labelPurchasedBy: Shipment.LabelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
    ): Token<SHIPMENT> {
        return shipmentEntityWriter.createShipment(
            session,
            ShipmentEntityWriteRequest(
                provider = provider,
                trackingCode = trackingCode,
                trackingCodeUpdatedAt = clock.currentDateTime(),
                isShipWithFaire = false,
                labelPurchasedBy = labelPurchasedBy,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN,
                retailerCurrency = USD,
                brandCurrency = USD,
                destinationAddressToken = null,
            ),
        ).token
    }
}
