package com.faire.layout.replication

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoDiscountAmountEvent
import com.faire.brand.promos.resolvedMinimumCents
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CRM_SEGMENT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.Money
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandPromoCollectionTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.State.DELETED
import com.faire.proto.data.BrandPromoCollection.Type.TIERED
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatNoException
import org.joda.money.CurrencyUnit.AUD
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.BRAND_CRM_SEGMENT as BRAND_CRM_SEGMENT_AUDIENCE

private const val RETAILER_ELIGIBILITY_WINDOW_DAYS = 14
private const val RETAILER_REENTRY_COOLDOWN_DAYS = 30

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class BrandPromoCollectionEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `create and update works correctly`() {
        // This test intentionally creates invalid promos, its testing replication not correctness of promo business logic
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FREESTUFF",
            type = TIERED,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    productToken = null,
                    freeShipping = true,
                    discountAmounts = listOf(
                        moneyOf(11_00L, GBP),
                        moneyOf(42_00L, USD),
                    ),
                ),
                testSetupHelper.createBrandPromo(
                    productToken = product.token,
                    minimumAmount = moneyOf(50_00, CurrencyUnit.CAD),
                    freeShipping = false,
                    countries = setOf(Country.CAN),
                    discountAmounts = listOf(
                        moneyOf(36_00L, CAD),
                        moneyOf(24_00L, USD),
                    ),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent.token)
            }.uniqueResult()!!
            with(brandPromoCollection) {
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(code).isEqualTo("FREESTUFF")
                assertThat(type).isEqualTo(TIERED)
            }
            val brandPromos = brandPromoCollection.getBrandPromos()
            assertThat(brandPromos).hasSize(2)
            with(brandPromos.single { it.productToken == null }) {
                assertThat(freeShipping).isTrue()
                assertThat(countries).isEmpty()
                assertThat(orderIndex).isEqualTo(1)
                assertThat(minimumAmount).isEqualTo(moneyOf(200_00L, CurrencyUnit.USD))
            }
            with(brandPromos.single { it.productToken == product.token }) {
                assertThat(freeShipping).isFalse()
                assertThat(countries).containsExactly(Country.CAN)
                assertThat(orderIndex).isEqualTo(0)
                assertThat(minimumAmount).isEqualTo(moneyOf(50_00L, CurrencyUnit.CAD))
            }
        }

        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent.token) { event ->
            // delete the promo with no product, edit the one with a product, add a new one with no product
            val originalProductPromo = event.brandPromos.single { it.productToken != null }
            val editedProductPromo = originalProductPromo.copy(minimumCents = originalProductPromo.resolvedMinimumCents * 2)

            val newPromo = testSetupHelper.createBrandPromo(
                productToken = null,
                minimumAmount = Money.ZERO_EUR,
                freeShipping = true,
                countries = setOf(Country.GBR),
                discountAmounts = listOf(
                    moneyOf(5_00L, GBP),
                    moneyOf(10_00L, USD),
                ),
            )

            event.copy(
                type = BrandPromoCollection.Type.PRODUCT,
                code = "MOREFREESTUFF",
                brandPromos = listOf(editedProductPromo, newPromo),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent.token)
            }.uniqueResult()!!
            with(brandPromoCollection) {
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(code).isEqualTo("MOREFREESTUFF")
                assertThat(type).isEqualTo(BrandPromoCollection.Type.PRODUCT)
            }
            val brandPromos = brandPromoCollection.getBrandPromos()
            assertThat(brandPromos).hasSize(2)
            with(brandPromos.single { it.productToken == null }) {
                // This is a new promo - we deleted the old one with no productToken
                assertThat(token).isNotEqualTo(brandPromoCollectionEvent.brandPromos.first { it.productToken == null }.token)
                assertThat(freeShipping).isTrue()
                assertThat(countries).containsExactly(Country.GBR)
                assertThat(orderIndex).isEqualTo(0)
                assertThat(minimumAmount).isEqualTo(Money.ZERO_EUR)
                assertThat(discountAmounts.map { it.discountAmount })
                    .containsExactlyInAnyOrder(
                        moneyOf(5_00L, GBP),
                        moneyOf(10_00L, USD),
                    )
            }
            with(brandPromos.single { it.productToken != null }) {
                // This is the same promo, just edited.
                assertThat(token).isEqualTo(brandPromoCollectionEvent.brandPromos.first { it.productToken != null }.token)
                assertThat(freeShipping).isFalse()
                assertThat(countries).containsExactly(Country.CAN)
                assertThat(orderIndex).isEqualTo(1)
                assertThat(minimumAmount).isEqualTo(moneyOf(100_00L, CurrencyUnit.CAD))
                assertThat(discountAmounts.map { it.discountAmount })
                    .containsExactlyInAnyOrder(
                        moneyOf(36_00L, CAD),
                        moneyOf(24_00L, USD),
                    )
            }
        }
    }

    @Test
    fun `syncs brandCrmSegmentToken, oneTimeUsePerRetailer and productBasedCollectionToken`() {
        val brand = testSetupHelper.createBrand()
        val expectedCrmSegmentToken = Token.generate<BRAND_CRM_SEGMENT>()
        val expectedProductBasedCollectionToken = Token.generate<PRODUCT_BASED_COLLECTION>()
        val event = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            retailerAudience = BRAND_CRM_SEGMENT_AUDIENCE,
            brandCrmSegmentToken = expectedCrmSegmentToken,
            oneTimeUsePerRetailer = true,
            productBasedCollectionToken = expectedProductBasedCollectionToken,
            childPromos = listOf(testSetupHelper.createBrandPromo(discountBps = 5_00)),
        )

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, event.token)
            }.uniqueResult()!!
            assertThat(brandPromoCollection.brandCrmSegmentToken).isEqualTo(expectedCrmSegmentToken)
            assertThat(brandPromoCollection.oneTimeUsePerRetailer).isTrue()
            assertThat(brandPromoCollection.productBasedCollectionToken).isEqualTo(expectedProductBasedCollectionToken)
        }

        testSetupHelper.updateBrandPromoCollection(event.token) { e ->
            e.copy(
                brandCrmSegmentToken = null,
                oneTimeUsePerRetailer = false,
                productBasedCollectionToken = null,
            )
        }

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, event.token)
            }.uniqueResult()!!
            assertThat(brandPromoCollection.brandCrmSegmentToken).isNull()
            assertThat(brandPromoCollection.oneTimeUsePerRetailer).isFalse()
            assertThat(brandPromoCollection.productBasedCollectionToken).isNull()
        }
    }

    @Test
    fun `syncs nullable retailer eligibility durations`() {
        val brand = testSetupHelper.createBrand()
        val originalEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(testSetupHelper.createBrandPromo(discountBps = 5_00)),
        )

        fun verifyDurations(expectedWindowDays: Int?, expectedCooldownDays: Int?) {
            transactor.callReplicaReadOnly { session ->
                val collection = session.createYawnCriteria(DbBrandPromoCollectionTable) {
                    addEq(it.token, originalEvent.token)
                }.uniqueResult()!!
                with(collection) {
                    assertThat(retailerEligibilityWindowDays).isEqualTo(expectedWindowDays)
                    assertThat(retailerReentryCooldownDays).isEqualTo(expectedCooldownDays)
                }
            }
        }

        verifyDurations(expectedWindowDays = null, expectedCooldownDays = null)
        testSetupHelper.updateBrandPromoCollection(originalEvent.token) { event ->
            event.copy(
                retailerEligibilityWindowDays = RETAILER_ELIGIBILITY_WINDOW_DAYS,
                retailerReentryCooldownDays = RETAILER_REENTRY_COOLDOWN_DAYS,
            )
        }
        verifyDurations(
            expectedWindowDays = RETAILER_ELIGIBILITY_WINDOW_DAYS,
            expectedCooldownDays = RETAILER_REENTRY_COOLDOWN_DAYS,
        )
        testSetupHelper.updateBrandPromoCollection(originalEvent.token) {
            it.copy(retailerEligibilityWindowDays = null, retailerReentryCooldownDays = null)
        }
        verifyDurations(expectedWindowDays = null, expectedCooldownDays = null)
    }

    @Test
    fun `syncing discount amounts works correctly`() {
        val brand = testSetupHelper.createBrand()
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            type = TIERED,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountAmounts = listOf(
                        moneyOf(14_00L, GBP),
                        moneyOf(28_00L, USD),
                        moneyOf(42_00L, CAD),
                    ),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent.token)
            }.uniqueResult()!!
            assertThat(dbCollection.getBrandPromos().single().discountAmounts.map { it.discountAmount })
                .containsExactlyInAnyOrder(
                    moneyOf(14_00L, GBP),
                    moneyOf(28_00L, USD),
                    moneyOf(42_00L, CAD),
                )
        }

        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent.token) { event ->
            event.copy(
                brandPromos = listOf(
                    event.brandPromos.single().copy(
                        discountAmounts = listOf(
                            moneyOf(14_00L, GBP),
                            moneyOf(20_00L, EUR),
                            moneyOf(36_00L, CAD),
                            moneyOf(40_00L, AUD),
                        ).map { BrandPromoDiscountAmountEvent(it) },
                    ),
                ),
            )
        }

        transactor.callReplicaReadOnly { session ->
            val dbCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent.token)
            }.uniqueResult()!!
            assertThat(dbCollection.getBrandPromos().single().discountAmounts.map { it.discountAmount })
                .containsExactlyInAnyOrder(
                    moneyOf(14_00L, GBP),
                    moneyOf(20_00L, EUR),
                    moneyOf(36_00L, CAD),
                    moneyOf(40_00L, AUD),
                )
        }
    }

    @Test
    fun `non-market promo deletes can be synced`() {
        val brand = testSetupHelper.createBrand()
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 5_00,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00, CurrencyUnit.CAD),
                    discountBps = 90_00,
                ),
            ),
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent.token) { event ->
            event.copy(state = DELETED, version = brandPromoCollectionEvent.version + 1)
        }

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent.token)
            }.uniqueResult()!!
            with(brandPromoCollection) {
                assertThat(state).isEqualTo(DELETED)
            }
        }
    }

    @Test
    fun `can accept promo codes already used on a deleted promo`() {
        val brand = testSetupHelper.createBrand()
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FIRE SALE",
            startAt = clock.currentDateTime().plusDays(1),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 5_00,
                ),
            ),
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent.token) { event ->
            event.copy(state = DELETED, version = brandPromoCollectionEvent.version + 1)
        }

        val brandPromoCollectionEvent2 = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FIRE SALE",
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 5_00,
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent2.token)
            }.uniqueResult()!!
            with(brandPromoCollection) {
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(code).isEqualTo("FIRE SALE")
            }
        }
    }

    @Test
    fun `can have multiple promos with the same code in the DELETED state`() {
        val brand = testSetupHelper.createBrand()
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FIRE SALE",
            type = TIERED,
            startAt = clock.currentDateTime().plusDays(1),
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 5_00,
                ),
            ),
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent.token) { event ->
            event.copy(state = DELETED, version = brandPromoCollectionEvent.version + 1)
        }

        val brandPromoCollectionEvent2 = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FIRE SALE",
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    discountBps = 5_00,
                ),
            ),
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent2.token) { event ->
            event.copy(state = DELETED, version = brandPromoCollectionEvent2.version + 1)
        }

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollections = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.brandToken, brand.token)
            }.list()
            assertThat(brandPromoCollections).hasSize(2)
            assertThat(brandPromoCollections).allMatch { it.state == DELETED }
            assertThat(brandPromoCollections).allMatch { it.code == "FIRE SALE" }
        }
    }

    @Test
    fun `wire cache refresh job receive the correct version and will not fail`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brand.token)
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FREESTUFF",
            type = TIERED,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    productToken = product.token,
                    minimumAmount = moneyOf(50_00, CurrencyUnit.CAD),
                    freeShipping = false,
                    countries = setOf(Country.CAN),
                    discountAmounts = listOf(
                        moneyOf(36_00L, CAD),
                        moneyOf(24_00L, USD),
                    ),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent.token)
            }.uniqueResult()!!
            with(brandPromoCollection) {
                assertThat(code).isEqualTo("FREESTUFF")
                assertThat(version).isEqualTo(2) // because of multiple flushes, the version is 2
            }
        }

        assertThatNoException().isThrownBy { jobPublisher.processJobs() }
    }
}
