package com.faire.catalogs.taxes.service

import com.faire.catalogs.persistence.queries.KnownTariffCodeQueries
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.proto.shipping.KnownTariffCode
import com.faire.taxes.TariffCodeFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsTariffCodeFetcher @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : TariffCodeFetcher {
    override fun getKnownTariffCode(tariffCode: String): KnownTariffCode? {
        return transactor.callPrimaryReadOnly { session ->
            val dbKnownTariffCode = KnownTariffCodeQueries.findOrNull(session, tariffCode)
            dbKnownTariffCode?.let { wireAdapter.toWire(it) }
        }
    }

    override fun getKnownTariffCodes(tariffCodes: Set<String>): List<KnownTariffCode> {
        return transactor.callPrimaryReadOnly { session ->
            KnownTariffCodeQueries.findAllByTariffCodes(session, tariffCodes).map { wireAdapter.toWire(it) }
        }
    }
}
