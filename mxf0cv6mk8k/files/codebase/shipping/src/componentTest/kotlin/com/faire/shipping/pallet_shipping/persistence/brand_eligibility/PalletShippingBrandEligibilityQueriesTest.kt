package com.faire.shipping.pallet_shipping.persistence.brand_eligibility

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PALLET_SHIPPING_BRAND_ELIGIBILITY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.Transactor
import com.faire.shipping.pallet_shipping.TestPalletShippingBrandEligibilityModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import javax.persistence.PersistenceException

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class PalletShippingBrandEligibilityQueriesTest {
    @MiskTestModule
    val module = TestPalletShippingBrandEligibilityModule()

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `a row round-trips and its DAG value and admin override can be updated`() {
        val brandToken = Token.generate<BRAND>()
        val token = create(brandToken, isEligibleFromDag = true)
        assertThat(token.type()).isEqualTo(PALLET_SHIPPING_BRAND_ELIGIBILITY)

        val dbSaved = transactor.callPrimaryReadOnly { session ->
            PalletShippingBrandEligibilityQueries.singleOrNullByBrandToken(session, brandToken)
        }
        with(dbSaved!!) {
            assertThat(this.token).isEqualTo(token)
            assertThat(isEligibleFromDag).isTrue()
            assertThat(adminOverride).isNull()
            assertThat(version).isEqualTo(0L)
        }

        transactor.callPrimary { session ->
            PalletShippingBrandEligibilityQueries.findByToken(session, token)
                .updateIsEligibleFromDag(session, isEligibleFromDag = false)
        }
        transactor.callPrimary { session ->
            PalletShippingBrandEligibilityQueries.findByToken(session, token)
                .updateAdminOverride(session, adminOverride = true)
        }

        val dbUpdated = transactor.callPrimaryReadOnly { session ->
            PalletShippingBrandEligibilityQueries.singleOrNullByBrandToken(session, brandToken)
        }
        with(dbUpdated!!) {
            assertThat(this.token).isEqualTo(token)
            assertThat(isEligibleFromDag).isFalse()
            assertThat(adminOverride).isTrue()
            assertThat(isEffectivelyEligible()).isTrue()
            assertThat(version).isEqualTo(2L)
        }
    }

    @Test
    fun `the admin override persists false and can be cleared back to null`() {
        val token = create(Token.generate(), isEligibleFromDag = true)

        assertThat(updateAdminOverride(token, adminOverride = false))
            .isEqualTo(AdminOverrideState(adminOverride = false, isEffectivelyEligible = false))
        assertThat(updateAdminOverride(token, adminOverride = null))
            .isEqualTo(AdminOverrideState(adminOverride = null, isEffectivelyEligible = true))
    }

    @Test
    fun `a second row for the same brand violates the unique index`() {
        val brandToken = Token.generate<BRAND>()
        create(brandToken, isEligibleFromDag = true)

        assertThatThrownBy { create(brandToken, isEligibleFromDag = false) }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `findByBrandTokens returns only the requested brands that have a row`() {
        val eligible = Token.generate<BRAND>()
        val ineligible = Token.generate<BRAND>()
        val withoutRow = Token.generate<BRAND>()
        create(eligible, isEligibleFromDag = true)
        create(ineligible, isEligibleFromDag = false)
        create(Token.generate(), isEligibleFromDag = true)

        val eligibleFromDagByBrand = transactor.callPrimaryReadOnly { session ->
            PalletShippingBrandEligibilityQueries.findByBrandTokens(session, listOf(eligible, ineligible, withoutRow))
                .associate { it.brandToken to it.isEligibleFromDag }
        }
        assertThat(eligibleFromDagByBrand)
            .containsExactlyInAnyOrderEntriesOf(mapOf(eligible to true, ineligible to false))

        val noneRequested = transactor.callPrimaryReadOnly { session ->
            PalletShippingBrandEligibilityQueries.findByBrandTokens(session, listOf())
        }
        assertThat(noneRequested).isEmpty()
    }

    private fun create(brandToken: Token<BRAND>, isEligibleFromDag: Boolean): Token<PALLET_SHIPPING_BRAND_ELIGIBILITY> {
        return transactor.callPrimary { session ->
            DbPalletShippingBrandEligibility.Factory.create(
                session = session,
                brandToken = brandToken,
                isEligibleFromDag = isEligibleFromDag,
                adminOverride = null,
            ).token
        }
    }

    private fun updateAdminOverride(
        token: Token<PALLET_SHIPPING_BRAND_ELIGIBILITY>,
        adminOverride: Boolean?,
    ): AdminOverrideState {
        transactor.callPrimary { session ->
            PalletShippingBrandEligibilityQueries.findByToken(session, token)
                .updateAdminOverride(session, adminOverride)
        }
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandEligibility = PalletShippingBrandEligibilityQueries.findByToken(session, token)
            AdminOverrideState(
                adminOverride = dbBrandEligibility.adminOverride,
                isEffectivelyEligible = dbBrandEligibility.isEffectivelyEligible(),
            )
        }
    }

    private data class AdminOverrideState(val adminOverride: Boolean?, val isEffectivelyEligible: Boolean)
}
