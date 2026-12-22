package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.products.singleProductOptionOrNull
import com.faire.catalogs.products.updateProductOption
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.shopify.ShopifyProduct
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class FaireProductContentChangedJobHandlerDimensionsTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var faireProductContentChangedJobHandler: FaireProductContentChangedJobHandler

    @Inject
    private lateinit var faireProductScopedContentChangedJobHandler: FaireProductScopedContentChangedJobHandler

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var shopifyProduct: ShopifyProduct
    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
        shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(
                id = 123,
                variantUpdatedAt = clock.currentInstant().toString(),
            ),
            enrich = true,
        )
        brandsPosTester.runShopifyProductPullTasks()
        posProductId = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbPosProductTable) { posProduct ->
                addEq(posProduct.pos_link, brandsPosTester.posLinkId!!)
            }.uniqueResult()!!.id
        }
    }

    @Test
    fun `syncing a Shopify weight change keeps the Faire item dimensions`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        setFaireOptionDimensions()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(weight = 2.5, weightUnit = "kg")
                    },
                ),
            )
        }

        assertThat(faireOptionMeasurements()).isEqualTo(faireDimensions(weight = 2.5, massUnit = MassUnit.KILOGRAMS))
    }

    @Test
    fun `clearing the Shopify weight clears Faire weight but keeps the Faire item dimensions`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        setFaireOptionDimensions()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = shopifyProduct.variants.map { variant ->
                        variant.copy(weight = 0.0)
                    },
                ),
            )
        }

        assertThat(faireOptionMeasurements()).isEqualTo(faireDimensions(weight = null, massUnit = null))
    }

    @Test
    fun `scoped weight backfill keeps the Faire item dimensions`() {
        brandsPosTester.enableContentSyncFields(pushWeight = true)
        setFaireOptionDimensions()

        val jobRun = faireProductScopedContentChangedJobHandler.handle(
            FaireProductScopedContentChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                fields = setOf(ContentSyncField.WEIGHT),
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(faireOptionMeasurements()).isEqualTo(faireDimensions(weight = 420.0, massUnit = MassUnit.GRAMS))
    }

    @Test
    fun `does not push measurements for an option missing from the Faire product`() {
        brandsPosTester.enableContentSyncFields(pushNames = true, pushWeight = true)
        val optionToken = faireOptionToken()
        serviceEventFixture.updateProductOption(optionToken) { event ->
            event.copy(productToken = Token.generate())
        }
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)

        val jobRun = faireProductContentChangedJobHandler.handle(
            job = FaireProductContentChangedJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                changeSet = null,
                pushAllContent = true,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        with(takeLastUpdateProductRequest().product!!) {
            assertThat(options).isEmpty()
            assertThat(updateMask!!.paths).containsExactly("name")
        }
    }

    private fun faireOptionToken(): Token<PRODUCT_OPTION> {
        return brandFaireInternalClient.getAllProducts(brandToken.id).single().options.single().token!!.toToken()
    }

    private fun setFaireOptionDimensions() {
        serviceEventFixture.updateProductOption(faireOptionToken()) { event ->
            event.copy(
                physicalMeasurements = event.physicalMeasurements!!.copy(
                    distanceUnit = DistanceUnit.INCHES,
                    length = 10.0,
                    width = 20.0,
                    height = 30.0,
                ),
            )
        }
    }

    private fun faireOptionMeasurements(): Measurements? {
        return serviceEventFixture.singleProductOptionOrNull(faireOptionToken())?.physicalMeasurements
    }

    private fun faireDimensions(weight: Double?, massUnit: MassUnit?): Measurements {
        return Measurements(
            weight = weight,
            massUnit = massUnit,
            distanceUnit = DistanceUnit.INCHES,
            length = 10.0,
            width = 20.0,
            height = 30.0,
        )
    }

    private fun takeLastUpdateProductRequest(): UpdateProductRequest {
        val requests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
        assertThat(requests).isNotEmpty()
        return requests.last()
    }
}
