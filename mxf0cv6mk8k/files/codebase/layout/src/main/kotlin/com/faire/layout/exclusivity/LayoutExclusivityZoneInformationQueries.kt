package com.faire.layout.exclusivity

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.ExclusivityZoneInformationQueries
import com.faire.persistence.ReadSession
import com.faire.retailers.RadiusCalculator.FaireProtectionZoneParameters
import com.faire.retailers.ExclusivityZoneInformationQueries as CoreExclusivityZoneInformationQueries

private val logger = Logger.getLogger(ProductArea.EXCLUSIVITY)

internal object LayoutExclusivityZoneInformationQueries : CoreExclusivityZoneInformationQueries {
    override fun getDsDefinedProtectionZoneData(
        session: ReadSession,
        h3Index: String,
        fallBackProtectionZoneData: FaireProtectionZoneParameters,
        exclusivityZoneVersion: Int,
    ): FaireProtectionZoneParameters {
        val dbExclusivityZoneInfo = ExclusivityZoneInformationQueries.findExclusivityZoneInformationByH3IndexOrNull(
            session = session,
            h3Index = h3Index,
            exclusivityZoneVersion = exclusivityZoneVersion,
        )

        if (dbExclusivityZoneInfo == null) {
            logger.warn("Using default FP zone data for $h3Index")
            return fallBackProtectionZoneData
        }

        return FaireProtectionZoneParameters(
            resolution = dbExclusivityZoneInfo.resolution.toInt(),
            layers = dbExclusivityZoneInfo.layers.toInt(),
        )
    }
}
