package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.session.CurrentUser
import com.faire.layout.persistence.BrandExclusivityMinimumQueries
import com.faire.money.MoneyChanger
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.proto.data.ExclusivityMinimum
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Produces per-brand exclusivity minimum data, keyed by brand token.
 *
 * The monolith equivalent is `RealBrandExclusivityMinimumBatchProducer`, which reaches the data through
 * `ExclusivityBrandService.findBrandsExclusivityMinimums`. That interface is in
 * `backend-exclusivity-program-api` and unreachable from Layout, and its other methods
 * (`getRecommendedMinimumsAndAnalyticsForBrand`) require DynamoDB, so this reads the replicated
 * [com.faire.layout.persistence.DbBrandExclusivityMinimum] rows directly instead.
 *
 * **Fail-open contract:** brands with no replicated row are deliberately absent from the returned map. The
 * downstream `AVAILABLE` predicate in the monolith's `RealExclusivityAgreementStateBatchProducer` is
 * `brandExclusivityMinimum?.brandExclusivityEnabled != false`, so an absent entry evaluates to exclusivity
 * **enabled**. This matches the monolith and must not be "corrected" here. [ExclusivityAgreementStateProducerGraph]
 * reads it live for the proximity insight availability check, so that answer cannot be trusted until EVA-1210
 * backfills the replica: before then, every brand without a replicated row reads as exclusivity enabled.
 */
@Singleton
internal class BrandExclusivityMinimumBatchProducer @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val moneyChanger: MoneyChanger,
) : Producer {
    @Produces
    fun produces(
        brandTokens: List<Token<BRAND>>,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
        @CurrentUser currencyUnit: CurrencyUnit?,
    ): Map<Token<BRAND>, ExclusivityMinimum> {
        if (shouldSkipExclusivityComputation || currencyUnit == null) {
            return mapOf()
        }

        return transactor.callReplicaReadOnly { session ->
            BrandExclusivityMinimumQueries.findBrandExclusivityMinimums(
                session = session,
                brandTokens = brandTokens.toSet(),
            )
        }.associate { entity ->
            val wire = entity.toWire(wireAdapter)
            entity.brandToken to wire.copy(minimum = wire.minimum?.let { moneyChanger.convert(it, currencyUnit) })
        }
    }
}
