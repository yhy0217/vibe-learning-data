package com.faire.product_based_collections

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.events.replication.EnsureProductReplicationFromCatalogsService
import com.faire.catalogs.proto.CreateProductResponse
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.product.ProductCreationSourceTracker
import com.faire.product_based_collections.ProductBasedCollectionBrandsCache.BrandView
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY
import com.faire.proto.data.ProductOption
import com.faire.proto.measurements.Measurements
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val COLLECTION_TOKEN = Token.generate<PRODUCT_BASED_COLLECTION>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private const val DISPLAY_NAME = "Display"
private const val DISPLAY_DESCRIPTION = "Display description"
private const val DISPLAY_PRICE_CENTS = 10_00L
private const val DISPLAY_IMAGE_URL = "https://example.com/display.jpg"
private const val DISPLAY_SKU = "DISPLAY-SKU"

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class DisplayProductManagerTest {
    private lateinit var ensureProductReplicationFromCatalogsService:
        EnsureProductReplicationFromCatalogsService
    private lateinit var replicatedProductsAndOptionsTokens: MutableSet<Token<PRODUCT>>
    private lateinit var subject: DisplayProductManager

    @BeforeEach
    fun setUp() {
        val transactor = mockk<Transactor>(relaxed = true)
        every {
            transactor.callPrimaryReadOnly<Set<Token<PRODUCT_OPTION>>>(any(), any())
        } returns setOf(PRODUCT_OPTION_TOKEN)

        val productBasedCollectionBrandsCache = mockk<ProductBasedCollectionBrandsCache>()
        every { productBasedCollectionBrandsCache.getBrand(BRAND_TOKEN) } returns BrandView(BRAND_TOKEN, USD)

        val productCreationSourceTracker = mockk<ProductCreationSourceTracker>()
        every {
            productCreationSourceTracker.getSourceForCurrentUserWith(
                BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY,
            )
        } returns ProductCreationSource(
            createdBy = null,
            createdByUserToken = null,
            createdWith = BRAND_PORTAL_FREE_MERCHANDISING_DISPLAY,
        )

        replicatedProductsAndOptionsTokens = mutableSetOf()
        val catalogsServiceClient = mockk<CatalogsServiceClient>()
        every { catalogsServiceClient.createProduct(any()) } returns CreateProductResponse(
            product = Product(token = PRODUCT_TOKEN.id),
        )
        every { catalogsServiceClient.updateProduct(any()) } answers {
            replicatedProductsAndOptionsTokens.clear()
            UpdateProductResponse(
                product = Product(token = PRODUCT_TOKEN.id),
            )
        }

        ensureProductReplicationFromCatalogsService =
            mockk<EnsureProductReplicationFromCatalogsService>(relaxed = true)
        every {
            ensureProductReplicationFromCatalogsService.checkAndForceProductsAndOptionsReplication(any())
        } answers {
            replicatedProductsAndOptionsTokens.addAll(firstArg<Set<Token<PRODUCT>>>())
        }

        subject = DisplayProductManager(
            transactor = transactor,
            productCreationSourceTracker = productCreationSourceTracker,
            productBasedCollectionBrandsCache = productBasedCollectionBrandsCache,
            catalogsServiceClient = catalogsServiceClient,
            ensureProductReplicationFromCatalogsService = ensureProductReplicationFromCatalogsService,
        )
    }

    @Test
    fun `create forces replication for the display product and its options`() {
        val createdProductToken = subject.create(createDisplayProductCreateData())

        assertThat(createdProductToken).isEqualTo(PRODUCT_TOKEN)
        assertThat(replicatedProductsAndOptionsTokens).containsExactly(PRODUCT_TOKEN)
    }

    @Test
    fun `update forces replication for the display product and its options`() {
        subject.update(
            newUpdatedData = createDisplayProductCreateData(),
            productToken = PRODUCT_TOKEN,
        )

        assertThat(replicatedProductsAndOptionsTokens).containsExactly(PRODUCT_TOKEN)
    }

    private fun createDisplayProductCreateData(): DisplayProductCreateData =
        DisplayProductCreateData(
            brandToken = BRAND_TOKEN,
            collectionToken = COLLECTION_TOKEN,
            name = DISPLAY_NAME,
            description = DISPLAY_DESCRIPTION,
            price = ProductOption.Price(
                wholesalePrice = FaireMoney(
                    amountCents = DISPLAY_PRICE_CENTS,
                    currency = USD.code,
                ),
            ),
            image = Image(url = DISPLAY_IMAGE_URL),
            measurements = Measurements(),
            productSku = DISPLAY_SKU,
        )
}
