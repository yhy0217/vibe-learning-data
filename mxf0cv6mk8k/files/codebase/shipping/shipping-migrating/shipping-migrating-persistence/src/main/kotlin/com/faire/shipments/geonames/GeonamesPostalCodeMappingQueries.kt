package com.faire.shipments.geonames

import com.faire.address.Country
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.StateOrProvince
import com.faire.yawn.query.YawnQueryOrder

private const val QUERY_BATCH_SIZE = 500

/**
 * Queries for [DbGeonamesPostalCodeMapping].
 */
object GeonamesPostalCodeMappingQueries {
    fun findByCountryAndStateOrProvince(
        session: ReadSession,
        country: Country,
        stateOrProvince: StateOrProvince,
    ): List<DbGeonamesPostalCodeMapping> {
        return session.createYawnCriteria(DbGeonamesPostalCodeMappingTable) { geonamesPostalCodeMapping ->
            addEq(geonamesPostalCodeMapping.country, country)
            addEq(geonamesPostalCodeMapping.stateOrProvince, stateOrProvince)
        }.listBatched(
            batchSize = QUERY_BATCH_SIZE,
            orders = listOf { YawnQueryOrder.asc(token) },
        )
    }
}
