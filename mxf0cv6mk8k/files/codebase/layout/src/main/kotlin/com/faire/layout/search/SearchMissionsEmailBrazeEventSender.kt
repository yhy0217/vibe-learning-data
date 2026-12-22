package com.faire.layout.search

import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.SearchMissionsEmailData
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class SearchMissionsEmailEventParameters(
    val searchMissionsEmailData: SearchMissionsEmailData,
) : BrazeEventParameters

@Singleton
@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionsEmailBrazeEventSender @Inject constructor() :
    BrazeEventSender<SearchMissionsEmailEventParameters>() {
    override fun compile(eventParameters: SearchMissionsEmailEventParameters): BrazeCompilationResult {
        if (eventParameters.searchMissionsEmailData.missions.isEmpty()) {
            return BrazeCompilationResult.Skip("No search missions to include in email")
        }
        return BrazeCompilationResult.Success(
            BrazeEventProperties(searchMissionsEmailData = eventParameters.searchMissionsEmailData),
        )
    }
}
