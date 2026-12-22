package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.entities.DbBrandPricingIssueDeadlineExtension
import com.faire.catalogs.persistence.pricing_parity.deadline_extension.queries.BrandPricingIssueDeadlineExtensionQueries
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private val PREVIOUS_DEADLINE_AT = DateTime.parse("2026-10-10T06:59:59.000Z")
private val NEW_DEADLINE_AT = DateTime.parse("2026-10-24T06:59:59.000Z")
private val GRANTED_BY_USER_TOKEN = Token.generate<USER>()
private const val REASON = "Supplier shipment delayed"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbBrandPricingIssueDeadlineExtensionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `create round-trips every column`() {
        val extensionBrandToken = Token.generate<BRAND>()
        val extensionCycleToken = Token.generate<BRAND_PRICING_ISSUE_CYCLE>()
        val dbSaved = createExtension(brandToken = extensionBrandToken, cycleToken = extensionCycleToken)

        transactor.callPrimaryReadOnly { session ->
            val dbLoaded = BrandPricingIssueDeadlineExtensionQueries.findByToken(session, dbSaved.token)
            with(dbLoaded) {
                assertThat(brandToken).isEqualTo(extensionBrandToken)
                assertThat(cycleToken).isEqualTo(extensionCycleToken)
                assertThat(program).isEqualTo(AMAZON_ENFORCEMENT)
                assertThat(previousDeadlineAt).isEqualTo(PREVIOUS_DEADLINE_AT)
                assertThat(newDeadlineAt).isEqualTo(NEW_DEADLINE_AT)
                assertThat(reason).isEqualTo(REASON)
                assertThat(grantedByUserToken).isEqualTo(GRANTED_BY_USER_TOKEN)
                assertThat(createdAt).isEqualByComparingTo(clock.currentDateTime())
            }
        }
    }

    @Test
    fun `findByBrandToken returns the brand's newest extensions first up to maxResults`() {
        val extensionBrandToken = Token.generate<BRAND>()
        createExtension(brandToken = extensionBrandToken)
        clock.advance(1)
        val dbSecond = createExtension(brandToken = extensionBrandToken)
        clock.advance(1)
        val dbThird = createExtension(brandToken = extensionBrandToken)
        clock.advance(1)
        createExtension()

        val dbExtensions = transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueDeadlineExtensionQueries.findByBrandToken(
                session = session,
                brandToken = extensionBrandToken,
                maxResults = 2,
            )
        }

        assertThat(dbExtensions.map { it.token }).containsExactly(dbThird.token, dbSecond.token)
    }

    @Test
    fun `findByCycleToken returns the cycle's newest extensions first up to maxResults`() {
        val extensionCycleToken = Token.generate<BRAND_PRICING_ISSUE_CYCLE>()
        createExtension(cycleToken = extensionCycleToken)
        clock.advance(1)
        val dbSecond = createExtension(cycleToken = extensionCycleToken)
        clock.advance(1)
        val dbThird = createExtension(cycleToken = extensionCycleToken)
        clock.advance(1)
        createExtension()

        transactor.callPrimaryReadOnly { session ->
            val dbFound = BrandPricingIssueDeadlineExtensionQueries.findByCycleToken(
                session = session,
                cycleToken = extensionCycleToken,
                maxResults = 2,
            )
            val dbMissing = BrandPricingIssueDeadlineExtensionQueries.findByCycleToken(
                session = session,
                cycleToken = Token.generate(),
                maxResults = 2,
            )
            assertThat(dbFound.map { it.token }).containsExactly(dbThird.token, dbSecond.token)
            assertThat(dbMissing).isEmpty()
        }
    }

    @Test
    fun `findOldestByCycleToken returns the cycle's oldest extension and breaks createdAt ties by token`() {
        val extensionCycleToken = Token.generate<BRAND_PRICING_ISSUE_CYCLE>()
        createExtension()
        clock.advance(1)
        val dbTiedOldest = listOf(
            createExtension(cycleToken = extensionCycleToken),
            createExtension(cycleToken = extensionCycleToken),
        )
        clock.advance(1)
        createExtension(cycleToken = extensionCycleToken)

        transactor.callPrimaryReadOnly { session ->
            val dbOldest = BrandPricingIssueDeadlineExtensionQueries.findOldestByCycleToken(
                session = session,
                cycleToken = extensionCycleToken,
            )
            val dbMissing = BrandPricingIssueDeadlineExtensionQueries.findOldestByCycleToken(
                session = session,
                cycleToken = Token.generate(),
            )
            assertThat(dbOldest?.token).isEqualTo(dbTiedOldest.minBy { it.token.id }.token)
            assertThat(dbMissing).isNull()
        }
    }

    private fun createExtension(
        brandToken: Token<BRAND> = Token.generate(),
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE> = Token.generate(),
    ): DbBrandPricingIssueDeadlineExtension = transactor.callPrimary { session ->
        DbBrandPricingIssueDeadlineExtension.Factory.create(
            session = session,
            brandToken = brandToken,
            cycleToken = cycleToken,
            program = AMAZON_ENFORCEMENT,
            previousDeadlineAt = PREVIOUS_DEADLINE_AT,
            newDeadlineAt = NEW_DEADLINE_AT,
            reason = REASON,
            grantedByUserToken = GRANTED_BY_USER_TOKEN,
        )
    }
}
