package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandRelationshipTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.direct.FaireDirectRelationshipFetcher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationshipActivity
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandRelationshipEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cartsFaireDirectRelationshipFetcherDataLoader: FaireDirectRelationshipFetcher.DataLoader

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `check faire direct relationship with brand`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken1 = Token.generate<RETAILER>()

        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectBrandRelationship(
                retailerToken = retailerToken1,
                brandToken = brandToken,
            ),
        ).isFalse()

        val brandRelationshipEvent = testSetupHelper.createBrandRelationship(
            brandToken = brandToken,
            retailerToken = retailerToken1,
            reason = BrandRelationship.Reason.TRADE_SHOW,
        )

        // Still false since confirmedAt is null
        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectBrandRelationship(
                retailerToken = retailerToken1,
                brandToken = brandToken,
            ),
        ).isFalse()

        // updated confirmedAt
        testSetupHelper.updateBrandRelationship(brandRelationshipEvent.brandRelationshipToken) { event ->
            event.copy(
                confirmedAt = clock.currentDateTime(),
            )
        }

        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectBrandRelationship(
                retailerToken = retailerToken1,
                brandToken = brandToken,
            ),
        ).isTrue()

        testSetupHelper.updateBrandRelationship(brandRelationshipEvent.brandRelationshipToken) { event ->
            event.copy(
                deleted = true,
            )
        }

        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectBrandRelationship(
                retailerToken = retailerToken1,
                brandToken = brandToken,
            ),
        ).isFalse()
    }

    @Test
    fun `check faire direct referral relationship with brand`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken1 = Token.generate<RETAILER>()

        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectReferralBrandRelationshipWithBrand(
                retailerToken = retailerToken1,
                brandToken = brandToken,
            ),
        ).isFalse()

        val brandRelationshipEvent = testSetupHelper.createBrandRelationship(
            brandToken = brandToken,
            retailerToken = retailerToken1,
            reason = BrandRelationship.Reason.ELEVATE,
        )

        // Still false since there is no confirmation
        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectReferralBrandRelationshipWithBrand(
                retailerToken = retailerToken1,
                brandToken = brandToken,
            ),
        ).isFalse()

        // updated confirmation reason
        testSetupHelper.updateBrandRelationship(brandRelationshipEvent.brandRelationshipToken) { event ->
            event.copy(
                confirmedAt = clock.currentDateTime(),
                confirmationReason = BrandRelationship.ConfirmationReason.SIGNED_UP,
            )
        }

        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectReferralBrandRelationshipWithBrand(
                retailerToken = retailerToken1,
                brandToken = brandToken,
            ),
        ).isTrue()

        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectReferralBrandRelationshipWithBrand(
                retailerToken = retailerToken1,
                brandToken = brandToken,
                confirmationReasons = listOf(BrandRelationship.ConfirmationReason.SUPPORT),
            ),
        ).isFalse()
    }

    @Test
    fun `deleted flag is replicated`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken1 = Token.generate<RETAILER>()

        assertThat(
            cartsFaireDirectRelationshipFetcherDataLoader.doesRetailerHaveFaireDirectReferralBrandRelationshipWithBrand(
                retailerToken = retailerToken1,
                brandToken = brandToken,
            ),
        ).isFalse()

        val brandRelationshipEvent = testSetupHelper.createBrandRelationship(
            brandToken = brandToken,
            retailerToken = retailerToken1,
            reason = BrandRelationship.Reason.ELEVATE,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandRelationship = session.withoutIndexChecking {
                session.createYawnCriteria(DbBrandRelationshipTable).uniqueResult()!!
            }
            assertThat(dbBrandRelationship.deleted).isFalse()
            assertThat(dbBrandRelationship.sourceBrandRelationshipActivityType).isNull()
        }

        testSetupHelper.updateBrandRelationship(brandRelationshipEvent.brandRelationshipToken) { relationship ->
            relationship.copy(
                deleted = true,
                sourceBrandRelationshipActivityType = BrandRelationshipActivity.Type.LIVE_QR_CODE,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandRelationship = session.withoutIndexChecking {
                session.createYawnCriteria(DbBrandRelationshipTable).uniqueResult()!!
            }
            assertThat(dbBrandRelationship.deleted).isTrue()
            assertThat(dbBrandRelationship.sourceBrandRelationshipActivityType).isEqualTo(BrandRelationshipActivity.Type.LIVE_QR_CODE)
        }
    }
}
