package com.faire.product

import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.product.safety.DbBackendAdminProductDelistingReportingParty
import com.faire.proto.product_delisting.ReportingParty
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val REPORTING_PARTY_NAMES = listOf(
    "A24",
    "Adult Swim",
    "Amazon Studios",
    "Apple Studios",
    "Cartoon Network",
    "Comedy Central",
    "DreamWorks Animation",
    "FX Networks",
    "HBO",
    "Lionsgate Entertainment",
    "Lucasfilm Ltd.",
    "Marvel Entertainment",
    "MGM Studios",
    "MTV Entertainment Studios",
    "Netflix",
    "Nickelodeon",
    "Paramount Pictures",
    "Pixar Animation Studios",
    "Sony Music Entertainment",
    "Sony Pictures Entertainment",
    "Studio Ghibli",
    "The Walt Disney Company",
    "Universal Music Group",
    "Universal Pictures",
    "Warner Bros. Discovery",
)

@Singleton
class ReportingPartyTestUtils @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val reportingPartyFactory: DbBackendAdminProductDelistingReportingParty.Factory,
) {
    fun createReportingParties(): List<ReportingParty> {
        return transactor.callPrimary { session ->
            REPORTING_PARTY_NAMES.map { name ->
                val dbReportingParty = reportingPartyFactory.create(
                    session = session,
                    name = name,
                )
                wireAdapter.toWire(dbReportingParty)
            }
        }
    }
}
