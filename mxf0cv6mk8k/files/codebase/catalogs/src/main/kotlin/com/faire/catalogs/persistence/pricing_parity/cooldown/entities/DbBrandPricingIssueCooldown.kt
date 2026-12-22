package com.faire.catalogs.persistence.pricing_parity.cooldown.entities

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@LoggedEntity
@Table(name = "brand_pricing_issue_cooldowns")
class DbBrandPricingIssueCooldown : DbTimestampedEntity {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBrandPricingIssueCooldown>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    @SerializeAsJson
    var cooldownPrograms: Set<PricingProgram> = setOf()
        protected set

    @Column(nullable = false)
    @SerializeAsJson
    var cooldownExpirations: Map<PricingProgram, DateTime> = mapOf()
        protected set

    @Column(name = "cooldown_types", nullable = false)
    @SerializeAsJson
    protected var storedCooldownTypes: CooldownTypes = CooldownTypes()

    val cooldownTypes: Map<PricingProgram, CooldownType>
        get() = storedCooldownTypes.byProgram

    @Column
    var nextExpirationAt: DateTime? = null
        protected set

    fun replaceCooldowns(
        programs: Set<PricingProgram>,
        expirations: Map<PricingProgram, DateTime>,
        types: Map<PricingProgram, CooldownType>,
    ) {
        cooldownPrograms = programs
        cooldownExpirations = expirations
        storedCooldownTypes = CooldownTypes(types)
        recomputeNextExpirationAt()
    }

    fun pruneExpiredCooldowns(now: DateTime) {
        val expiredPrograms = cooldownExpirations.filterValues { !now.isBefore(it) }.keys
        cooldownExpirations = cooldownExpirations - expiredPrograms
        storedCooldownTypes = CooldownTypes(cooldownTypes - expiredPrograms)
        cooldownPrograms = cooldownPrograms - expiredPrograms
        recomputeNextExpirationAt()
    }

    fun hasNoCooldownState(): Boolean =
        cooldownPrograms.isEmpty() && cooldownExpirations.isEmpty()

    private fun recomputeNextExpirationAt() {
        nextExpirationAt = cooldownExpirations.values.minOrNull()
    }

    internal constructor(
        brandToken: Token<BRAND>,
        cooldownPrograms: Set<PricingProgram>,
        cooldownExpirations: Map<PricingProgram, DateTime>,
        cooldownTypes: Map<PricingProgram, CooldownType>,
    ) : super() {
        this.id = Id.generate()
        this.brandToken = brandToken
        replaceCooldowns(
            programs = cooldownPrograms,
            expirations = cooldownExpirations,
            types = cooldownTypes,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            cooldownPrograms: Set<PricingProgram> = setOf(),
            cooldownExpirations: Map<PricingProgram, DateTime> = mapOf(),
            cooldownTypes: Map<PricingProgram, CooldownType> = mapOf(),
        ): DbBrandPricingIssueCooldown {
            return session.save(
                DbBrandPricingIssueCooldown(
                    brandToken = brandToken,
                    cooldownPrograms = cooldownPrograms,
                    cooldownExpirations = cooldownExpirations,
                    cooldownTypes = cooldownTypes,
                ),
            )
        }
    }
}
