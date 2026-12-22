package com.faire.catalogs.pricing_parity.cooldown.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.cache.InMemoryCacheProvider
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.PostCommitTaskClassification
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

private const val MAX_CACHE_SIZE = 15_000L

private data class CycleReplay(
    val restores: Map<Token<BRAND_PRICING_ISSUE_CYCLE>, CooldownRestore>,
    val added: Map<PricingProgram, TypedCooldown>,
)

/**
 * Which programs are currently in a cooldown window for a brand, and when each window ends.
 *
 * [cooldownExpirations] holds open-cycle blocks, post-close cooldowns, and exemptions in
 * one map. [blockedPrograms] is the set of programs still inside an unexpired window.
 */
internal data class BrandPricingIssueCooldowns(
    val cooldownExpirations: Map<PricingProgram, DateTime> = mapOf(),
    val cooldownTypes: Map<PricingProgram, CooldownType> = mapOf(),
) {
    val blockedPrograms: Set<PricingProgram> = cooldownExpirations.keys
}

/**
 * Stops a brand from starting a new pricing-issue cycle while it is still cooling down
 * from a previous one, or while an open-cycle block is in effect.
 *
 * [getCooldowns] is the read path for remaining cooldown windows. [blockForOpenCycle] and
 * [moveOpenCycleBlock] write the open-cycle block. [startCooldownsFor] records cooldowns
 * after a cycle closes. [refresh] cleans up windows that have already ended. Open-cycle
 * blocks, post-close cooldowns, and exemptions share [BrandPricingIssueCooldowns.cooldownExpirations].
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCooldownService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val cooldownFactory: DbBrandPricingIssueCooldown.Factory,
    inMemoryCacheProvider: InMemoryCacheProvider,
) {
    private val cooldownsCache = inMemoryCacheProvider.getCache<Token<BRAND>, BrandPricingIssueCooldowns>(
        cacheLoader = ::getCooldownsUncached,
        cacheName = "BrandPricingIssueCooldownService.cooldowns",
        recordMetrics = true,
        expireAfterWrite = Duration.ofMinutes(1),
        maxCacheSize = MAX_CACHE_SIZE,
    )

    /**
     * Unexpired cooldown windows for this brand.
     *
     * Expired cooldowns are ignored, so this stays correct even if cleanup has not run yet.
     * Open-cycle blocks, post-close cooldowns, and exemptions are all included. Brands with
     * no stored cooldown are treated as fully eligible.
     */
    fun getCooldowns(brandToken: Token<BRAND>): BrandPricingIssueCooldowns =
        cooldownsCache.get(brandToken)

    /** Uncached [getCooldowns], read from the primary. */
    fun getCooldownsUncached(brandToken: Token<BRAND>): BrandPricingIssueCooldowns =
        transactor.callPrimaryReadOnly { session -> loadCooldowns(session, brandToken, clock.currentDateTime()) }

    /** Uncached [getCooldowns] as of [now], read in the caller's session. */
    fun loadCooldowns(session: ReadSession, brandToken: Token<BRAND>, now: DateTime): BrandPricingIssueCooldowns =
        BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
            ?.toUnexpiredCooldowns(now)
            ?: BrandPricingIssueCooldowns()

    fun findBrandsBlockedFor(
        program: PricingProgram,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return transactor.callPrimaryReadOnly { session ->
            val now = clock.currentDateTime()
            BrandPricingIssueCooldownQueries.findByBrandTokens(session, brandTokens)
                .filter { program in it.toUnexpiredCooldowns(now).blockedPrograms }
                .mapToSet { it.brandToken }
        }
    }

    /**
     * Starts cooldowns after a cycle of [closingProgram] closes.
     *
     * Closing an enforcement cycle cools other enforcement programs for 90 days and
     * remediation programs for 30. Closing a remediation cycle cools every program for
     * 30 days. If the brand already has a later end date for a program, that later date
     * is kept.
     */
    fun startCooldownsFor(
        brandToken: Token<BRAND>,
        closingProgram: PricingProgram,
    ) {
        transactor.callPrimary { session ->
            startCooldownsFor(session, brandToken, closingProgram, clock.currentDateTime())
        }
    }

    fun startCooldownsFor(
        session: WriteSession,
        brandToken: Token<BRAND>,
        closingProgram: PricingProgram,
        startsAt: DateTime,
    ) {
        mergeCooldowns(
            session = session,
            brandToken = brandToken,
            incoming = BrandPricingIssueCooldownCalculator.typed(
                expirations = BrandPricingIssueCooldownCalculator.expirationsAfterClose(closingProgram, startsAt),
                type = CooldownType.CLOSED_CYCLE,
            ),
            now = clock.currentDateTime(),
        )
        invalidateCooldownsAfterCommit(session, brandToken)
    }

    fun restoreFromCycles(
        session: WriteSession,
        cycles: List<DbBrandPricingIssueCycle>,
        now: DateTime,
        dryRun: Boolean,
    ): Map<Token<BRAND_PRICING_ISSUE_CYCLE>, CooldownRestore> = buildMap {
        for ((brandToken, brandCycles) in cycles.groupBy { it.brandToken }) {
            val replay = replayCycles(
                session = session,
                brandToken = brandToken,
                cycles = brandCycles,
                now = now,
            )
            putAll(replay.restores)
            if (replay.added.isNotEmpty() && !dryRun) {
                mergeCooldowns(session, brandToken, replay.added, now)
                invalidateCooldownsAfterCommit(session, brandToken)
            }
        }
    }

    fun setExemption(
        brandToken: Token<BRAND>,
        programs: Set<PricingProgram>,
        expiresAt: DateTime,
        actorUserToken: Token<USER>,
        reason: String,
    ) {
        require(programs.isNotEmpty()) { "At least one program is required to set an exemption" }
        val now = clock.currentDateTime()
        require(expiresAt.isAfter(now)) { "Exemption expiry must be in the future" }
        transactor.callPrimary { session ->
            BrandQueries.findByToken(session, brandToken)
            val floor = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
                ?.let { BrandPricingIssueCooldownCalculator.exemptionFloor(it.cooldownExpirations, now) }
            if (floor != null && !expiresAt.isAfter(floor)) {
                throw badRequest(
                    message = "Exemption expiry must be after $floor, the latest current cooldown expiry",
                    fieldName = "expiresAt",
                    entityToken = brandToken,
                )
            }
            mergeCooldowns(
                session = session,
                brandToken = brandToken,
                incoming = programs.associateWith { TypedCooldown(expiresAt, CooldownType.MANUAL) },
                now = now,
            )
        }
        cooldownsCache.invalidate(brandToken)
        logger.info(
            "pricing_enforcement_exemption_granted",
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "programs" to programs.map { it.name }.sorted(),
                "expiresAt" to expiresAt.toString(),
                "reason" to reason,
                "actorUserToken" to actorUserToken.id,
            ),
        )
    }

    fun revokeExemption(
        brandToken: Token<BRAND>,
        programs: Set<PricingProgram>,
        actorUserToken: Token<USER>,
        reason: String,
    ) {
        require(programs.isNotEmpty()) { "At least one program is required to revoke an exemption" }
        transactor.callPrimary { session ->
            val now = clock.currentDateTime()
            val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
            val revokedPrograms = dbCooldown
                ?.let {
                    BrandPricingIssueCooldownCalculator.activeManualPrograms(it.cooldownExpirations, it.cooldownTypes, now)
                }
                .orEmpty()
                .intersect(programs)
            if (dbCooldown == null || revokedPrograms.isEmpty()) {
                throw notFound(
                    entityToken = brandToken,
                    message = "No active pricing exemption to revoke for $programs",
                )
            }
            dbCooldown.replaceCooldowns(
                programs = dbCooldown.cooldownPrograms - revokedPrograms,
                expirations = dbCooldown.cooldownExpirations - revokedPrograms,
                types = dbCooldown.cooldownTypes - revokedPrograms,
            )
            val replay = replayCycles(
                session = session,
                brandToken = brandToken,
                cycles = BrandPricingIssueCycleQueries.findWithCooldownByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    cooldownStartsOnOrAfter = BrandPricingIssueCooldownCalculator.earliestUnexpiredCooldownStart(now),
                ),
                now = now,
            )
            dbCooldown.mergeIn(replay.added, now)
            updateOrDeleteIfEmpty(session, dbCooldown)
        }
        cooldownsCache.invalidate(brandToken)
        logger.info(
            "pricing_enforcement_exemption_revoked",
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "programs" to programs.map { it.name }.sorted(),
                "reason" to reason,
                "actorUserToken" to actorUserToken.id,
            ),
        )
    }

    /**
     * Removes cooldowns that have already ended.
     *
     * If nothing remains, the brand's cooldown record is deleted. Missing brands
     * are ignored.
     */
    fun refresh(brandToken: Token<BRAND>) {
        transactor.callPrimary { session ->
            val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
                ?: return@callPrimary
            dbCooldown.pruneExpiredCooldowns(clock.currentDateTime())
            updateOrDeleteIfEmpty(session, dbCooldown)
        }
        cooldownsCache.invalidate(brandToken)
    }

    fun blockForOpenCycle(
        session: WriteSession,
        brandToken: Token<BRAND>,
        expiresAt: DateTime,
    ) {
        mergeCooldowns(
            session = session,
            brandToken = brandToken,
            incoming = BrandPricingIssueCooldownCalculator.typed(
                expirations = BrandPricingIssueCooldownCalculator.expirationsForOpenCycle(expiresAt),
                type = CooldownType.OPEN_CYCLE,
            ),
            now = clock.currentDateTime(),
        )
        invalidateCooldownsAfterCommit(session, brandToken)
    }

    fun moveOpenCycleBlock(
        session: WriteSession,
        brandToken: Token<BRAND>,
        from: DateTime,
        to: DateTime,
    ) {
        val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
            ?: return

        val matchingPrograms = BrandPricingIssueCooldownCalculator.openCycleBlockPrograms(
            expirations = dbCooldown.cooldownExpirations,
            types = dbCooldown.cooldownTypes,
            blockExpiresAt = from,
        )
        if (matchingPrograms.isEmpty()) return

        dbCooldown.replaceCooldowns(
            programs = dbCooldown.cooldownPrograms,
            expirations = dbCooldown.cooldownExpirations + matchingPrograms.associateWith { to },
            types = dbCooldown.cooldownTypes + matchingPrograms.associateWith { CooldownType.OPEN_CYCLE },
        )
        session.update(dbCooldown)
        invalidateCooldownsAfterCommit(session, brandToken)
    }

    fun blockedPrograms(session: ReadSession, brandToken: Token<BRAND>): Set<PricingProgram> {
        return BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
            ?.toUnexpiredCooldowns(clock.currentDateTime())
            ?.blockedPrograms
            ?: setOf()
    }

    private fun DbBrandPricingIssueCooldown.toUnexpiredCooldowns(now: DateTime): BrandPricingIssueCooldowns {
        val unexpiredExpirations = cooldownExpirations.filterValues { now.isBefore(it) }
        return BrandPricingIssueCooldowns(
            cooldownExpirations = unexpiredExpirations,
            cooldownTypes = cooldownTypes.filterKeys { it in unexpiredExpirations },
        )
    }

    private fun mergeCooldowns(
        session: WriteSession,
        brandToken: Token<BRAND>,
        incoming: Map<PricingProgram, TypedCooldown>,
        now: DateTime,
    ) {
        val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
            ?: createCooldown(session, brandToken)
        dbCooldown.mergeIn(incoming, now)
        session.update(dbCooldown)
    }

    private fun DbBrandPricingIssueCooldown.mergeIn(
        incoming: Map<PricingProgram, TypedCooldown>,
        now: DateTime,
    ) {
        if (incoming.isEmpty()) return
        val merged = BrandPricingIssueCooldownCalculator.merge(cooldownExpirations, cooldownTypes, incoming, now)
        replaceCooldowns(
            programs = cooldownPrograms + merged.keys,
            expirations = cooldownExpirations + merged.mapValues { it.value.expiresAt },
            types = cooldownTypes + merged.mapValues { it.value.type },
        )
    }

    private fun replayCycles(
        session: ReadSession,
        brandToken: Token<BRAND>,
        cycles: List<DbBrandPricingIssueCycle>,
        now: DateTime,
    ): CycleReplay {
        val expirations = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
            ?.cooldownExpirations
            .orEmpty()
            .toMutableMap()
        val added = mutableMapOf<PricingProgram, TypedCooldown>()
        val restores = cycles.associate { cycle ->
            val restore = BrandPricingIssueCooldownCalculator.restore(
                incoming = cycle.replayedCooldownExpirations(),
                type = cycle.replayedCooldownType(),
                current = expirations,
                now = now,
            )
            for ((program, change) in restore.changes) {
                expirations[program] = change.to
                added[program] = TypedCooldown(change.to, change.type)
            }
            cycle.token to restore
        }
        return CycleReplay(restores = restores, added = added)
    }

    private fun updateOrDeleteIfEmpty(
        session: WriteSession,
        dbCooldown: DbBrandPricingIssueCooldown,
    ) {
        if (dbCooldown.hasNoCooldownState()) {
            session.delete(dbCooldown)
        } else {
            session.update(dbCooldown)
        }
    }

    private fun createCooldown(
        session: WriteSession,
        brandToken: Token<BRAND>,
    ): DbBrandPricingIssueCooldown {
        return cooldownFactory.create(
            session = session,
            brandToken = brandToken,
        )
    }

    private fun invalidateCooldownsAfterCommit(
        session: WriteSession,
        brandToken: Token<BRAND>,
    ) {
        session.addPostCommitTask(PostCommitTaskClassification.CACHE_INVALIDATION) {
            cooldownsCache.invalidate(brandToken)
        }
    }

    private fun DbBrandPricingIssueCycle.replayedCooldownType(): CooldownType =
        if (windowEnd == null) CooldownType.OPEN_CYCLE else CooldownType.CLOSED_CYCLE

    private fun DbBrandPricingIssueCycle.replayedCooldownExpirations(): Map<PricingProgram, DateTime>? {
        if (windowEnd == null) {
            return metadata.cooldownBlockExpiresAt?.let(BrandPricingIssueCooldownCalculator::expirationsForOpenCycle)
        }
        return cooldownStartsAt?.let { BrandPricingIssueCooldownCalculator.expirationsAfterClose(program, it) }
    }
}
