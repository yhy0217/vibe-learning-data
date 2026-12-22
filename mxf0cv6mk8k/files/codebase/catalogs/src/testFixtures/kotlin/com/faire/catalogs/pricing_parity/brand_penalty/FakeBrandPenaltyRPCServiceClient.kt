package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.brands.proto.ActiveBrandPenalty
import com.faire.brands.proto.ApplyBrandPenaltyRequest
import com.faire.brands.proto.ApplyBrandPenaltyResponse
import com.faire.brands.proto.BrandPenalty
import com.faire.brands.proto.BrandPenaltyRPCServiceClient
import com.faire.brands.proto.BrandPenaltyReason
import com.faire.brands.proto.BrandPenaltySource
import com.faire.brands.proto.BrandPenaltyType
import com.faire.brands.proto.GetActivePenaltiesRequest
import com.faire.brands.proto.GetActivePenaltiesResponse
import com.faire.brands.proto.GetPenaltyHistoryRequest
import com.faire.brands.proto.GetPenaltyHistoryResponse
import com.faire.brands.proto.ListActivePenaltiesRequest
import com.faire.brands.proto.ListActivePenaltiesResponse
import com.faire.brands.proto.RemoveBrandPenaltyRequest
import com.faire.brands.proto.RemoveBrandPenaltyResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PENALTY
import com.faire.common.grpc.TestGrpcCall
import com.faire.common.test.ResettableFake
import com.faire.core.time.Clock
import com.squareup.wire.GrpcCall
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class FakeBrandPenaltyRPCServiceClient @Inject internal constructor(
    private val clock: Clock,
) : BrandPenaltyRPCServiceClient, ResettableFake {
    private val penalties = mutableListOf<BrandPenalty>()
    private val getActivePenaltiesRequests = mutableListOf<GetActivePenaltiesRequest>()
    private val applyPenaltyRequests = mutableListOf<ApplyBrandPenaltyRequest>()
    private val penaltyTokensByIdempotencyKey = mutableMapOf<String, String>()
    private var failure: (() -> Throwable)? = null

    @Synchronized
    override fun reset() {
        penalties.clear()
        getActivePenaltiesRequests.clear()
        applyPenaltyRequests.clear()
        penaltyTokensByIdempotencyKey.clear()
        failure = null
    }

    @Synchronized
    fun addPenalty(
        brandToken: Token<BRAND>,
        penaltyType: BrandPenaltyType = BrandPenaltyType.SEARCH_DOWNRANK,
        startsAt: DateTime = clock.currentDateTime(),
        endsAt: DateTime? = null,
    ): BrandPenalty {
        val penalty = BrandPenalty(
            token = Token.generate<BRAND_PENALTY>().id,
            brandToken = brandToken.id,
            penaltyType = penaltyType,
            reason = BrandPenaltyReason.MSRP_REPEAT_VIOLATOR,
            source = BrandPenaltySource.CATALOGS_PRICING_PARITY,
            evidenceAsOf = startsAt.millis,
            startsAt = startsAt.millis,
            endsAt = endsAt?.millis,
            createdAt = clock.currentTimeMillis(),
        )
        penalties += penalty
        return penalty
    }

    @Synchronized
    fun failAllCalls(provider: () -> Throwable) {
        failure = provider
    }

    @Synchronized
    fun takeGetActivePenaltiesRequests(): List<GetActivePenaltiesRequest> {
        val requests = getActivePenaltiesRequests.toList()
        getActivePenaltiesRequests.clear()
        return requests
    }

    @Synchronized
    fun takeApplyPenaltyRequests(): List<ApplyBrandPenaltyRequest> {
        val requests = applyPenaltyRequests.toList()
        applyPenaltyRequests.clear()
        return requests
    }

    override fun ListActivePenalties(): GrpcCall<ListActivePenaltiesRequest, ListActivePenaltiesResponse> =
        fakeGrpc { request ->
            val afterBrandToken = request.afterBrandToken
            val page = inEffectPenalties()
                .asSequence()
                .filter { it.penaltyType == request.penaltyType }
                .sortedBy { it.brandToken }
                .filter { afterBrandToken == null || it.brandToken!! > afterBrandToken }
                .take(request.pageSize ?: Int.MAX_VALUE)
                .toList()
            ListActivePenaltiesResponse(
                penalties = page.map { it.toActive() },
                nextAfterBrandToken = page.lastOrNull()?.brandToken,
            )
        }

    override fun GetActivePenalties(): GrpcCall<GetActivePenaltiesRequest, GetActivePenaltiesResponse> =
        fakeGrpc { request ->
            getActivePenaltiesRequests += request
            val brandTokens = request.brandTokens.toSet()
            GetActivePenaltiesResponse(
                penalties = inEffectPenalties().filter { it.brandToken in brandTokens }.map { it.toActive() },
            )
        }

    override fun GetPenaltyHistory(): GrpcCall<GetPenaltyHistoryRequest, GetPenaltyHistoryResponse> =
        fakeGrpc { request ->
            GetPenaltyHistoryResponse(
                penalties = penalties.filter { it.brandToken == request.brandToken }.sortedByDescending { it.createdAt },
            )
        }

    override fun ApplyPenalty(): GrpcCall<ApplyBrandPenaltyRequest, ApplyBrandPenaltyResponse> =
        fakeGrpc { request ->
            applyPenaltyRequests += request
            val idempotencyKey = checkNotNull(request.idempotencyKey)
            penaltyTokensByIdempotencyKey[idempotencyKey]?.let { existingToken ->
                return@fakeGrpc ApplyBrandPenaltyResponse(
                    penaltyToken = existingToken,
                    outcome = ApplyBrandPenaltyResponse.Outcome.ALREADY_EXISTS,
                )
            }
            val inEffect = inEffectPenalties()
                .filter { it.brandToken == request.brandToken && it.penaltyType == request.penaltyType }
                .filter { it.endsAt == null || (request.endsAt != null && it.endsAt!! >= request.endsAt!!) }
            if (inEffect.flatMap { programsFor(it.reason) }.containsAll(programsFor(request.reason))) {
                inEffect.minByOrNull { it.startsAt!! }?.let { covering ->
                    return@fakeGrpc ApplyBrandPenaltyResponse(
                        penaltyToken = covering.token,
                        outcome = ApplyBrandPenaltyResponse.Outcome.ALREADY_EXISTS,
                    )
                }
            }
            val suppressingRemoval = penalties
                .filter { penalty ->
                    penalty.brandToken == request.brandToken &&
                        penalty.penaltyType == request.penaltyType &&
                        penalty.removedAt != null &&
                        penalty.removedAt!! > request.evidenceAsOf!!
                }
                .maxByOrNull { it.removedAt!! }
            if (suppressingRemoval != null) {
                return@fakeGrpc ApplyBrandPenaltyResponse(
                    penaltyToken = suppressingRemoval.token,
                    outcome = ApplyBrandPenaltyResponse.Outcome.SUPPRESSED_BY_REMOVAL,
                )
            }
            val penalty = BrandPenalty(
                token = Token.generate<BRAND_PENALTY>().id,
                brandToken = request.brandToken,
                penaltyType = request.penaltyType,
                reason = request.reason,
                source = request.source,
                sourceRefs = request.sourceRefs,
                evidenceAsOf = request.evidenceAsOf,
                startsAt = request.startsAt,
                endsAt = request.endsAt,
                createdAt = clock.currentTimeMillis(),
            )
            penalties += penalty
            penaltyTokensByIdempotencyKey[idempotencyKey] = checkNotNull(penalty.token)
            ApplyBrandPenaltyResponse(
                penaltyToken = penalty.token,
                outcome = ApplyBrandPenaltyResponse.Outcome.CREATED,
            )
        }

    override fun RemovePenalty(): GrpcCall<RemoveBrandPenaltyRequest, RemoveBrandPenaltyResponse> =
        fakeGrpc { request ->
            val index = penalties.indexOfFirst { it.token == request.penaltyToken }
            check(index >= 0) { "Unknown penalty ${request.penaltyToken}" }
            val removed = penalties[index].copy(
                removedAt = clock.currentTimeMillis(),
                removedBy = request.removedBy,
                removalReason = request.removalReason,
            )
            penalties[index] = removed
            RemoveBrandPenaltyResponse(penalty = removed)
        }

    private fun inEffectPenalties(): List<BrandPenalty> {
        val now = clock.currentTimeMillis()
        return penalties.filter {
            it.removedAt == null && it.startsAt!! <= now && (it.endsAt == null || it.endsAt!! > now)
        }
    }

    private fun programsFor(reason: BrandPenaltyReason?): Set<BrandPenaltyReason> = when (reason) {
        BrandPenaltyReason.COMBINED_REPEAT_VIOLATOR ->
            setOf(BrandPenaltyReason.WSP_REPEAT_VIOLATOR, BrandPenaltyReason.MSRP_REPEAT_VIOLATOR)
        BrandPenaltyReason.WSP_REPEAT_VIOLATOR, BrandPenaltyReason.MSRP_REPEAT_VIOLATOR -> setOf(reason)
        BrandPenaltyReason.BRAND_PENALTY_REASON_UNKNOWN, null -> setOf()
    }

    private fun BrandPenalty.toActive(): ActiveBrandPenalty =
        ActiveBrandPenalty(brandToken = brandToken, penaltyType = penaltyType, endsAt = endsAt)

    private fun <REQ : Any, RES : Any> fakeGrpc(handler: (REQ) -> RES): GrpcCall<REQ, RES> =
        TestGrpcCall.makeGrpcCall { request ->
            synchronized(this) {
                failure?.let { throw it() }
                handler(request)
            }
        }
}
