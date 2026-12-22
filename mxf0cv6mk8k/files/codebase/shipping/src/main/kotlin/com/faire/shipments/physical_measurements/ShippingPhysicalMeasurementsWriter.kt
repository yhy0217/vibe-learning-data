package com.faire.shipments.physical_measurements

import com.faire.persistence.WriteSession
import com.faire.proto.data.ShipmentDataSourceEnum.ShipmentDataSource
import com.faire.proto.measurements.Measurements
import com.faire.shipments.DbShipmentPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShippingPhysicalMeasurementsWriter @Inject constructor(
    private val physicalMeasurementsFactory: DbShippingPhysicalMeasurements.Factory,
    private val shipmentPhysicalMeasurementsFactory: DbShipmentPhysicalMeasurements.Factory,
) {
    fun create(
        session: WriteSession,
        measurements: Measurements?,
        dbShipment: DbShippingShipment,
        source: ShipmentDataSource,
    ): DbShippingPhysicalMeasurements? {
        measurements ?: return null

        val dbPhysicalMeasurements = physicalMeasurementsFactory.create(session, measurements)
        shipmentPhysicalMeasurementsFactory.create(
            session = session,
            dbShipment = dbShipment,
            dbPhysicalMeasurements = dbPhysicalMeasurements,
            source = source,
        )
        dbShipment.physicalMeasurements = dbPhysicalMeasurements
        return dbPhysicalMeasurements
    }
}
