package com.faire.catalogs.products.internal

import com.faire.api.isUnwrappedTypedServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.internal.service.ShopIntegrationCreateProductHelper
import com.faire.catalogs.proto.InternalCreateProductRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.cache.WireAdapter
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.images.ImagesCdnHostProvider
import com.faire.images.createImage
import com.faire.images.imageUrl
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductCreationSource.Companion.SHOP_INTEGRATION_SOURCE
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationMap.Entry
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.retailers.internal_service.InternalProductOption.Variation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXISTING_OPTION_IDEMPOTENCE_TOKEN = "existing_option_idempotence_token"
private const val ADDED_OPTION_IDEMPOTENCE_TOKEN = "added_option_idempotence_token"

private object ShopIntegrationAddPreorderOptionTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

/**
 * Adding a variant to an existing product goes through a product update; these cover a new preorder option with no
 * ship date on a published product.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopIntegrationAddPreorderOptionTest {
    @MiskTestModule
    private val module = ShopIntegrationAddPreorderOptionTestModule

    @Inject
    private lateinit var createProductHelper: ShopIntegrationCreateProductHelper

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var imagesCdnHostProvider: ImagesCdnHostProvider

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var configVars: ConfigVars

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        configVars.overrideConfigValue(BackendConfigKey.FASTLY_CDN_URL, "https://faire-cdn.example.test")
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `adds a draft preorder option with no dates to a published product, which stays published`() {
        val productToken = createPublishedProduct()

        addOption(productToken, preorderOptionToAdd(lifecycleState = DRAFT))

        val product = fetchProduct()
        assertThat(product.lifecycleState).isEqualTo(PUBLISHED)
        with(product.options.single { it.idempotenceToken == ADDED_OPTION_IDEMPOTENCE_TOKEN }) {
            assertThat(lifecycleState).isEqualTo(DRAFT)
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(stopSellingAt).isNull()
        }
        assertThat(product.options.single { it.idempotenceToken == EXISTING_OPTION_IDEMPOTENCE_TOKEN }.lifecycleState)
            .isEqualTo(PUBLISHED)
    }

    @Test
    fun `rejects a published preorder option with no dates on a published product`() {
        val productToken = createPublishedProduct()

        assertThatThrownBy { addOption(productToken, preorderOptionToAdd(lifecycleState = PUBLISHED)) }
            .isUnwrappedTypedServiceException<ProductValidationException, _>(PRE_ORDERABLE_NEEDS_EXPECTED_SHIP_DATE)
    }

    private fun createPublishedProduct(): String {
        return createProductHelper.createProduct(
            InternalCreateProductRequest(
                brandToken = brand.token.id,
                product = CreateInternalProduct(
                    idempotenceToken = "product_idempotence_token",
                    name = "product_name",
                    lifecycleState = PUBLISHED,
                    imageTokens = listOf(
                        serviceEventFixture.createImage(Image(url = imagesCdnHostProvider.imageUrl("product.jpg")))
                            .token.id,
                    ),
                    unitMultiplier = 1L,
                    variationMap = ProductVariationMap(entries = listOf(Entry(name = "color", values = listOf("red")))),
                    options = listOf(
                        CreateInternalProductOption(
                            idempotenceToken = EXISTING_OPTION_IDEMPOTENCE_TOKEN,
                            variations = listOf(Variation(name = "color", value_ = "red")),
                            sku = "red",
                            lifecycleState = PUBLISHED,
                            prices = listOf(
                                InternalProductOption.Price(
                                    wholesalePrice = moneyOf(10L, currencyCode = "USD"),
                                    retailPrice = moneyOf(20L, currencyCode = "USD"),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ).product!!.token!!
    }

    private fun preorderOptionToAdd(lifecycleState: Product.LifecycleState): BrandProductOptionUpdate {
        return BrandProductOptionUpdate(
            idempotenceToken = ADDED_OPTION_IDEMPOTENCE_TOKEN,
            variations = listOf(ProductVariation(name = "color", value_ = "blue")),
            brandCode = "blue",
            lifecycleState = lifecycleState,
            orderabilityType = PREORDER,
            prices = listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(10L, currencyCode = "USD"),
                    retailPrice = moneyOf(20L, currencyCode = "USD"),
                    geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                ),
            ),
        )
    }

    private fun addOption(productToken: String, option: BrandProductOptionUpdate) {
        catalogsCRUDApiHelper.updateProduct(
            UpdateProductRequest(
                product = BrandProductUpdate(
                    token = productToken,
                    brandToken = brand.token.id,
                    options = listOf(option),
                    variationMap = ProductVariationMap(
                        entries = listOf(Entry(name = "color", values = listOf("red", "blue"))),
                    ),
                    updateMask = FieldMaskBuilder<BrandProductUpdate>()
                        .add(BrandProductUpdate::variationMap)
                        .add(BrandProductUpdate::options)
                        .build(),
                ),
                source = SHOP_INTEGRATION_SOURCE.toProto(),
            ),
        )
    }

    private fun fetchProduct(): Product {
        return transactor.callPrimaryReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { p ->
                addEq(p.brandToken, brand.token)
            }.list().single()
            wireAdapter.toWire(dbProduct).copy(options = wireAdapter.toWire(dbProduct.optionsIncludingDeleted))
        }
    }
}
