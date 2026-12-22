package com.faire.catalogs.taxes.events

import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.taxes.service.ClearInvalidTariffCodeHelper
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.taxes.ClearInvalidTariffCodeEvent
import com.faire.taxes.TariffCodeFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TARIFF_CODES)
internal class CatalogsClearInvalidTariffCodeEventConsumer @Inject constructor(
    private val transactor: Transactor,
    private val tariffCodeFetcher: TariffCodeFetcher,
    private val clearInvalidTariffCodeHelper: ClearInvalidTariffCodeHelper,
) : BatchEventConsumer<ClearInvalidTariffCodeEvent> {
    override fun consumeBatch(events: List<ClearInvalidTariffCodeEvent>) {
        for (event in events) {
            consume(event)
        }
    }

    private fun consume(event: ClearInvalidTariffCodeEvent) {
        transactor.callPrimary { session ->
            for (productOptionTokenAndHarmonizedCode in event.identifierAndHarmonizedCodes) {
                val tariffCode = productOptionTokenAndHarmonizedCode.harmonizedCode
                val dbProductOption = ProductOptionQueries.findByToken(
                    session = session,
                    token = productOptionTokenAndHarmonizedCode.productOptionToken,
                )

                // Retrieve this tariffCode's validOverride, if we have an existing KnownTariffCode for it
                val existingKnownTariffCode = tariffCodeFetcher.getKnownTariffCode(tariffCode)
                if (existingKnownTariffCode?.validOverride == true) {
                    // Don't clear the tariff code off the product option if we've overridden to say it's valid.
                    return@callPrimary
                }

                clearInvalidTariffCodeHelper.clearInvalidTariffCodeFromDbProductOption(
                    session = session,
                    dbProductOption = dbProductOption,
                    tariffCode = tariffCode,
                )
            }
        }
    }
}
