package com.faire.product_based_collections

import com.faire.api.isConflict
import com.faire.brand.promos.BrandPromoCollectionEditTestQueries
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.images.uploadImage
import com.faire.persistence.Transactor
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionPromo.QualificationType.MINIMUM_AMOUNT
import com.faire.proto.data.ProductBasedCollectionPromo.Type.FREE_DISPLAY
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionPromoLifeCycleTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var globalLock: GlobalLock

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandUserTester: BrandUserTester

    @Before
    fun setUp() {
        val brandWithNoPromos = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brandWithNoPromos.token!!)
    }

    @After
    fun resetMultipleCollectionFreeDisplaysSetting() {
        settingsMutator.writeSingleValue(
            ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902,
            true,
        )
    }

    @Test
    fun `create can activate free display promo`() {
        val pbcWithActivePromotion = createPbcWithActivatedFreeDisplay()
        val pbcPromo = pbcWithActivePromotion.productBasedCollectionPromos.single()

        val promoCode = getPromoCode(pbcPromo.token?.toToken()!!)
        assertActiveBrandPromoCollection(pbcWithActivePromotion.token!!.toToken(), promoCode)
    }

    @Test
    fun `update can activate free display promo on state change`() {
        val brandToken = brandUserTester.brandToken
        val thumbnailImage = brandUserTester.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brandToken.toToken())

        // can activate promotion on update - pbc.state
        val pbcInDraftState = brandUserTester.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(collectionProduct),
                brandToken = brandUserTester.brandToken,
                thumbnailImage = thumbnailImage,
                state = ProductBasedCollectionState.DRAFT,
            ),
        )
        assertNoActiveBrandPromoCollection(pbcInDraftState.token!!.toToken())
        updatePromoStates(
            pbc = pbcInDraftState,
            state = ProductBasedCollectionState.PUBLISHED,
        )

        val pbcPromo = pbcInDraftState.productBasedCollectionPromos.single()
        val promoCode = getPromoCode(pbcPromo.token?.toToken()!!)
        assertActiveBrandPromoCollection(pbcInDraftState.token!!.toToken(), promoCode)
    }

    @Test
    fun `update can activate free display promo on isActive change`() {
        val brandToken = brandUserTester.brandToken
        val thumbnailImage = brandUserTester.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brandToken.toToken())

        // can activate promotion on update - pbcPromo.isActive
        val inactivePbcPromo = productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(
            thumbnailImage,
            isActive = false,
        )
        val pbcWithInactivePromo = brandUserTester.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                token = null,
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandUserTester.brandToken,
                    collectionProduct,
                ),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUserTester.brandToken,
                thumbnailImage = thumbnailImage,
                productBasedCollectionPromos = listOf(inactivePbcPromo),
            ),
        )
        assertNoActiveBrandPromoCollection(pbcWithInactivePromo.token!!.toToken())
        updatePromoStates(
            pbc = pbcWithInactivePromo,
            isActive = true,
        )

        val pbcPromo = pbcWithInactivePromo.productBasedCollectionPromos.single()
        val promoCode = getPromoCode(pbcPromo.token?.toToken()!!)
        assertActiveBrandPromoCollection(pbcWithInactivePromo.token!!.toToken(), promoCode)
    }

    @Test
    fun `update can activate free display promo`() {
        val brandToken = brandUserTester.brandToken
        val thumbnailImage = brandUserTester.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brandToken.toToken())
        // can activate promotion on update
        val inactivePbcPromo = productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(
            thumbnailImage,
            isActive = false,
        )
        var pbcWithInactivePromo = brandUserTester.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                token = null,
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandUserTester.brandToken,
                    collectionProduct,
                ),
                state = ProductBasedCollectionState.DRAFT,
                brandToken = brandUserTester.brandToken,
                thumbnailImage = thumbnailImage,
                productBasedCollectionPromos = listOf(inactivePbcPromo),
            ),
        )
        assertNoActiveBrandPromoCollection(pbcWithInactivePromo.token!!.toToken())
        pbcWithInactivePromo = updatePromoStates(
            pbc = pbcWithInactivePromo,
            isActive = true,
        )
        assertNoActiveBrandPromoCollection(pbcWithInactivePromo.token!!.toToken())
        updatePromoStates(
            pbc = pbcWithInactivePromo,
            state = ProductBasedCollectionState.PUBLISHED,
        )

        val pbcPromo = pbcWithInactivePromo.productBasedCollectionPromos.single()
        val promoCode = getPromoCode(pbcPromo.token?.toToken()!!)
        assertActiveBrandPromoCollection(pbcWithInactivePromo.token!!.toToken(), promoCode)
    }

    @Test
    fun `change state can trigger deactivate and re-activate free display promo`() {
        val pbc = createPbcWithActivatedFreeDisplay()
        val pbcToken = pbc.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        val pbcPromo = pbc.productBasedCollectionPromos.single()

        val promoCode1 = getPromoCode(pbcPromo.token?.toToken()!!, 1)
        assertActiveBrandPromoCollection(pbcToken, promoCode1)
        assertDeactivatedBrandPromoCollection(pbcToken)

        clock.advance(1, TimeUnit.HOURS)

        val promoCodeEndedAt1 = clock.currentDateTime()
        updatePromoStates(
            pbc = pbc,
            isActive = false,
        )

        clock.advance(1, TimeUnit.HOURS)

        assertNoActiveBrandPromoCollection(pbcToken)
        assertDeactivatedBrandPromoCollection(
            pbcToken = pbcToken,
            promoCodeToEndedAt = mapOf(promoCode1 to promoCodeEndedAt1),
        )

        updatePromoStates(
            pbc = pbc,
            isActive = true,
        )

        clock.advance(1, TimeUnit.HOURS)

        val promoCode2 = getPromoCode(pbcPromo.token?.toToken()!!, 2)
        assertActiveBrandPromoCollection(pbcToken, promoCode2)

        assertDeactivatedBrandPromoCollection(
            pbcToken = pbcToken,
            promoCodeToEndedAt = mapOf(promoCode1 to promoCodeEndedAt1),
        )

        val promoCodeEndedAt2 = clock.currentDateTime()
        updatePromoStates(
            pbc = pbc,
            state = ProductBasedCollectionState.ARCHIVED,
        )

        assertNoActiveBrandPromoCollection(pbcToken)

        assertDeactivatedBrandPromoCollection(
            pbcToken = pbcToken,
            promoCodeToEndedAt = mapOf(
                promoCode1 to promoCodeEndedAt1,
                promoCode2 to promoCodeEndedAt2,
            ),
        )
    }

    @Test
    fun `multiple active collection promos have independent lifecycles when setting is enabled`() {
        settingsMutator.writeSingleValue(
            ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902,
            true,
        )
        var pbc1 = createPbcWithActivatedFreeDisplay()
        val pbc2 = createPbcWithActivatedFreeDisplay()
        val pbc1Token = pbc1.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        val pbc2Token = pbc2.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        val pbc1PromoToken = pbc1.productBasedCollectionPromos.single().token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>()
        val pbc2PromoToken = pbc2.productBasedCollectionPromos.single().token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>()

        assertActiveBrandPromoCollection(pbc1Token, getPromoCode(pbc1PromoToken))
        assertActiveBrandPromoCollection(pbc2Token, getPromoCode(pbc2PromoToken))

        pbc1 = updatePromoStates(pbc = pbc1, isActive = false)

        assertNoActiveBrandPromoCollection(pbc1Token)
        assertActiveBrandPromoCollection(pbc2Token, getPromoCode(pbc2PromoToken))

        updatePromoStates(pbc = pbc1, isActive = true)

        assertActiveBrandPromoCollection(pbc1Token, getPromoCode(pbc1PromoToken, 2))
        assertActiveBrandPromoCollection(pbc2Token, getPromoCode(pbc2PromoToken))
    }

    @Test
    fun `delete can disable all bpc promos`() {
        val pbc = createPbcWithActivatedFreeDisplay()
        val pbcToken = pbc.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        val pbcPromo = pbc.productBasedCollectionPromos.single()

        val promoCode = getPromoCode(pbcPromo.token?.toToken()!!, 1)
        assertActiveBrandPromoCollection(pbcToken, promoCode)
        assertDeactivatedBrandPromoCollection(pbcToken)

        brandUserTester.deleteProductBasedCollection(pbcToken)

        assertNoActiveBrandPromoCollection(pbcToken)

        assertDeactivatedBrandPromoCollection(
            pbcToken = pbcToken,
            promoCodeToEndedAt = mapOf(promoCode to clock.currentDateTime()),
        )
    }

    @Test
    fun `the same brand cannot concurrently create or update product based collections`() {
        val brandToken = brandUserTester.brandToken.toToken<BRAND>()
        var pbc1 = createPbcWithActivatedFreeDisplay()

        // Simulates an ongoing transaction.
        val lockName = "ProductBasedCollectionUpsert:$brandToken"
        val acquireResult = globalLock.tryAcquire(lockName = lockName, lockDurationMillis = 30_000L)
        check(acquireResult.lockAcquired)
        val lockValue = (acquireResult as GlobalLock.AcquireResult.Acquired).lockValue

        // Brand cannot update an existing pbc
        assertThatThrownBy {
            brandUserTester.updateProductBasedCollection(
                productBasedCollection = pbc1.copy(state = ProductBasedCollectionState.ARCHIVED),
            )
        }.isConflict("There's a concurrently product based collection upsert for $brandToken.")

        // Brand cannot create a new pbc
        assertThatThrownBy {
            brandUserTester.createProductBasedCollection(
                productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                    products = listOf(productBuilderProvider.get().build(brandToken)),
                    brandToken = brandToken.id,
                    thumbnailImage = brandUserTester.uploadImage(),
                ),
            )
        }.isConflict("There's a concurrently product based collection upsert for $brandToken.")

        // Another brand can create a new pbc
        val brand2Token = brandBuilderProvider.get().build().token!!.toToken<BRAND>()
        val brandUserTester2 = brandUserTesterFactory.signUp(brand2Token.id)

        val anotherBrandPbc = brandUserTester2.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(productBuilderProvider.get().build(brand2Token)),
                brandToken = brand2Token.id,
                thumbnailImage = brandUserTester2.uploadImage(),
            ),
        )

        assertThat(anotherBrandPbc.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)

        // Ensures update resumes once lock is released.
        globalLock.tryRelease(lockName, lockValue, 30_000L)
        pbc1 = brandUserTester.updateProductBasedCollection(
            productBasedCollection = pbc1.copy(state = ProductBasedCollectionState.ARCHIVED),
        )

        assertThat(pbc1.state).isEqualTo(ProductBasedCollectionState.ARCHIVED)
    }

    @Test
    fun `brand cannot activate a PBC promo while another is active when setting is disabled - DRAFT ARCHIVED`() {
        val brandToken = brandUserTester.brandToken
        settingsMutator.writeSingleValue(
            ProductBasedCollectionSettings.ENABLE_MULTIPLE_COLLECTION_FREE_DISPLAYS_260902,
            false,
        )
        val thumbnailImage2 = brandUserTester.uploadImage()
        val collectionProduct2 = productBuilderProvider.get().build(brandToken.toToken())

        // pbc1 is active and PUBLISHED
        var pbc1 = createPbcWithActivatedFreeDisplay()
        assertThat(pbc1.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
        assertThat(pbc1.productBasedCollectionPromos.single().isActive).isTrue()

        // Archive pbc1, but keep the promo active
        pbc1 = brandUserTester.updateProductBasedCollection(pbc1.copy(state = ProductBasedCollectionState.ARCHIVED))
        assertThat(pbc1.state).isEqualTo(ProductBasedCollectionState.ARCHIVED)
        assertThat(pbc1.productBasedCollectionPromos.single().isActive).isTrue()

        // Attempt to make pbc2 as DRAFT and 'active' display promo
        var pbc2 = brandUserTester.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(collectionProduct2),
                brandToken = brandToken,
                thumbnailImage = thumbnailImage2,
                state = ProductBasedCollectionState.DRAFT,
            ),
        )

        assertThat(pbc2.state).isEqualTo(ProductBasedCollectionState.DRAFT)
        assertThat(pbc2.productBasedCollectionPromos.single().isActive).isFalse()

        // Try to activate pbc2's promo directly
        var pbc2Promo = pbc2.productBasedCollectionPromos.single()
        pbc2 = brandUserTester.updateProductBasedCollection(
            productBasedCollection = pbc2.copy(
                productBasedCollectionPromos = listOf(pbc2Promo.copy(isActive = true)),
            ),
        )

        assertThat(pbc2.state).isEqualTo(ProductBasedCollectionState.DRAFT)
        assertThat(pbc2.productBasedCollectionPromos.single().isActive).isFalse()

        // Deactivate pbc1's promo
        val pbc1Promo = pbc1.productBasedCollectionPromos.single()
        pbc1 = brandUserTester.updateProductBasedCollection(
            productBasedCollection = pbc1.copy(
                productBasedCollectionPromos = listOf(pbc1Promo.copy(isActive = false)),
            ),
        )

        assertThat(pbc1.state).isEqualTo(ProductBasedCollectionState.ARCHIVED)
        assertThat(pbc1.productBasedCollectionPromos.single().isActive).isFalse()

        // pbc2's promo can now be activated
        pbc2Promo = pbc2.productBasedCollectionPromos.single()
        pbc2 = brandUserTester.updateProductBasedCollection(
            productBasedCollection = pbc2.copy(
                productBasedCollectionPromos = listOf(pbc2Promo.copy(isActive = true)),
            ),
        )

        assertThat(pbc2.state).isEqualTo(ProductBasedCollectionState.DRAFT)
        assertThat(pbc2.productBasedCollectionPromos.single().isActive).isTrue()
    }

    @Test
    fun `brands can activate a PBC promo inactive pbc`() {
        val brandToken = brandUserTester.brandToken
        val thumbnailImage2 = brandUserTester.uploadImage()
        val collectionProduct2 = productBuilderProvider.get().build(brandToken.toToken())

        val productBasedCollection = createPbcWithActivatedFreeDisplay()

        assertThat(productBasedCollection.productBasedCollectionPromos.single().isActive).isTrue()

        val pbcToken = productBasedCollection.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        brandUserTester.deleteProductBasedCollection(pbcToken)

        transactor.callReplicaReadOnly { session ->
            val dbDeletedPbc = ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                session,
                pbcToken,
                listOf(ProductBasedCollectionState.DELETED),
            )
            assertThat(dbDeletedPbc!!.promos.single().isActive).isFalse()
        }

        val pbc2WithActivePromo = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
            products = listOf(collectionProduct2),
            brandToken = brandUserTester.brandToken,
            thumbnailImage = thumbnailImage2,
        )
        assertThat(pbc2WithActivePromo.productBasedCollectionPromos.single().isActive).isTrue()
    }

    private fun createPbcWithActivatedFreeDisplay(): ProductBasedCollection {
        val brandToken = brandUserTester.brandToken
        val thumbnailImage = brandUserTester.uploadImage()
        val collectionProduct = productBuilderProvider.get().build(brandToken.toToken())

        val pbc = brandUserTester.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(collectionProduct),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUserTester.brandToken,
                thumbnailImage = thumbnailImage,
            ),
        )

        assertThat(pbc.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
        val pbcPromo = pbc.productBasedCollectionPromos.single()

        with(pbcPromo) {
            assertThat(token).isNotNull()
            assertThat(token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>()).isNotNull()
            assertThat(type).isEqualTo(FREE_DISPLAY)
            assertThat(qualificationType).isEqualTo(MINIMUM_AMOUNT)
            assertThat(minimumOrderAmount).isEqualTo(moneyOf(200_00L, USD))
            assertThat(isActive).isTrue()
        }

        return pbc
    }

    private fun getPromoCode(
        pbcPromoToken: Token<PRODUCT_BASED_COLLECTION_PROMO>,
        times: Int = 1,
    ): String = "${pbcPromoToken.id}_$times"

    private fun updatePromoStates(
        pbc: ProductBasedCollection,
        state: ProductBasedCollectionState? = null,
        isActive: Boolean? = null,
    ): ProductBasedCollection {
        val pbcPromo = pbc.productBasedCollectionPromos.single()
        val updatedPbcPromo = pbcPromo.copy(
            isActive = isActive ?: pbcPromo.isActive,
        )

        val updatedPbc = pbc.copy(
            state = state ?: pbc.state,
            productBasedCollectionPromos = listOf(updatedPbcPromo),
        )

        return brandUserTester.updateProductBasedCollection(updatedPbc)
    }

    private fun assertNoActiveBrandPromoCollection(pbcToken: Token<PRODUCT_BASED_COLLECTION>) {
        transactor.callPrimaryReadOnly { session ->
            val dbPbc = ProductBasedCollectionQueries.findByToken(session, pbcToken)
            val dbPbcPromo = dbPbc.promos.single()

            assertThat(dbPbcPromo.activeBrandPromoCollection).isNull()
        }
    }

    private fun assertActiveBrandPromoCollection(pbcToken: Token<PRODUCT_BASED_COLLECTION>, code: String) {
        transactor.callPrimaryReadOnly { session ->
            val dbPbc = ProductBasedCollectionQueries.findByToken(session, pbcToken)
            val dbPbcPromo = dbPbc.promos.single()

            assertThat(dbPbcPromo.activeBrandPromoCollection).isNotNull()
            val brandPromoCollection = dbPbcPromo.activeBrandPromoCollection!!
            assertThat(brandPromoCollection.state).isEqualTo(BrandPromoCollection.State.ACTIVE)
            assertThat(brandPromoCollection.getBrandPromos().single().product?.token)
                .isEqualTo(dbPbcPromo.freeDisplayProduct.productToken)
            assertThat(brandPromoCollection.code).isEqualTo(code)
        }
    }

    private fun assertDeactivatedBrandPromoCollection(
        pbcToken: Token<PRODUCT_BASED_COLLECTION>,
        promoCodeToEndedAt: Map<String, DateTime> = mapOf(),
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbPbc = ProductBasedCollectionQueries.findByToken(session, pbcToken)
            val dbPbcPromo = dbPbc.promos.single()

            assertThat(dbPbcPromo.deactivatedBrandPromoCollections.size).isEqualTo(promoCodeToEndedAt.size)

            for (deactivatedBrandPromoCollection in dbPbcPromo.deactivatedBrandPromoCollections) {
                val promoCode = deactivatedBrandPromoCollection.code

                assertThat(promoCodeToEndedAt.containsKey(promoCode)).isTrue()
                assertThat(deactivatedBrandPromoCollection.endAt).isEqualTo(promoCodeToEndedAt[promoCode])
                assertThat(deactivatedBrandPromoCollection.state).isEqualTo(BrandPromoCollection.State.CANCELED)

                val collectionEdit = BrandPromoCollectionEditTestQueries
                    .findByCollectionToken(session, deactivatedBrandPromoCollection.token)
                    .single()
                assertThat(collectionEdit.oldState).isEqualTo(BrandPromoCollection.State.ACTIVE)
                assertThat(collectionEdit.newState).isEqualTo(BrandPromoCollection.State.CANCELED)
                assertThat(collectionEdit.newEndAt!!.isEqual(promoCodeToEndedAt[promoCode])).isTrue()
            }
        }
    }
}
