package com.faire.carts.replication

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoDiscountAmountEvent
import com.faire.brand.promos.resolvedMinimumCents
import com.faire.carts.CartSetting.ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203
import com.faire.carts.CartSetting.MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.brand_cart_details.IdentifyBrandsForBrandCartDetailsRecomputeJob
import com.faire.carts.brand_cart_details.IdentifyProductsForBrandCartDetailsRecomputeJob
import com.faire.carts.persistence.DbBrandPromoCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.Money
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.promotional_events.PromotionalEventKey
import com.faire.promotional_events.getFeaturedPromotionalEventType
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.State.ACTIVE
import com.faire.proto.data.BrandPromoCollection.State.DELETED
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.AUD
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandPromoCollectionEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandPromoCollectionFetcherDataLoader: BrandPromoCollectionFetcher.DataLoader

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var featuredPromotionalEventType: PromotionalEventType

    @BeforeEach
    fun setup() {
        featuredPromotionalEventType = PromotionalEventType.getFeaturedPromotionalEventType()
    }

    @Test
    fun `create and update works correctly`() {
        // This test intentionally creates invalid promos, its testing replication not correctness of promo business logic
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val brand = testSetupHelper.createBrand(brandToken)
        val product = testSetupHelper.publishProduct(productToken, brandToken)
        testSetupHelper.createPromotionalEvent(startAt = clock.currentDateTime())
        val brandPromoCollectionEvent = testSetupHelper.createMarketPromoCollection(
            brandToken = brand.token,
            overrideCode = "FREESTUFF",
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
                assertThat(type).isEqualTo(BrandPromoCollection.Type.TIERED)
                assertThat(promotionalEventType).isEqualTo(featuredPromotionalEventType)
                assertThat(promotionalEventKey).isEqualTo(PromotionalEventKey.fromEventType(featuredPromotionalEventType))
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
                assertThat(promotionalEventType).isEqualTo(featuredPromotionalEventType)
                assertThat(promotionalEventKey).isEqualTo(PromotionalEventKey.fromEventType(featuredPromotionalEventType))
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
    fun `syncing discount amounts works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(brandToken)
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            type = BrandPromoCollection.Type.TIERED,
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
    fun `can update market promo collections to DELETED`() {
        testSetupHelper.createPromotionalEvent(
            startAt = clock.currentDateTime().plusDays(2),
            endAt = clock.currentDateTime().plusDays(10),
        )
        val brandToken = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(brandToken)
        val brandPromoCollectionEvent = testSetupHelper.createMarketPromoCollection(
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

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent.token)
            }.uniqueResult()!!
            with(brandPromoCollection) {
                assertThat(state).isEqualTo(BrandPromoCollection.State.PENDING)
                assertThat(promotionalEventType).isEqualTo(featuredPromotionalEventType)
                assertThat(promotionalEventKey).isEqualTo(PromotionalEventKey.fromEventType(featuredPromotionalEventType))
            }
        }

        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent.token) { event ->
            event.copy(state = DELETED, version = brandPromoCollectionEvent.version + 1)
        }

        transactor.callReplicaReadOnly { session ->
            val brandPromoCollection = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.token, brandPromoCollectionEvent.token)
            }.uniqueResult()!!
            with(brandPromoCollection) {
                assertThat(state).isEqualTo(DELETED)
                assertThat(promotionalEventType).isEqualTo(featuredPromotionalEventType)
                assertThat(promotionalEventKey).isEqualTo(PromotionalEventKey.fromEventType(featuredPromotionalEventType))
            }
        }
    }

    @Test
    fun `non-market promo deletes can be synced`() {
        val brandToken = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(brandToken)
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
        val brandToken = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(brandToken)
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FIRE SALE",
            type = BrandPromoCollection.Type.TIERED,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    freeShipping = true,
                    discountBps = 5_00,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00, CurrencyUnit.CAD),
                    freeShipping = true,
                    discountBps = 90_00,
                ),
            ),
        )

        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent.token) { event ->
            event.copy(state = DELETED, version = brandPromoCollectionEvent.version + 1)
        }

        val brandPromoCollectionEvent2 = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FIRE SALE",
            type = BrandPromoCollection.Type.TIERED,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    freeShipping = true,
                    discountBps = 5_00,
                ),
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00, CurrencyUnit.CAD),
                    freeShipping = true,
                    discountBps = 90_00,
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
                assertThat(type).isEqualTo(BrandPromoCollection.Type.TIERED)
                assertThat(state).isEqualTo(ACTIVE)
            }
        }
    }

    @Test
    fun `retrieve brand promo collections`() {
        val brandToken = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(brandToken)
        val brand2 = testSetupHelper.createBrand(brandToken2)
        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FIRE SALE",
            type = BrandPromoCollection.Type.TIERED,
            program = BrandPromoCollection.Program.BRAND_PROMOTION,
            childPromos = listOf(),
        )

        val brandPromoCollectionEvent2 = testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            code = "FIRE SALE",
            type = BrandPromoCollection.Type.TIERED,
            program = BrandPromoCollection.Program.FAIRE_DIRECT_REWARDS,
            childPromos = listOf(),
        )

        val brandPromoCollectionEvent3 = testSetupHelper.createBrandPromoCollection(
            brandToken = brand2.token,
            code = "FIRE SALE",
            type = BrandPromoCollection.Type.TIERED,
            program = BrandPromoCollection.Program.FAIRE_DIRECT_REWARDS,
            childPromos = listOf(),
        )

        val nextWeek = clock.currentDateTime().plusWeeks(1)
        var brandPromoCollections = brandPromoCollectionFetcherDataLoader.getActivePromoCollectionsForBrands(
            types = setOf(BrandPromoCollection.Type.TIERED),
            programs = setOf(BrandPromoCollection.Program.BRAND_PROMOTION),
            minimumEndAt = nextWeek,
        )
        assertThat(brandPromoCollections.single().token).isEqualTo(brandPromoCollectionEvent.token.id)

        // Make brand promo end tomorrow
        testSetupHelper.updateBrandPromoCollection(brandPromoCollectionEvent.token) { event ->
            event.copy(version = brandPromoCollectionEvent.version + 1, endAt = clock.currentDateTime().plusDays(1))
        }

        brandPromoCollections = brandPromoCollectionFetcherDataLoader.getActivePromoCollectionsForBrands(
            types = setOf(BrandPromoCollection.Type.TIERED),
            programs = setOf(BrandPromoCollection.Program.BRAND_PROMOTION),
            minimumEndAt = nextWeek,
        )
        assertThat(brandPromoCollections).isEmpty()

        brandPromoCollections = brandPromoCollectionFetcherDataLoader.getActivePromoCollectionsForBrands(
            types = setOf(BrandPromoCollection.Type.TIERED),
            programs = setOf(
                BrandPromoCollection.Program.BRAND_PROMOTION,
                BrandPromoCollection.Program.FAIRE_DIRECT_REWARDS,
            ),
            minimumEndAt = nextWeek,
        )

        assertThat(brandPromoCollections.map { it.token })
            .contains(brandPromoCollectionEvent2.token.id, brandPromoCollectionEvent3.token.id)

        brandPromoCollections = brandPromoCollectionFetcherDataLoader.getActivePromoCollectionsForBrands(
            types = setOf(BrandPromoCollection.Type.TIERED),
            programs = setOf(
                BrandPromoCollection.Program.BRAND_PROMOTION,
                BrandPromoCollection.Program.FAIRE_DIRECT_REWARDS,
            ),
            minimumEndAt = nextWeek,
            brandTokens = listOf(brand2.token),
        )

        assertThat(brandPromoCollections.single().token).isEqualTo(brandPromoCollectionEvent3.token.id)
    }

    @Test
    @RunJobs
    fun `identify brand carts to recompute details jobs are published when events are received`() {
        val brandWithBrandLevelPromo = testSetupHelper.createBrand()
        val brandWithProductLevelPromo = testSetupHelper.createBrand()
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.createBrand() // brand with no promo

        val catalogBrandPromo = testSetupHelper.createBrandPromo(freeShipping = true)
        testSetupHelper.createBrandPromoCollection(brandWithBrandLevelPromo.token, childPromos = listOf(catalogBrandPromo))
        testSetupHelper.createProductBrandPromo(productToken, brandWithProductLevelPromo.token)

        assertThat(jobPublisher.takePublishedJobs<IdentifyBrandsForBrandCartDetailsRecomputeJob>().single().entityTokens)
            // brandWithProductLevelPromo is not included since it's covered by the product job
            .containsExactly(brandWithBrandLevelPromo.token)

        assertThat(jobPublisher.takePublishedJobs<IdentifyProductsForBrandCartDetailsRecomputeJob>().single().entityTokens)
            .containsExactly(productToken)
    }

    @Test
    @RunJobs
    fun `identify brand carts to recompute details jobs are not published when setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_CART_DETAILS_RECOMPUTE_JOB_PUBLISHING_260203, false)

        val brand = testSetupHelper.createBrand()
        val catalogBrandPromo = testSetupHelper.createBrandPromo(freeShipping = true)
        testSetupHelper.createBrandPromoCollection(brand.token, childPromos = listOf(catalogBrandPromo))

        assertThat(jobPublisher.takePublishedJobs<IdentifyBrandsForBrandCartDetailsRecomputeJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<IdentifyProductsForBrandCartDetailsRecomputeJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `identify brand carts to recompute details jobs are chunked`() {
        settingsMutator.writeSingleValue(MAX_ENTITIES_FOR_BRAND_CART_DETAILS_RECOMPUTE_JOB, 1)

        repeat(2) {
            val freeShippingPromo = testSetupHelper.createBrandPromo(freeShipping = true)
            testSetupHelper.createBrandPromoCollection(testSetupHelper.createBrand().token, childPromos = listOf(freeShippingPromo))
            testSetupHelper.createProductBrandPromo(Token.generate(), testSetupHelper.createBrand().token)
        }

        assertThat(jobPublisher.takePublishedJobs<IdentifyBrandsForBrandCartDetailsRecomputeJob>()).hasSize(2)
        assertThat(jobPublisher.takePublishedJobs<IdentifyProductsForBrandCartDetailsRecomputeJob>()).hasSize(2)
    }
}
