package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.ShopifyProductSyncTestHelper
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ImageContentSyncValidatorComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var imageContentSyncValidator: ImageContentSyncValidator

    @Inject
    private lateinit var shopifyProductSyncTestHelper: ShopifyProductSyncTestHelper

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var posProductId: Id<DbPosProduct>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
        brandsPosTester.enableContentSyncFields(pushImages = true)
        val shopifyProductData = setupSingleProduct()
        shopifyProduct = shopifyProductData.shopifyProduct
        posProductId = shopifyProductData.posProductId
        productToken = shopifyProductData.productToken
    }

    @Test
    fun `returns Valid when all validation checks pass with image changes`() {
        val changeSet = buildProductImageChangeSet()

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = changeSet,
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Valid::class.java)
        with(result as BaseContentSyncValidator.ValidationResult.Valid) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(faireProductToken).isEqualTo(productToken)
        }
    }

    @Test
    fun `returns Invalid when brand does not have content sync enabled`() {
        brandsPosTester.disableContentSync()

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .isEqualTo("Brand does not have product image sync enabled.")
    }

    @Test
    fun `returns Invalid when brand has not upgraded to V2 Sales Channel`() {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
            session.delete(dbBrandLink!!.releaseStatuses!!)
        }

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .isEqualTo("Brand has not upgraded to V2 Sales Channel.")
    }

    @Test
    fun `returns Invalid when brand has not finished Shopify integration onboarding`() {
        brandsPosTester.resetIntegrationOnboardingStage()

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .isEqualTo("Brand hasn't finished integration onboarding flow yet.")
    }

    @Test
    fun `returns Invalid when images did not change for the product`() {
        val emptyChangeSet = ChangeSet.EMPTY

        val result1 = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = emptyChangeSet,
            pushAll = false,
        )

        assertThat(result1).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result1 as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .isEqualTo("No product image changes detected.")

        val unchangedChangeSet = MutableChangeSet().apply {
            this += PropertyChange.Unchanged(DbPosProduct::imagesV2)
        }

        val result2 = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = unchangedChangeSet,
            pushAll = false,
        )

        assertThat(result2).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result2 as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .isEqualTo("No product image changes detected.")
    }

    @Test
    fun `returns Invalid when pos product is cross matched with faire product`() {
        shopifyProductSyncTestHelper.setupCrossMatchedProduct(
            brandsPosTester = brandsPosTester,
            shopifyProduct = shopifyProduct,
        )

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .contains("Cross match")
            .contains("matched to multiple Faire products")
    }

    @Test
    fun `returns Valid when pos product is cross matched but only one match is valid`() {
        shopifyProductSyncTestHelper.setupCrossMatchedProduct(
            brandsPosTester = brandsPosTester,
            shopifyProduct = shopifyProduct,
            ignoreFirstMatch = true,
        )

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Valid::class.java)
    }

    @Test
    fun `returns Invalid when faire product is matched to multiple pos products`() {
        shopifyProductSyncTestHelper.setupReverseCrossMatchedProduct(
            brandsPosTester = brandsPosTester,
            shopifyProduct = shopifyProduct,
        )

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .contains("Cross match")
            .contains("matched to multiple POS products")
    }

    @Test
    fun `returns Invalid when no pos product match found with faire product`() {
        shopifyProductSyncTestHelper.unmatchAllProductOptions(brandsPosTester.posLinkToken!!)

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .contains("has no matches")
    }

    @Test
    fun `returns Valid after rematching product options`() {
        shopifyProductSyncTestHelper.unmatchAllProductOptions(brandsPosTester.posLinkToken!!)

        val resultBeforeRematch = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(resultBeforeRematch).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)

        shopifyProductSyncTestHelper.rematchProductOptions(brandsPosTester.posLinkToken!!)

        val resultAfterRematch = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = buildProductImageChangeSet(),
            pushAll = false,
        )

        assertThat(resultAfterRematch).isInstanceOf(BaseContentSyncValidator.ValidationResult.Valid::class.java)
    }

    @Test
    fun `returns Valid when pushAll is true regardless of changeSet`() {
        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = null,
            pushAll = true,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Valid::class.java)
    }

    @Test
    fun `returns Invalid when changeSet is null and pushAll is false`() {
        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = null,
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .isEqualTo("No product image changes detected.")
    }

    @Test
    fun `returns Invalid when only non-image fields change`() {
        val changeSet = MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::name,
                oldValue = "Old Name",
                newValue = "New Name",
            )
        }

        val result = imageContentSyncValidator.validate(
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            posProductId = posProductId,
            changeSet = changeSet,
            pushAll = false,
        )

        assertThat(result).isInstanceOf(BaseContentSyncValidator.ValidationResult.Invalid::class.java)
        assertThat((result as BaseContentSyncValidator.ValidationResult.Invalid).reason)
            .isEqualTo("No product image changes detected.")
    }

    private fun setupSingleProduct(): ShopifyProductData {
        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )

        // Create product on Faire via CreateFaireBrandProductJobHandler
        brandsPosTester.runShopifyProductPullTasks()

        val faireInternalProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        val productToken = faireInternalProducts.single().token!!.toToken<PRODUCT>()
        val posProductId = transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.createYawnCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
            }.uniqueResult()!!

            dbPosProduct.id
        }
        return ShopifyProductData(
            shopifyProduct = shopifyProduct,
            productToken = productToken,
            posProductId = posProductId,
        )
    }

    private fun buildProductImageChangeSet(): ChangeSet {
        return MutableChangeSet().apply {
            this += PropertyChange.Scalar(
                DbPosProduct::imagesV2,
                oldValue = null,
                newValue = "new-images",
            )
        }
    }

    private data class ShopifyProductData(
        val shopifyProduct: ShopifyProduct,
        val productToken: Token<PRODUCT>,
        val posProductId: Id<DbPosProduct>,
    )
}
