package com.faire.catalogs.pricing_parity.downrank

import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSignalCandidate
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSignalSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import org.joda.time.DateTime

class FakePricingDownrankSignalSource(
    override val signal: PricingDownrankSignal,
    initialCandidates: List<PricingDownrankSignalCandidate> = listOf(),
) : PricingDownrankSignalSource {
    private var configuredCandidates: List<PricingDownrankSignalCandidate> = initialCandidates
    private var failure: (() -> Throwable)? = null
    private val fetchHistory = mutableListOf<FetchCall>()

    data class FetchCall(
        val now: DateTime,
        val brandTokens: Set<Token<BRAND>>?,
    )

    @Synchronized
    fun setCandidates(newCandidates: List<PricingDownrankSignalCandidate>) {
        configuredCandidates = newCandidates
        failure = null
    }

    @Synchronized
    fun failNextFetch(provider: () -> Throwable) {
        failure = provider
    }

    @Synchronized
    fun fetchCalls(): List<FetchCall> = fetchHistory.toList()

    @Synchronized
    override fun fetchFlaggedProducts(
        session: ReadSession,
        now: DateTime,
        brandTokens: Set<Token<BRAND>>?,
    ): List<PricingDownrankSignalCandidate> {
        fetchHistory += FetchCall(now = now, brandTokens = brandTokens)
        val provider = failure
        if (provider != null) {
            failure = null
            throw provider()
        }
        return if (brandTokens == null) {
            configuredCandidates
        } else {
            configuredCandidates.filter { it.brandToken in brandTokens }
        }
    }
}
