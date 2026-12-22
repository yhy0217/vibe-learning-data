package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbElevateSignupDiscountTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.direct.FaireDirectDiscountFetcher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.MINUTES

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ElevateSignupDiscountEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var faireDirectDiscountFetcher: FaireDirectDiscountFetcher

    @Test
    fun `syncing works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()

        transactor.callReplicaReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(session.createYawnCriteria(DbElevateSignupDiscountTable).uniqueResult()).isNull()
            }
        }

        val discountExpiresAt = DateTime("2022-07-04")

        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken,
            amount = moneyOf(2_00, "CAD"),
            expiresAt = discountExpiresAt,
            amountBps = 50,
            maxAmountCents = 100_00,
        )

        transactor.callReplicaReadOnly { session ->
            session.withoutIndexChecking {
                with(session.createYawnCriteria(DbElevateSignupDiscountTable).uniqueResult()!!) {
                    assertThat(this.brandToken).isEqualTo(brandToken)
                    assertThat(this.retailerToken).isEqualTo(retailerToken)
                    assertThat(amountCents).isEqualTo(2_00L)
                    assertThat(currency).isEqualTo(CurrencyUnit.CAD)
                    assertThat(expiresAt).isEqualTo(discountExpiresAt)
                    assertThat(claimedAt).isNull()
                    assertThat(amountBps).isEqualTo(50)
                    assertThat(maxAmountCents).isEqualTo(100_00L)
                }
            }
        }

        // No brand exists for the brand token - test the lazy join on DbElevateSignupDiscount
        assertThat(
            faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
                expiresAfter = discountExpiresAt.minusSeconds(1),
            ),
        ).isEmpty()

        testSetupHelper.createBrand(token = brandToken)

        clock.advance(15, MINUTES) // Invalidate cache

        with(
            faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
                expiresAfter = discountExpiresAt.minusSeconds(1),
            ).single(),
        ) {
            assertThat(bonusAmount).isEqualTo(moneyOf(2_00, "CAD"))
            assertThat(creditExpiresAtDate).isEqualTo(discountExpiresAt.millis)
            assertThat(creditClaimedAtDate).isNull()
            assertThat(amountBps).isEqualTo(50)
            assertThat(maxAmount).isEqualTo(moneyOf(100_00L, CurrencyUnit.CAD))
        }

        assertThat(
            faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
                expiresAfter = discountExpiresAt,
            ),
        ).isEmpty()
    }

    @Test
    fun `claimed discounts aren't fetched`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken)
        val retailerToken = Token.generate<RETAILER>()

        val discountEvent = testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken,
            amount = moneyOf(2_00, "CAD"),
            expiresAt = clock.currentDateTime().plusDays(7),
        )

        eventBus.simulatePublish(
            discountEvent.copy(
                version = discountEvent.version + 1,
                claimedAt = clock.currentDateTime(),
            ),
        )

        assertThat(
            faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
                expiresAfter = clock.currentDateTime(),
            ),
        ).isEmpty()
    }

    @Test
    fun `expired discounts aren't fetched`() {
        val brandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken)
        val retailerToken = Token.generate<RETAILER>()

        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken,
            amount = moneyOf(2_00, "CAD"),
            // Cache is good for 15 minutes but promo expires sooner
            expiresAt = clock.currentDateTime().plusMinutes(10),
        )

        clock.advance(11, MINUTES)

        assertThat(
            faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
                retailerToken = retailerToken,
                brandTokens = setOf(brandToken),
                expiresAfter = clock.currentDateTime(),
            ),
        ).isEmpty()
    }

    @Test
    fun `fetching filters by brand token properly`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val noDiscountBrandToken = Token.generate<BRAND>()
        testSetupHelper.createBrand(brandToken1)
        testSetupHelper.createBrand(brandToken2)
        testSetupHelper.createBrand(noDiscountBrandToken)
        val retailerToken = Token.generate<RETAILER>()

        val now = clock.currentDateTime()

        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken1,
            amount = moneyOf(2_00, "CAD"),
            expiresAt = now.plusMinutes(10),
            amountBps = 60,
            maxAmountCents = 200_00,
        )

        testSetupHelper.createElevateSignupDiscount(
            retailerToken = retailerToken,
            brandToken = brandToken2,
            amount = moneyOf(3_00, "CAD"),
            expiresAt = now.plusMinutes(20),
            amountBps = 70,
            maxAmountCents = 300_00,
        )

        assertThat(
            faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
                retailerToken = retailerToken,
                brandTokens = setOf(noDiscountBrandToken),
                expiresAfter = now,
            ),
        ).isEmpty()

        with(
            faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
                retailerToken = retailerToken,
                brandTokens = setOf(noDiscountBrandToken, brandToken1),
                expiresAfter = now,
            ).single(),
        ) {
            assertThat(bonusAmount).isEqualTo(moneyOf(2_00, "CAD"))
            assertThat(creditExpiresAtDate).isEqualTo(now.plusMinutes(10).millis)
            assertThat(creditClaimedAtDate).isNull()
            assertThat(amountBps).isEqualTo(60)
            assertThat(maxAmount).isEqualTo(moneyOf(200_00, CurrencyUnit.CAD))
        }

        val allDiscounts = faireDirectDiscountFetcher.getUnclaimedFaireDirectDiscounts(
            retailerToken = retailerToken,
            brandTokens = setOf(noDiscountBrandToken, brandToken1, brandToken2),
            expiresAfter = now,
        )
        with(allDiscounts.single { it.brandToken == brandToken1.id }) {
            assertThat(bonusAmount).isEqualTo(moneyOf(2_00, "CAD"))
            assertThat(creditExpiresAtDate).isEqualTo(now.plusMinutes(10).millis)
            assertThat(creditClaimedAtDate).isNull()
            assertThat(amountBps).isEqualTo(60)
            assertThat(maxAmount).isEqualTo(moneyOf(200_00, CurrencyUnit.CAD))
        }

        with(allDiscounts.single { it.brandToken == brandToken2.id }) {
            assertThat(bonusAmount).isEqualTo(moneyOf(3_00, "CAD"))
            assertThat(creditExpiresAtDate).isEqualTo(now.plusMinutes(20).millis)
            assertThat(creditClaimedAtDate).isNull()
            assertThat(amountBps).isEqualTo(70)
            assertThat(maxAmount).isEqualTo(moneyOf(300_00, CurrencyUnit.CAD))
        }
    }
}
