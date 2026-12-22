package com.faire.catalogs.product_listing_quality.content_suggestions

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.service.content_suggestions.ListingQualityProductChangeEvent
import com.faire.catalogs.product_listing_quality.service.content_suggestions.ListingQualityProductChangeKinesisRecorder
import com.faire.catalogs.updateProduct
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class ProductContentChangeEventListenerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var recorder: ListingQualityProductChangeKinesisRecorder

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        clearBufferedRecords()
    }

    private val streamName: String
        get() = recorder.getDeliveryStreamName()

    /** Flush before reset — buffered records would otherwise leak into the next test's assertions. */
    private fun clearBufferedRecords() {
        recorder.flush().get()
        kinesisFirehoseClient.reset()
    }

    @Test
    fun `inserting a product emits an event with the inserted name`() {
        val product = productBuilderProvider.get()
            .setName("Original name")
            .build(brand)
        val productTokenId = product.token!!

        val insertRecord = popRecords().first { it.productToken == productTokenId }
        assertThat(insertRecord.productToken).isEqualTo(productTokenId)
        assertThat(insertRecord.name).isEqualTo("Original name")
        assertThat(insertRecord.changedAt).isNotNull()
    }

    @Test
    fun `updating description emits an event with the new description and null image fields`() {
        val product = productBuilderProvider.get()
            .setName("Old name")
            .setDescription("Old description")
            .setImages(listOf(heroImage("http://test.test/hero.jpg")))
            .build(brand)
        clearBufferedRecords()

        catalogsCRUDApiHelper.updateProduct(
            product.toBrandProductUpdate().copy(description = "New description"),
        )

        val records = popRecords()
        val productTokenId = product.token!!
        assertThat(records.map { it.productToken }).contains(productTokenId)
        val record = records.last { it.productToken == productTokenId }
        assertThat(record.description).isEqualTo("New description")
        assertThat(record.bestImageToken).isNull()
        assertThat(record.imageTokens).isNull()
        assertThat(record.version).isGreaterThanOrEqualTo(1L)
    }

    @Test
    fun `removing a secondary image via setImages emits an event with shrunken imageTokens but unchanged bestImageToken`() {
        // Mirrors the strict image-only path of ProductImageManager.removeProductImage.
        val product = productBuilderProvider.get()
            .setImages(
                listOf(
                    heroImage("http://test.test/hero.jpg"),
                    productImage("http://test.test/secondary.jpg", sequence = 2),
                ),
            )
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val initialImageTokenIds = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).images.map { it.token.id }.sorted()
        }
        val heroImageTokenId = transactor.callPrimaryReadOnly { session ->
            ProductQueries.findByToken(session, productToken).getBestImage()!!.token.id
        }
        clearBufferedRecords()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val remainingImages = dbProduct.images.filter { it.url != "http://test.test/secondary.jpg" }
            dbProduct.setImages(remainingImages)
        }

        val records = popRecords().filter { it.productToken == productToken.id }
        assertThat(records)
            .withFailMessage(
                "Expected at least one ListingQualityProductChangeEvent for $productToken " +
                    "after a setImages-only write, but got nothing.",
            )
            .isNotEmpty()
        val record = records.last()
        assertThat(record.bestImageToken).isEqualTo(heroImageTokenId)
        assertThat(record.imageTokens)
            .hasSize(1)
            .containsExactly(heroImageTokenId)
            .doesNotContainAnyElementsOf(initialImageTokenIds.minus(heroImageTokenId))
    }

    @Test
    fun `flipping sale state without changing lifecycleState does not emit an event`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        clearBufferedRecords()

        transactor.callPrimary { session ->
            ProductQueries.findByToken(session, productToken).states.notForSale()
        }

        val records = popRecords()
        assertThat(records.none { it.productToken == productToken.id })
            .withFailMessage(
                "Expected no ListingQualityProductChangeEvent for $productToken after a sale-state-only " +
                    "change, but got: $records",
            )
            .isTrue()
    }

    @Test
    fun `updating only a non-watched column does not emit an event`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.PUBLISHED)
            .publishWithoutDefaultTaxonomyType()
            .build(brand)
        clearBufferedRecords()

        catalogsCRUDApiHelper.updateProduct(
            product.toBrandProductUpdate().copy(
                taxonomyType = TaxonomyType(
                    token = categoryTestUtils.createTaxonomyTypeWithName("Test Type").id,
                ),
            ),
        )

        val records = popRecords()
        val productTokenId = product.token!!
        assertThat(records.none { it.productToken == productTokenId })
            .withFailMessage(
                "Did not expect any ListingQualityProductChangeEvent for product $productTokenId " +
                    "after updating only the taxonomy type, but got: $records",
            )
            .isTrue()
    }

    private fun popRecords(): List<ListingQualityProductChangeEvent> {
        recorder.flush().get()
        return kinesisFirehoseClient.getRecordsOrEmpty(streamName)
            .filterIsInstance<ListingQualityProductChangeEvent>()
    }

    private fun heroImage(url: String): Image = Image(
        width = 1024,
        height = 768,
        tags = listOf("hero"),
        type = Image.Type.HERO,
        sequence = 1,
        url = url,
    )

    private fun productImage(url: String, sequence: Long): Image = Image(
        width = 1024,
        height = 768,
        tags = listOf("product"),
        type = Image.Type.PRODUCT,
        sequence = sequence,
        url = url,
    )
}
