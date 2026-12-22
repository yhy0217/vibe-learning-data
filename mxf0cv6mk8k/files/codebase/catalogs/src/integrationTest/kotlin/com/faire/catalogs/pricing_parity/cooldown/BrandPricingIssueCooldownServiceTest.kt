package com.faire.catalogs.pricing_parity.cooldown

import com.faire.api.isBadRequest
import com.faire.api.isIllegalArgumentException
import com.faire.api.isNotFound
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType.CLOSED_CYCLE
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType.MANUAL
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.CooldownType.OPEN_CYCLE
import com.faire.catalogs.persistence.pricing_parity.cooldown.entities.DbBrandPricingIssueCooldown
import com.faire.catalogs.persistence.pricing_parity.cooldown.queries.BrandPricingIssueCooldownQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.pricing_parity.PrimaryOnlyTransactor
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldowns
import com.faire.catalogs.pricing_parity.cooldown.service.CooldownRestoreOutcome
import com.faire.common.ThreadFactories
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.USER
import com.faire.common.getOrRethrow
import com.faire.common.mapToSet
import com.faire.core.cache.InMemoryCacheProvider
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

private const val GRANT_REASON = "Brand has an approved MAP policy exception"
private const val REVOKE_REASON = "Brand's MAP policy exception was withdrawn"

private val NOW = DateTime.parse("2026-09-15T12:00:00.000Z")
private val PAST = DateTime.parse("2026-09-01T00:00:00.000Z")
private val WSP_EXPIRES_AT = DateTime.parse("2026-09-20T12:00:00.000Z")
private val MSRP_EXPIRES_AT = DateTime.parse("2026-10-01T00:00:00.000Z")
private val EXEMPTION_EXPIRES_AT = DateTime.parse("2027-09-15T12:00:00.000Z")
private val OPEN_CYCLE_BLOCK_EXPIRES_AT = NOW.plusDays(14)
private val ACTION_DEADLINE_AT = NOW.plusDays(8)
private val ACTOR_USER_TOKEN = Token.generate<USER>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCooldownServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: BrandPricingIssueCooldownService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cooldownFactory: DbBrandPricingIssueCooldown.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var inMemoryCacheProvider: InMemoryCacheProvider

    @Test
    fun `getCooldowns filters expired entries at read time`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT),
                cooldownExpirations = mapOf(
                    WSP_ENFORCEMENT to PAST,
                    MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
                ),
            )
        }

        val cooldowns = service.getCooldowns(brandToken)

        with(cooldowns) {
            assertThat(cooldownExpirations).isEqualTo(mapOf(MSRP_ENFORCEMENT to MSRP_EXPIRES_AT))
            assertThat(blockedPrograms).containsExactly(MSRP_ENFORCEMENT)
        }
    }

    @Test
    fun `getCooldowns returns empty when no row exists`() {
        clock.setNow(NOW)

        val cooldowns = service.getCooldowns(Token.generate())

        assertThat(cooldowns).isEqualTo(BrandPricingIssueCooldowns())
    }

    @Test
    fun `getCooldowns does not include programs that have no expiration`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = setOf(WSP_ENFORCEMENT),
                cooldownExpirations = mapOf(),
            )
        }

        assertThat(service.getCooldowns(brandToken)).isEqualTo(BrandPricingIssueCooldowns())
    }

    @Test
    fun `findBrandsBlockedFor returns only brands with an unexpired entry for the program`() {
        clock.setNow(NOW)
        val blockedBrandToken = Token.generate<BRAND>()
        val expiredBrandToken = Token.generate<BRAND>()
        val otherProgramBrandToken = Token.generate<BRAND>()
        val noExpirationBrandToken = Token.generate<BRAND>()
        val noRowBrandToken = Token.generate<BRAND>()
        seedCooldown(blockedBrandToken, mapOf(WSP_ENFORCEMENT to WSP_EXPIRES_AT))
        seedCooldown(expiredBrandToken, mapOf(WSP_ENFORCEMENT to PAST, MSRP_ENFORCEMENT to MSRP_EXPIRES_AT))
        seedCooldown(otherProgramBrandToken, mapOf(MSRP_ENFORCEMENT to MSRP_EXPIRES_AT))
        seedCooldown(noExpirationBrandToken, expirations = mapOf(), programs = setOf(WSP_ENFORCEMENT))

        val blockedBrandTokens = service.findBrandsBlockedFor(
            program = WSP_ENFORCEMENT,
            brandTokens = setOf(
                blockedBrandToken,
                expiredBrandToken,
                otherProgramBrandToken,
                noExpirationBrandToken,
                noRowBrandToken,
            ),
        )

        assertThat(blockedBrandTokens).containsExactly(blockedBrandToken)
    }

    @Test
    fun `findBrandsBlockedFor matches each requested program in a multi-program row`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        seedCooldown(brandToken, mapOf(WSP_ENFORCEMENT to WSP_EXPIRES_AT, MSRP_ENFORCEMENT to MSRP_EXPIRES_AT))

        assertThat(service.findBrandsBlockedFor(WSP_ENFORCEMENT, setOf(brandToken))).containsExactly(brandToken)
        assertThat(service.findBrandsBlockedFor(MSRP_ENFORCEMENT, setOf(brandToken))).containsExactly(brandToken)
        assertThat(service.findBrandsBlockedFor(AMAZON_ENFORCEMENT, setOf(brandToken))).isEmpty()
    }

    @Test
    fun `findBrandsBlockedFor stops blocking once the entry expires`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        seedCooldown(brandToken, mapOf(WSP_ENFORCEMENT to WSP_EXPIRES_AT))

        clock.setNow(WSP_EXPIRES_AT)

        assertThat(service.findBrandsBlockedFor(WSP_ENFORCEMENT, setOf(brandToken))).isEmpty()
    }

    @Test
    fun `findBrandsBlockedFor returns empty for empty input`() {
        clock.setNow(NOW)
        seedCooldown(Token.generate(), mapOf(WSP_ENFORCEMENT to WSP_EXPIRES_AT))

        assertThat(service.findBrandsBlockedFor(WSP_ENFORCEMENT, setOf())).isEmpty()
    }

    @Test
    fun `refresh prunes expired cooldowns, leaves open-cycle blocks, and recomputes the pointer`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT),
                cooldownExpirations = mapOf(
                    WSP_ENFORCEMENT to PAST,
                    MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
                ),
            )
        }

        val cachedCooldowns = service.getCooldowns(brandToken)
        assertThat(cachedCooldowns.blockedPrograms).containsExactly(MSRP_ENFORCEMENT)

        service.refresh(brandToken)

        val refreshedCooldowns = service.getCooldowns(brandToken)
        assertThat(refreshedCooldowns.cooldownExpirations)
            .isEqualTo(mapOf(MSRP_ENFORCEMENT to MSRP_EXPIRES_AT))
        transactor.callPrimaryReadOnly { session ->
            val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)!!
            with(dbCooldown) {
                assertThat(cooldownPrograms).containsExactly(MSRP_ENFORCEMENT)
                assertThat(cooldownExpirations).isEqualTo(mapOf(MSRP_ENFORCEMENT to MSRP_EXPIRES_AT))
                assertThat(nextExpirationAt).isEqualTo(MSRP_EXPIRES_AT)
            }
        }
    }

    @Test
    fun `startCooldownsFor enforcement sets enforcement to 90 days and remediation to 30 days`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()

        service.startCooldownsFor(brandToken, MSRP_ENFORCEMENT)

        val cooldowns = service.getCooldowns(brandToken)
        with(cooldowns) {
            assertThat(blockedPrograms).containsExactlyInAnyOrderElementsOf(PricingProgram.entries)
            assertThat(cooldownExpirations).isEqualTo(
                mapOf(
                    WSP_ENFORCEMENT to NOW.plusDays(90),
                    MSRP_ENFORCEMENT to NOW.plusDays(90),
                    AMAZON_ENFORCEMENT to NOW.plusDays(90),
                    OVERPRICE_REMEDIATION to NOW.plusDays(30),
                    UNDERPRICE_REMEDIATION to NOW.plusDays(30),
                ),
            )
        }
    }

    @Test
    fun `startCooldownsFor remediation sets every program to 30 days`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()

        service.startCooldownsFor(brandToken, OVERPRICE_REMEDIATION)

        val cooldowns = service.getCooldowns(brandToken)
        assertThat(cooldowns.cooldownExpirations)
            .containsOnlyKeys(PricingProgram.entries)
            .allSatisfy { _, expiration -> assertThat(expiration).isEqualTo(NOW.plusDays(30)) }
    }

    @Test
    fun `startCooldownsFor keeps later existing expirations`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        val laterExpiration = NOW.plusDays(100)
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = setOf(MSRP_ENFORCEMENT),
                cooldownExpirations = mapOf(MSRP_ENFORCEMENT to laterExpiration),
            )
        }

        service.startCooldownsFor(brandToken, MSRP_ENFORCEMENT)

        assertThat(service.getCooldowns(brandToken).cooldownExpirations[MSRP_ENFORCEMENT])
            .isEqualTo(laterExpiration)
    }

    @Test
    fun `refresh leaves open-cycle programs without expirations`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = setOf(WSP_ENFORCEMENT),
                cooldownExpirations = mapOf(),
            )
        }

        service.refresh(brandToken)

        transactor.callPrimaryReadOnly { session ->
            val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)!!
            with(dbCooldown) {
                assertThat(cooldownPrograms).containsExactly(WSP_ENFORCEMENT)
                assertThat(cooldownExpirations).isEmpty()
                assertThat(nextExpirationAt).isNull()
            }
        }
    }

    @Test
    fun `refresh deletes the row when cooldown columns are empty`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = setOf(WSP_ENFORCEMENT),
                cooldownExpirations = mapOf(WSP_ENFORCEMENT to PAST),
            )
        }

        service.refresh(brandToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)).isNull()
        }
    }

    @Test
    fun `refresh is a no-op when no row exists`() {
        clock.setNow(NOW)

        service.refresh(Token.generate())
    }

    @Test
    fun `getCooldowns still returns remaining future expirations without a refresh`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT),
                cooldownExpirations = mapOf(
                    WSP_ENFORCEMENT to WSP_EXPIRES_AT,
                    MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
                ),
            )
        }

        val cooldowns = service.getCooldowns(brandToken)

        assertThat(cooldowns.cooldownExpirations).isEqualTo(
            mapOf(
                WSP_ENFORCEMENT to WSP_EXPIRES_AT,
                MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
            ),
        )
    }

    @Test
    fun `setExemption creates the row with the programs and expiry`() {
        clock.setNow(NOW)
        val brandToken = createBrand()

        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT),
            expirations = mapOf(
                MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
                AMAZON_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
            ),
            nextExpirationAt = EXEMPTION_EXPIRES_AT,
        )
    }

    @Test
    fun `setExemption for every program writes all five programs and expiries`() {
        clock.setNow(NOW)
        val brandToken = createBrand()

        service.setExemption(brandToken, PricingProgram.entries.toSet(), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)

        assertCooldownRow(
            brandToken = brandToken,
            programs = PricingProgram.entries.toSet(),
            expirations = PricingProgram.entries.associateWith { EXEMPTION_EXPIRES_AT },
            nextExpirationAt = EXEMPTION_EXPIRES_AT,
        )
    }

    @Test
    fun `setExemption merges into an existing row and recomputes nextExpirationAt`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        val wspExpiresAt = NOW.plusDays(30)
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(WSP_ENFORCEMENT to wspExpiresAt),
        )

        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT),
            expirations = mapOf(
                WSP_ENFORCEMENT to wspExpiresAt,
                MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
            ),
            nextExpirationAt = wspExpiresAt,
        )
    }

    @Test
    fun `setExemption rejects an expiry earlier than the latest cooldown across programs`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        val laterExpiration = NOW.plusDays(400)
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(WSP_ENFORCEMENT to laterExpiration, MSRP_ENFORCEMENT to MSRP_EXPIRES_AT),
        )

        assertThatThrownBy {
            service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), NOW.plusDays(100), ACTOR_USER_TOKEN, GRANT_REASON)
        }.isBadRequest("Exemption expiry must be after $laterExpiration, the latest current cooldown expiry")

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT),
            expirations = mapOf(WSP_ENFORCEMENT to laterExpiration, MSRP_ENFORCEMENT to MSRP_EXPIRES_AT),
            nextExpirationAt = MSRP_EXPIRES_AT,
        )
    }

    @Test
    fun `setExemption rejects an expiry equal to the latest cooldown`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(brandToken = brandToken, expirations = mapOf(MSRP_ENFORCEMENT to MSRP_EXPIRES_AT))

        assertThatThrownBy {
            service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), MSRP_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)
        }.isBadRequest("Exemption expiry must be after $MSRP_EXPIRES_AT, the latest current cooldown expiry")
    }

    @Test
    fun `setExemption accepts an expiry one day after the latest cooldown`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(brandToken = brandToken, expirations = mapOf(WSP_ENFORCEMENT to MSRP_EXPIRES_AT))

        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), MSRP_EXPIRES_AT.plusDays(1), ACTOR_USER_TOKEN, GRANT_REASON)

        assertThat(service.getCooldowns(brandToken).cooldownExpirations).isEqualTo(
            mapOf(WSP_ENFORCEMENT to MSRP_EXPIRES_AT, MSRP_ENFORCEMENT to MSRP_EXPIRES_AT.plusDays(1)),
        )
    }

    @Test
    fun `setExemption floors on the unexpired cooldown and ignores an expired one`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        val unexpired = NOW.plusDays(10)
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(WSP_ENFORCEMENT to NOW.minusDays(1), MSRP_ENFORCEMENT to unexpired),
        )

        assertThatThrownBy {
            service.setExemption(brandToken, setOf(AMAZON_ENFORCEMENT), NOW.plusDays(5), ACTOR_USER_TOKEN, GRANT_REASON)
        }.isBadRequest("Exemption expiry must be after $unexpired, the latest current cooldown expiry")
    }

    @Test
    fun `setExemption extends an earlier existing expiry`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(MSRP_ENFORCEMENT to MSRP_EXPIRES_AT),
        )

        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(MSRP_ENFORCEMENT),
            expirations = mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            nextExpirationAt = EXEMPTION_EXPIRES_AT,
        )
    }

    @Test
    fun `getCooldowns reflects a grant on the next read`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        assertThat(service.getCooldowns(brandToken)).isEqualTo(BrandPricingIssueCooldowns())

        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)

        with(service.getCooldowns(brandToken)) {
            assertThat(cooldownExpirations).isEqualTo(mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT))
            assertThat(blockedPrograms).containsExactly(MSRP_ENFORCEMENT)
        }
    }

    @Test
    fun `refresh after a far-future grant keeps the entry and the row`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)

        service.refresh(brandToken)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(MSRP_ENFORCEMENT),
            expirations = mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            nextExpirationAt = EXEMPTION_EXPIRES_AT,
        )
        assertThat(service.getCooldowns(brandToken).cooldownExpirations)
            .isEqualTo(mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT))
    }

    @Test
    fun `startCooldownsFor after a grant keeps the exemption expiry`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        val exemptionExpiresAt = NOW.plusDays(365)
        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), exemptionExpiresAt, ACTOR_USER_TOKEN, GRANT_REASON)

        service.startCooldownsFor(brandToken, WSP_ENFORCEMENT)

        assertThat(service.getCooldowns(brandToken).cooldownExpirations).isEqualTo(
            mapOf(
                WSP_ENFORCEMENT to NOW.plusDays(90),
                MSRP_ENFORCEMENT to exemptionExpiresAt,
                AMAZON_ENFORCEMENT to NOW.plusDays(90),
                OVERPRICE_REMEDIATION to NOW.plusDays(30),
                UNDERPRICE_REMEDIATION to NOW.plusDays(30),
            ),
        )
    }

    @Test
    fun `setExemption for an unknown brand is not found and writes nothing`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)
        }.isNotFound("No CatalogBrand found with token of $brandToken")

        assertNoCooldownRow(brandToken)
    }

    @Test
    fun `setExemption rejects an empty program set`() {
        clock.setNow(NOW)
        val brandToken = createBrand()

        assertThatThrownBy {
            service.setExemption(brandToken, setOf(), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("At least one program is required to set an exemption")

        assertNoCooldownRow(brandToken)
    }

    @Test
    fun `setExemption rejects an expiry that is not in the future`() {
        clock.setNow(NOW)
        val brandToken = createBrand()

        assertThatThrownBy {
            service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), NOW, ACTOR_USER_TOKEN, GRANT_REASON)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("Exemption expiry must be in the future")

        assertNoCooldownRow(brandToken)
    }

    @Test
    fun `concurrent grants with the same expiry for one brand leave a consistent row`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        val startGate = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(
            2,
            ThreadFactories.namedThreadFactory("cooldown-exemption-test-%d"),
        )

        val outcomes = try {
            val futures = listOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT).map { program ->
                executor.submit(
                    Callable {
                        startGate.await()
                        program to runCatching {
                            service.setExemption(brandToken, setOf(program), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)
                        }
                    },
                )
            }
            startGate.countDown()
            futures.map { it.getOrRethrow() }
        } finally {
            executor.shutdown()
        }

        val grantedPrograms = outcomes.filter { (_, result) -> result.isSuccess }.mapToSet { (program, _) -> program }
        assertThat(grantedPrograms).isNotEmpty()
        outcomes.mapNotNull { (_, result) -> result.exceptionOrNull() }.forEach { assertThat(it).isBadRequest() }
        val cooldownExpirations = service.getCooldowns(brandToken).cooldownExpirations
        assertThat(cooldownExpirations.keys).isEqualTo(grantedPrograms)
        assertThat(cooldownExpirations.values).containsOnly(EXEMPTION_EXPIRES_AT)
    }

    @Test
    fun `revokeExemption removes only the requested programs and invalidates the cache`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(
                WSP_ENFORCEMENT to WSP_EXPIRES_AT,
                MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
            ),
            types = mapOf(WSP_ENFORCEMENT to MANUAL, MSRP_ENFORCEMENT to MANUAL),
        )
        assertThat(service.getCooldowns(brandToken).blockedPrograms)
            .containsExactlyInAnyOrder(WSP_ENFORCEMENT, MSRP_ENFORCEMENT)

        service.revokeExemption(brandToken, setOf(WSP_ENFORCEMENT), ACTOR_USER_TOKEN, REVOKE_REASON)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(MSRP_ENFORCEMENT),
            expirations = mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            nextExpirationAt = EXEMPTION_EXPIRES_AT,
            types = mapOf(MSRP_ENFORCEMENT to MANUAL),
        )
        assertThat(service.getCooldowns(brandToken).cooldownExpirations)
            .isEqualTo(mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT))
    }

    @Test
    fun `revokeExemption deletes the row when nothing remains and invalidates the cache`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)
        assertThat(service.getCooldowns(brandToken).blockedPrograms).containsExactly(MSRP_ENFORCEMENT)

        service.revokeExemption(brandToken, setOf(MSRP_ENFORCEMENT), ACTOR_USER_TOKEN, REVOKE_REASON)

        assertNoCooldownRow(brandToken)
        assertThat(service.getCooldowns(brandToken)).isEqualTo(BrandPricingIssueCooldowns())
    }

    @Test
    fun `getCooldownsUncached reads fresh state from the primary without changing getCooldowns caching`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        assertThat(service.getCooldowns(brandToken)).isEqualTo(BrandPricingIssueCooldowns())
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            types = mapOf(MSRP_ENFORCEMENT to MANUAL),
        )

        assertThat(service.getCooldowns(brandToken)).isEqualTo(BrandPricingIssueCooldowns())
        val uncached = service.getCooldownsUncached(brandToken)
        with(uncached) {
            assertThat(cooldownExpirations).isEqualTo(mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT))
            assertThat(cooldownTypes).isEqualTo(mapOf(MSRP_ENFORCEMENT to MANUAL))
        }

        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val primaryOnlyService = BrandPricingIssueCooldownService(
            transactor = primaryOnlyTransactor,
            clock = clock,
            cooldownFactory = cooldownFactory,
            inMemoryCacheProvider = inMemoryCacheProvider,
        )
        assertThat(primaryOnlyService.getCooldownsUncached(brandToken)).isEqualTo(uncached)
        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(1)
    }

    @Test
    fun `revokeExemption leaves cycle entries of programs it does not revoke`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(
                WSP_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
                MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
            ),
            types = mapOf(WSP_ENFORCEMENT to MANUAL, MSRP_ENFORCEMENT to CLOSED_CYCLE),
        )

        service.revokeExemption(brandToken, setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT), ACTOR_USER_TOKEN, REVOKE_REASON)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(MSRP_ENFORCEMENT),
            expirations = mapOf(MSRP_ENFORCEMENT to MSRP_EXPIRES_AT),
            nextExpirationAt = MSRP_EXPIRES_AT,
            types = mapOf(MSRP_ENFORCEMENT to CLOSED_CYCLE),
        )
    }

    @Test
    fun `revokeExemption is not found when only cycle or untyped entries exist`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(
                WSP_ENFORCEMENT to WSP_EXPIRES_AT,
                MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
                AMAZON_ENFORCEMENT to MSRP_EXPIRES_AT,
            ),
            types = mapOf(WSP_ENFORCEMENT to OPEN_CYCLE, MSRP_ENFORCEMENT to CLOSED_CYCLE),
        )

        assertThatThrownBy {
            service.revokeExemption(brandToken, PricingProgram.entries.toSet(), ACTOR_USER_TOKEN, REVOKE_REASON)
        }.isNotFound(
            "No active pricing exemption to revoke for " +
                "[WSP_ENFORCEMENT, MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT, OVERPRICE_REMEDIATION, UNDERPRICE_REMEDIATION]",
        )

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT),
            expirations = mapOf(
                WSP_ENFORCEMENT to WSP_EXPIRES_AT,
                MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
                AMAZON_ENFORCEMENT to MSRP_EXPIRES_AT,
            ),
            nextExpirationAt = WSP_EXPIRES_AT,
            types = mapOf(WSP_ENFORCEMENT to OPEN_CYCLE, MSRP_ENFORCEMENT to CLOSED_CYCLE),
        )
    }

    @Test
    fun `revokeExemption is not found for a manual entry of another program`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(WSP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            types = mapOf(WSP_ENFORCEMENT to MANUAL),
        )

        assertThatThrownBy {
            service.revokeExemption(brandToken, setOf(MSRP_ENFORCEMENT), ACTOR_USER_TOKEN, REVOKE_REASON)
        }.isNotFound("No active pricing exemption to revoke for [MSRP_ENFORCEMENT]")
    }

    @Test
    fun `revokeExemption is not found for an expired exemption that has not been pruned yet`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(MSRP_ENFORCEMENT to PAST),
            types = mapOf(MSRP_ENFORCEMENT to MANUAL),
        )

        assertThatThrownBy {
            service.revokeExemption(brandToken, setOf(MSRP_ENFORCEMENT), ACTOR_USER_TOKEN, REVOKE_REASON)
        }.isNotFound("No active pricing exemption to revoke for [MSRP_ENFORCEMENT]")
    }

    @Test
    fun `revokeExemption is not found when the brand has no cooldown row`() {
        clock.setNow(NOW)
        val brandToken = createBrand()

        assertThatThrownBy {
            service.revokeExemption(brandToken, setOf(MSRP_ENFORCEMENT), ACTOR_USER_TOKEN, REVOKE_REASON)
        }.isNotFound("No active pricing exemption to revoke for [MSRP_ENFORCEMENT]")
    }

    @Test
    fun `revokeExemption rejects an empty program set`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            types = mapOf(MSRP_ENFORCEMENT to MANUAL),
        )

        assertThatThrownBy {
            service.revokeExemption(brandToken, setOf(), ACTOR_USER_TOKEN, REVOKE_REASON)
        }.isIllegalArgumentException("At least one program is required to revoke an exemption")

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(MSRP_ENFORCEMENT),
            expirations = mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            nextExpirationAt = EXEMPTION_EXPIRES_AT,
        )
    }

    @Test
    fun `each write types the entry by entry by its source`() {
        clock.setNow(NOW)
        val brandToken = createBrand()

        blockForOpenCycle(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT)
        assertCooldownTypes(brandToken, PricingProgram.entries.associateWith { OPEN_CYCLE })

        service.startCooldownsFor(brandToken, OVERPRICE_REMEDIATION)
        assertCooldownTypes(brandToken, PricingProgram.entries.associateWith { CLOSED_CYCLE })

        service.setExemption(brandToken, PricingProgram.entries.toSet(), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)
        assertCooldownTypes(brandToken, PricingProgram.entries.associateWith { MANUAL })
    }

    @Test
    fun `startCooldownsFor during an exemption stamps closed-cycle only where the cooldown ends later`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        val exemptionExpiresAt = NOW.plusDays(60)
        service.setExemption(brandToken, PricingProgram.entries.toSet(), exemptionExpiresAt, ACTOR_USER_TOKEN, GRANT_REASON)

        service.startCooldownsFor(brandToken, WSP_ENFORCEMENT)

        val enforcementPrograms = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT)
        assertCooldownRow(
            brandToken = brandToken,
            programs = PricingProgram.entries.toSet(),
            expirations = expirationsForAllPrograms(
                expiresAt = exemptionExpiresAt,
                overrides = enforcementPrograms.associateWith { NOW.plusDays(90) },
            ),
            nextExpirationAt = exemptionExpiresAt,
            types = PricingProgram.entries.associateWith { MANUAL } + enforcementPrograms.associateWith { CLOSED_CYCLE },
        )
    }

    @Test
    fun `blockForOpenCycle creates a row for every program`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()

        blockForOpenCycle(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT)

        val expectedExpirations = expirationsForAllPrograms(OPEN_CYCLE_BLOCK_EXPIRES_AT)
        assertCooldownRow(
            brandToken = brandToken,
            programs = expectedExpirations.keys,
            expirations = expectedExpirations,
            nextExpirationAt = OPEN_CYCLE_BLOCK_EXPIRES_AT,
        )
    }

    @Test
    fun `blockForOpenCycle keeps a later exemption`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        seedCooldown(brandToken, mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT))

        blockForOpenCycle(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT)

        val expectedExpirations = expirationsForAllPrograms(
            expiresAt = OPEN_CYCLE_BLOCK_EXPIRES_AT,
            overrides = mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
        )
        assertCooldownRow(
            brandToken = brandToken,
            programs = expectedExpirations.keys,
            expirations = expectedExpirations,
            nextExpirationAt = OPEN_CYCLE_BLOCK_EXPIRES_AT,
        )
    }

    @Test
    fun `moveOpenCycleBlock changes only matching expirations`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        seedCooldown(
            brandToken,
            expirationsForAllPrograms(
                expiresAt = OPEN_CYCLE_BLOCK_EXPIRES_AT,
                overrides = mapOf(AMAZON_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            ),
        )

        moveOpenCycleBlock(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT, ACTION_DEADLINE_AT)

        val expectedExpirations = expirationsForAllPrograms(
            expiresAt = ACTION_DEADLINE_AT,
            overrides = mapOf(AMAZON_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
        )
        assertCooldownRow(
            brandToken = brandToken,
            programs = expectedExpirations.keys,
            expirations = expectedExpirations,
            nextExpirationAt = ACTION_DEADLINE_AT,
        )
    }

    @Test
    fun `moveOpenCycleBlock matches expirations that differ only by time zone`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        val fromOtherZone = OPEN_CYCLE_BLOCK_EXPIRES_AT.withZone(DateTimeZone.forOffsetHours(-5))
        assertThat(fromOtherZone).isNotEqualTo(OPEN_CYCLE_BLOCK_EXPIRES_AT)
        assertThat(fromOtherZone.isEqual(OPEN_CYCLE_BLOCK_EXPIRES_AT)).isTrue()
        seedCooldown(
            brandToken,
            mapOf(
                MSRP_ENFORCEMENT to fromOtherZone,
                AMAZON_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
            ),
        )

        moveOpenCycleBlock(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT, ACTION_DEADLINE_AT)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT),
            expirations = mapOf(
                MSRP_ENFORCEMENT to ACTION_DEADLINE_AT,
                AMAZON_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
            ),
            nextExpirationAt = ACTION_DEADLINE_AT,
        )
    }

    @Test
    fun `moveOpenCycleBlock is a no-op when no row exists`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()

        moveOpenCycleBlock(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT, ACTION_DEADLINE_AT)

        assertNoCooldownRow(brandToken)
    }

    @Test
    fun `moveOpenCycleBlock is a no-op when nothing matches`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        seedCooldown(brandToken, mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT))

        moveOpenCycleBlock(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT, ACTION_DEADLINE_AT)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(MSRP_ENFORCEMENT),
            expirations = mapOf(MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT),
            nextExpirationAt = EXEMPTION_EXPIRES_AT,
        )
    }

    @Test
    fun `moveOpenCycleBlock on an early close leaves an exemption with the same expiry`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        seedCooldown(
            brandToken = brandToken,
            expirations = expirationsForAllPrograms(OPEN_CYCLE_BLOCK_EXPIRES_AT),
            types = PricingProgram.entries.associateWith { OPEN_CYCLE } + mapOf(AMAZON_ENFORCEMENT to MANUAL),
        )

        moveOpenCycleBlock(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT, NOW)

        assertCooldownRow(
            brandToken = brandToken,
            programs = PricingProgram.entries.toSet(),
            expirations = expirationsForAllPrograms(
                expiresAt = NOW,
                overrides = mapOf(AMAZON_ENFORCEMENT to OPEN_CYCLE_BLOCK_EXPIRES_AT),
            ),
            nextExpirationAt = NOW,
            types = PricingProgram.entries.associateWith { OPEN_CYCLE } + mapOf(AMAZON_ENFORCEMENT to MANUAL),
        )
    }

    @Test
    fun `moveOpenCycleBlock on a deadline move skips closed-cycle entries and types moved untyped entries`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(
                WSP_ENFORCEMENT to OPEN_CYCLE_BLOCK_EXPIRES_AT,
                MSRP_ENFORCEMENT to OPEN_CYCLE_BLOCK_EXPIRES_AT,
                OVERPRICE_REMEDIATION to OPEN_CYCLE_BLOCK_EXPIRES_AT,
            ),
            types = mapOf(WSP_ENFORCEMENT to OPEN_CYCLE, OVERPRICE_REMEDIATION to CLOSED_CYCLE),
        )

        moveOpenCycleBlock(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT, ACTION_DEADLINE_AT)

        assertCooldownRow(
            brandToken = brandToken,
            programs = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT, OVERPRICE_REMEDIATION),
            expirations = mapOf(
                WSP_ENFORCEMENT to ACTION_DEADLINE_AT,
                MSRP_ENFORCEMENT to ACTION_DEADLINE_AT,
                OVERPRICE_REMEDIATION to OPEN_CYCLE_BLOCK_EXPIRES_AT,
            ),
            nextExpirationAt = ACTION_DEADLINE_AT,
            types = mapOf(
                WSP_ENFORCEMENT to OPEN_CYCLE,
                MSRP_ENFORCEMENT to OPEN_CYCLE,
                OVERPRICE_REMEDIATION to CLOSED_CYCLE,
            ),
        )
    }

    @Test
    fun `blockedPrograms ignores expired entries`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        seedCooldown(
            brandToken,
            mapOf(
                WSP_ENFORCEMENT to PAST,
                MSRP_ENFORCEMENT to MSRP_EXPIRES_AT,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(service.blockedPrograms(session, brandToken)).containsExactly(MSRP_ENFORCEMENT)
        }
    }

    @Test
    fun `blockForOpenCycle and moveOpenCycleBlock invalidate the cache after commit`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        assertThat(service.getCooldowns(brandToken)).isEqualTo(BrandPricingIssueCooldowns())

        blockForOpenCycle(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT)

        assertThat(service.getCooldowns(brandToken).cooldownExpirations)
            .containsOnlyKeys(PricingProgram.entries)
            .allSatisfy { _, expiration -> assertThat(expiration).isEqualTo(OPEN_CYCLE_BLOCK_EXPIRES_AT) }

        moveOpenCycleBlock(brandToken, OPEN_CYCLE_BLOCK_EXPIRES_AT, ACTION_DEADLINE_AT)

        assertThat(service.getCooldowns(brandToken).cooldownExpirations)
            .containsOnlyKeys(PricingProgram.entries)
            .allSatisfy { _, expiration -> assertThat(expiration).isEqualTo(ACTION_DEADLINE_AT) }
    }

    @Test
    fun `restoreFromCycles reports the same outcomes in a dry run and a real run`() {
        clock.setNow(NOW)
        val brandToken = Token.generate<BRAND>()
        val enforcementCycleToken = createClosedCycle(brandToken, WSP_ENFORCEMENT, cooldownStartsAt = NOW.minusDays(10))
        val remediationCycleToken = createClosedCycle(brandToken, OVERPRICE_REMEDIATION, cooldownStartsAt = NOW.minusDays(15))
        val cycleTokens = listOf(enforcementCycleToken, remediationCycleToken)

        val dryRunOutcomes = restoreFromCycles(cycleTokens, dryRun = true)
        assertNoCooldownRow(brandToken)
        val outcomes = restoreFromCycles(cycleTokens, dryRun = false)

        assertThat(dryRunOutcomes).isEqualTo(
            mapOf(
                enforcementCycleToken to CooldownRestoreOutcome.ADDED,
                remediationCycleToken to CooldownRestoreOutcome.ALREADY_COVERED,
            ),
        )
        assertThat(outcomes).isEqualTo(dryRunOutcomes)
        assertThat(service.getCooldowns(brandToken).cooldownExpirations).isEqualTo(
            expirationsForAllPrograms(
                expiresAt = NOW.minusDays(10).plusDays(30),
                overrides = setOf(WSP_ENFORCEMENT, MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT)
                    .associateWith { NOW.minusDays(10).plusDays(90) },
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `setExemption logs the grant with the actor and reason`() {
        clock.setNow(NOW)
        val brandToken = createBrand()

        service.setExemption(brandToken, setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT), EXEMPTION_EXPIRES_AT, ACTOR_USER_TOKEN, GRANT_REASON)

        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message == "pricing_enforcement_exemption_granted" }
        assertThat(logEntry?.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "programs" to listOf("AMAZON_ENFORCEMENT", "MSRP_ENFORCEMENT"),
                "expiresAt" to EXEMPTION_EXPIRES_AT.toString(),
                "reason" to GRANT_REASON,
                "actorUserToken" to ACTOR_USER_TOKEN.id,
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `revokeExemption logs the revocation with the actor and reason`() {
        clock.setNow(NOW)
        val brandToken = createBrand()
        seedCooldown(
            brandToken = brandToken,
            expirations = mapOf(
                MSRP_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
                AMAZON_ENFORCEMENT to EXEMPTION_EXPIRES_AT,
            ),
            types = mapOf(MSRP_ENFORCEMENT to MANUAL, AMAZON_ENFORCEMENT to MANUAL),
        )

        service.revokeExemption(brandToken, setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT), ACTOR_USER_TOKEN, REVOKE_REASON)

        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message == "pricing_enforcement_exemption_revoked" }
        assertThat(logEntry?.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "brandToken" to brandToken.id,
                "programs" to listOf("AMAZON_ENFORCEMENT", "MSRP_ENFORCEMENT"),
                "reason" to REVOKE_REASON,
                "actorUserToken" to ACTOR_USER_TOKEN.id,
            ),
        )
    }

    private fun createBrand(): Token<BRAND> = serviceEventFixture.createBrand().token

    private fun seedCooldown(
        brandToken: Token<BRAND>,
        expirations: Map<PricingProgram, DateTime>,
        programs: Set<PricingProgram> = expirations.keys,
        types: Map<PricingProgram, CooldownType> = mapOf(),
    ) {
        transactor.callPrimary { session ->
            cooldownFactory.create(
                session = session,
                brandToken = brandToken,
                cooldownPrograms = programs,
                cooldownExpirations = expirations,
                cooldownTypes = types,
            )
        }
    }

    private fun blockForOpenCycle(brandToken: Token<BRAND>, expiresAt: DateTime) {
        transactor.callPrimary { session ->
            service.blockForOpenCycle(session, brandToken, expiresAt)
        }
    }

    private fun moveOpenCycleBlock(brandToken: Token<BRAND>, from: DateTime, to: DateTime) {
        transactor.callPrimary { session ->
            service.moveOpenCycleBlock(session, brandToken, from, to)
        }
    }

    private fun createClosedCycle(
        brandToken: Token<BRAND>,
        program: PricingProgram,
        cooldownStartsAt: DateTime,
    ): Token<BRAND_PRICING_ISSUE_CYCLE> = cycleTestHelper.createCycle(
        brandToken = brandToken,
        program = program,
        windowStart = cooldownStartsAt.minusDays(30),
        windowEnd = cooldownStartsAt,
        cooldownStartsAt = cooldownStartsAt,
    )

    private fun restoreFromCycles(
        cycleTokens: List<Token<BRAND_PRICING_ISSUE_CYCLE>>,
        dryRun: Boolean,
    ): Map<Token<BRAND_PRICING_ISSUE_CYCLE>, CooldownRestoreOutcome> = transactor.callPrimary { session ->
        val cycles = cycleTokens.map { BrandPricingIssueCycleQueries.findByToken(session, it) }
        service.restoreFromCycles(session, cycles, NOW, dryRun).mapValues { (_, restore) -> restore.outcome }
    }

    private fun expirationsForAllPrograms(
        expiresAt: DateTime,
        overrides: Map<PricingProgram, DateTime> = mapOf(),
    ): Map<PricingProgram, DateTime> {
        return PricingProgram.entries.associateWith { expiresAt } + overrides
    }

    private fun assertCooldownRow(
        brandToken: Token<BRAND>,
        programs: Set<PricingProgram>,
        expirations: Map<PricingProgram, DateTime>,
        nextExpirationAt: DateTime?,
        types: Map<PricingProgram, CooldownType>? = null,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCooldown = BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)
            assertThat(dbCooldown).isNotNull()
            with(dbCooldown!!) {
                assertThat(cooldownPrograms).containsExactlyInAnyOrderElementsOf(programs)
                assertThat(cooldownExpirations).isEqualTo(expirations)
                assertThat(this.nextExpirationAt).isEqualTo(nextExpirationAt)
                types?.let { assertThat(cooldownTypes).isEqualTo(it) }
            }
        }
    }

    private fun assertCooldownTypes(brandToken: Token<BRAND>, types: Map<PricingProgram, CooldownType>) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)?.cooldownTypes)
                .isEqualTo(types)
        }
    }

    private fun assertNoCooldownRow(brandToken: Token<BRAND>) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandPricingIssueCooldownQueries.singleOrNullByBrandToken(session, brandToken)).isNull()
        }
    }
}
