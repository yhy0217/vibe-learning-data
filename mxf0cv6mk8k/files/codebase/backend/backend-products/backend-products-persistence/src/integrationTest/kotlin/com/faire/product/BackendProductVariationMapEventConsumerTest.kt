package com.faire.product

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.updateProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.EventWrapper
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.StreamName
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.createImages
import com.faire.images.toImage
import com.faire.images.updateImages
import com.faire.internal_service.InternalServiceModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.Transactor
import com.faire.product.EntryName.Companion.COLOR_ENTRY_NAME
import com.faire.product.EntryName.Companion.SIZE_ENTRY_NAME
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.ProductVariationType
import com.faire.retailers.internal_service.CreateImagesRequest
import com.faire.retailers.internal_service.UpdateImagesRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.test_scenario.BrandAndAdminTestScenario
import com.faire.users.BrandUserTester
import com.faire.users.InternalServiceTester
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CATALOGS_MIGRATION)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule", InternalServiceModule::class)
internal class BackendProductVariationMapEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer: FakeCatalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer

    @Inject
    private lateinit var internalServiceTesterFactory: InternalServiceTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandAndAdminTestScenarioFactory: BrandAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var internalAPICaller: InternalServiceTester
    private var imageIdempotenceTokenCount: Int = 0

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(brandAndAdminTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUserTester
        internalAPICaller = internalServiceTesterFactory.create("catalogs")
    }

    @Test
    fun `inserting product variation map event works when product does not exist`() {
        val missingProductToken = "p_abcdef".toToken<PRODUCT>()

        // Create the product in the service event fixture. This populates the fake for fetching products.
        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductEventPayload(
            brandToken = brand.token!!.toToken(),
            productToken = missingProductToken,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.existsWithToken(session, missingProductToken)).isFalse()
        }

        val image = createImage(brandUser)

        serviceEventFixture.createProductVariationMap(
            productToken = missingProductToken,
            brandToken = brandUser.brandToken.toToken(),
            ProductVariationMapEvent.Entry(
                name = "color",
                type = ProductVariationType.COLOR,
                values = listOf(
                    ProductVariationMapEvent.Value(
                        value = "red",
                        orderIndex = 0,
                        images = listOf(),
                    ),
                    ProductVariationMapEvent.Value(
                        value = "blue",
                        orderIndex = 1,
                        images = listOf(image),
                    ),
                ),
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, missingProductToken)
            val variationMap = MutableProductVariationMapQueries.singleByProductToken(session, missingProductToken)

            assertThat(variationMap.brandToken).isEqualTo(dbProduct.brandToken)
            assertThat(dbProduct.variationMap.entries).hasSize(1)
            val colorEntry = dbProduct.variationMap.entries.single { it.name == COLOR_ENTRY_NAME }

            assertThat(colorEntry.valueEntries).allSatisfy { valueEntry ->
                assertThat(valueEntry.productVariationMapEntryName.isRawNameEqual("color")).isTrue()
                assertThat(valueEntry.productToken).isEqualTo(variationMap.productToken)
                assertThat(valueEntry.productVariationMapEntry).isEqualTo(colorEntry)
            }

            assertThat(colorEntry.productVariationMap).isEqualTo(variationMap)
            assertThat(colorEntry.values).containsExactly("red", "blue")
            assertThat(colorEntry.localizedData).isEmpty()
            val redValue = colorEntry.valueEntries.single { it.value == "red" }
            assertThat(redValue.images).isEmpty()
            assertThat(redValue.localizedData).isEmpty()
            val blueValue = colorEntry.valueEntries.single { it.value == "blue" }
            assertThat(blueValue.images.map { it.token.id }).containsExactly(image.token!!)
            assertThat(blueValue.localizedData).isEmpty()
        }
    }

    @Test
    fun `upserting variation map works correctly`() {
        val originalProduct = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, originalProduct.token)
            assertThat(dbProduct.variationMap.entries).isEmpty()
        }
        val image = createImage(brandUser)

        serviceEventFixture.createProductVariationMap(
            productToken = originalProduct.token,
            brandToken = originalProduct.brandToken,
            ProductVariationMapEvent.Entry(
                name = "color",
                type = ProductVariationType.COLOR,
                values = listOf(
                    ProductVariationMapEvent.Value(
                        value = "red",
                        orderIndex = 0,
                        images = listOf(),
                    ),
                    ProductVariationMapEvent.Value(
                        value = "blue",
                        orderIndex = 1,
                        images = listOf(image),
                    ),
                ),
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, originalProduct.token)
            val variationMap = MutableProductVariationMapQueries.singleByProductToken(session, originalProduct.token)

            assertThat(variationMap.brandToken).isEqualTo(dbProduct.brandToken)
            assertThat(dbProduct.variationMap.entries).hasSize(1)
            val colorEntry = dbProduct.variationMap.entries.single { it.name == COLOR_ENTRY_NAME }

            assertThat(colorEntry.valueEntries).allSatisfy { valueEntry ->
                assertThat(valueEntry.productVariationMapEntryName.isRawNameEqual("color")).isTrue()
                assertThat(valueEntry.productToken).isEqualTo(variationMap.productToken)
                assertThat(valueEntry.productVariationMapEntry).isEqualTo(colorEntry)
            }

            assertThat(colorEntry.productVariationMap).isEqualTo(variationMap)
            assertThat(colorEntry.values).containsExactly("red", "blue")
            assertThat(colorEntry.localizedData).isEmpty()
            val redValue = colorEntry.valueEntries.single { it.value == "red" }
            assertThat(redValue.images).isEmpty()
            assertThat(redValue.localizedData).isEmpty()
            val blueValue = colorEntry.valueEntries.single { it.value == "blue" }
            assertThat(blueValue.images.map { it.token.id }).containsExactly(image.token!!)
            assertThat(blueValue.localizedData).isEmpty()
        }

        val greenImage = createImage(brandUser, "http://pics.com/green.bmp")
        // Update the entry - note we're changing the case on the name.
        serviceEventFixture.updateProductVariationMap(originalProduct.token) { event ->
            event.copy(
                entries = listOf(
                    ProductVariationMapEvent.Entry(
                        name = "Color",
                        type = ProductVariationType.COLOR,
                        values = listOf(
                            ProductVariationMapEvent.Value(
                                value = "blue",
                                orderIndex = 0,
                                images = listOf(),
                            ),
                            ProductVariationMapEvent.Value("yellow", 1, listOf()),
                            ProductVariationMapEvent.Value("green", 2, listOf(greenImage)),
                        ),
                    ),
                    ProductVariationMapEvent.Entry(
                        name = "size",
                        type = ProductVariationType.SIZE,
                        values = listOf(
                            ProductVariationMapEvent.Value("S", 0, listOf()),
                            ProductVariationMapEvent.Value(
                                value = "XL",
                                orderIndex = 1,
                                images = listOf(),
                            ),
                        ),
                    ),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, originalProduct.token)
            val variationMap = MutableProductVariationMapQueries.singleByProductToken(session, originalProduct.token)

            assertThat(variationMap.brandToken).isEqualTo(dbProduct.brandToken)
            assertThat(dbProduct.variationMap.entries).hasSize(2)
            val colorEntry = dbProduct.variationMap.entries.single { it.name == COLOR_ENTRY_NAME }

            assertThat(colorEntry.valueEntries).allSatisfy { valueEntry ->
                assertThat(valueEntry.productVariationMapEntryName.isRawNameEqual("Color")).isTrue()
                assertThat(valueEntry.productToken).isEqualTo(variationMap.productToken)
                assertThat(valueEntry.productVariationMapEntry).isEqualTo(colorEntry)
            }
            assertThat(colorEntry.localizedData).isEmpty()
            assertThat(colorEntry.productVariationMap).isEqualTo(variationMap)
            assertThat(colorEntry.values).containsExactly("blue", "yellow", "green")
            val blueValue = colorEntry.valueEntries.single { it.value == "blue" }
            assertThat(blueValue.localizedData).isEmpty()
            assertThat(blueValue.images).isEmpty()
            val yellowValue = colorEntry.valueEntries.single { it.value == "yellow" }
            assertThat(yellowValue.localizedData).isEmpty()
            assertThat(yellowValue.images).isEmpty()
            val greenValue = colorEntry.valueEntries.single { it.value == "green" }
            assertThat(greenValue.localizedData).isEmpty()
            assertThat(greenValue.images.map { it.token.id })
                .containsExactly(greenImage.token!!)
            val sizeEntry = dbProduct.variationMap.entries.single { it.name == SIZE_ENTRY_NAME }
            assertThat(sizeEntry.values).containsExactly("S", "XL")

            assertThat(sizeEntry.productVariationMap).isEqualTo(variationMap)
            assertThat(sizeEntry.valueEntries).allSatisfy { valueEntry ->
                assertThat(valueEntry.productVariationMapEntryName.isRawNameEqual("size")).isTrue()
                assertThat(valueEntry.productVariationMapEntry).isEqualTo(sizeEntry)
                assertThat(valueEntry.localizedData).isEmpty()
            }
            assertThat(sizeEntry.localizedData).isEmpty()
        }

        val updatedGreenImage = updateImage(greenImage, listOf("new", "tags"))
        serviceEventFixture.updateProductVariationMap(originalProduct.token) { event ->
            event.copy(
                entries = listOf(
                    ProductVariationMapEvent.Entry(
                        name = "color",
                        type = ProductVariationType.COLOR,
                        values = listOf(
                            ProductVariationMapEvent.Value("green", 0, listOf(greenImage)),
                        ),
                    ),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, originalProduct.token)
            assertThat(dbProduct.variationMap.entries.single { it.name == COLOR_ENTRY_NAME }.valueEntries).hasSize(1)
            with(dbProduct.variationMap.getSpecificEntryValue("color", "green")!!) {
                assertThat(orderIndex).isEqualTo(0)
                assertThat(images.map { it.token.id }).containsExactly(updatedGreenImage.token!!)
                assertThat(dbProduct.variationMap.entries).noneMatch { it.name == SIZE_ENTRY_NAME }
            }
        }
    }

    /**
     * This test covers the collation requirements of entry names and values.
     * entry names must be accent sensitive, but case in-sensitive.
     * In MySQL 8.0+ we use utf8mb4_0900_as_ci for this.
     * In the past we used utf8mb4_general_ci which was accent in-sensitive
     * causing unique constraints to be tripped when attempting to sync entries
     * with names that only differed by an accented letter
     *
     * values use utf8mb4_bin which is accent and case sensitive, so they won't have
     * these sync issues, but the test ensures that we don't change to a collation
     * that doesn't maintain these accent sensitivities
     */
    @Test
    fun `accented characters in entry names and values are handled correctly during updates`() {
        // Create product
        val product = serviceEventFixture.createProduct(brandToken = brand.token!!.toToken())

        // Create variation map with non-accented characters
        serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = product.brandToken,
            entries = listOf(
                ProductVariationMapEvent.Entry(
                    name = "couleur", // French "color"
                    type = ProductVariationType.COLOR,
                    values = listOf(
                        ProductVariationMapEvent.Value(value = "rouge", orderIndex = 0, images = listOf()), // "red"
                        ProductVariationMapEvent.Value(value = "bleu", orderIndex = 1, images = listOf()), // "blue"
                    ),
                ),
            ),
        )

        // Verify creation
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            assertThat(dbProduct.variationMap.entries).hasSize(1)
            val entry = dbProduct.variationMap.entries.first()
            assertThat(entry.name.normalizedName).isEqualTo("couleur")
            assertThat(entry.valueEntries.map { it.value }).containsExactly("rouge", "bleu")
        }

        serviceEventFixture.updateProductVariationMap(product.token) { event ->
            event.copy(
                entries = listOf(
                    ProductVariationMapEvent.Entry(
                        name = "coûleur", // Use accented letter to check for accent sensitive collation
                        type = ProductVariationType.COLOR,
                        values = listOf(
                            ProductVariationMapEvent.Value(value = "rougé", orderIndex = 0, images = listOf()), // Added accent
                            ProductVariationMapEvent.Value(value = "bléu", orderIndex = 1, images = listOf()), // Added accent
                            ProductVariationMapEvent.Value(value = "vert", orderIndex = 2, images = listOf()), // New value
                        ),
                    ),
                ),
            )
        }

        // Entry count should still be 1 (CREATE + DELETE)
        // Value count should be 3 (2 DELETES + 3 CREATES)
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            assertThat(dbProduct.variationMap.entries).hasSize(1) // Still 1 entry
            val entry = dbProduct.variationMap.entries.first()
            assertThat(entry.name.normalizedName).isEqualTo("coûleur")
            assertThat(entry.valueEntries).hasSize(3) // 3 values, not 4
            assertThat(entry.valueEntries.map { it.value }).containsExactly("rougé", "bléu", "vert")
        }
    }

    @Test
    fun `localizable string ids are persisted on create and update`() {
        val product = serviceEventFixture.createProduct(brandToken = brand.token!!.toToken())

        val nameLocalizableStringId = LocalizableStringIdentifier.generate()
        val valueLocalizableStringId = LocalizableStringIdentifier.generate()

        serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = product.brandToken,
            ProductVariationMapEvent.Entry(
                name = "color",
                type = ProductVariationType.COLOR,
                nameLocalizableStringId = nameLocalizableStringId,
                values = listOf(
                    ProductVariationMapEvent.Value(
                        value = "red",
                        orderIndex = 0,
                        valueLocalizableStringId = valueLocalizableStringId,
                    ),
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val colorEntry = dbProduct.variationMap.entries.single { it.name == COLOR_ENTRY_NAME }
            assertThat(colorEntry.nameLocalizableStringId).isEqualTo(nameLocalizableStringId)
            val redValue = colorEntry.valueEntries.single { it.value == "red" }
            assertThat(redValue.valueLocalizableStringId).isEqualTo(valueLocalizableStringId)
        }

        val updatedNameLocalizableStringId = LocalizableStringIdentifier.generate()
        val updatedValueLocalizableStringId = LocalizableStringIdentifier.generate()

        serviceEventFixture.updateProductVariationMap(product.token) { event ->
            event.copy(
                entries = listOf(
                    ProductVariationMapEvent.Entry(
                        name = "color",
                        type = ProductVariationType.COLOR,
                        nameLocalizableStringId = updatedNameLocalizableStringId,
                        values = listOf(
                            ProductVariationMapEvent.Value(
                                value = "red",
                                orderIndex = 0,
                                valueLocalizableStringId = updatedValueLocalizableStringId,
                            ),
                        ),
                    ),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product.token)
            val colorEntry = dbProduct.variationMap.entries.single { it.name == COLOR_ENTRY_NAME }
            assertThat(colorEntry.nameLocalizableStringId).isEqualTo(updatedNameLocalizableStringId)
            val redValue = colorEntry.valueEntries.single { it.value == "red" }
            assertThat(redValue.valueLocalizableStringId).isEqualTo(updatedValueLocalizableStringId)
        }
    }

    @Test
    fun `events are consumed in batched`() {
        val productToken = Token.generate<PRODUCT>()

        catalogsRPCServiceInternalFetchEntityEventPayloadBlockingServer.addProductEventPayload(
            brandToken = brand.token!!.toToken(),
            productToken = productToken,
        )

        val events = (0..2).map {
            EventWrapper(
                event = ProductVariationMapEvent(
                    productToken = productToken,
                    brandToken = brand.token!!.toToken(),
                    version = 0,
                    entries = listOf(),
                ),
                published_at = clock.currentDateTime(),
                dispatched_at = clock.currentDateTime(),
                root_operation_id = "root_op_id",
                root_operation_type = "root_op_type",
                publisher = "test_service",
                publisher_region = null,
            )
        }
        eventBus.publishBatch(StreamName("product-variation-maps"), events)

        assertThat(jobPublisher.publishedJobsCount<BackendFetchVariationMapLocalizedDataJob>()).isEqualTo(1)
    }

    private fun createImage(brandUser: BrandUserTester, url: String = "http://pics.com/blue.bmp"): Image {
        val firstImage = CreateImagesRequest.ImageCreate(
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = url,
            ownerUserToken = brandUser.userToken,
            idempotenceToken = imageIdempotenceTokenCount.toString(),
        )
        val createdImages = internalAPICaller.createImages(
            CreateImagesRequest(imageCreates = listOf(firstImage)),
        ).images.map { it.toImage() }
        assertThat(createdImages).hasSize(1)
        imageIdempotenceTokenCount++
        return createdImages.first()
    }

    private fun updateImage(image: Image, tags: List<String>): Image {
        return internalAPICaller.updateImages(
            UpdateImagesRequest(
                imageUpdates = listOf(
                    UpdateImagesRequest.ImageUpdate(
                        token = image.token,
                        sequence = image.sequence,
                        tags = tags,
                        type = Image.Type.PRODUCT,
                    ),
                ),
            ),
        ).images.single().toImage()
    }
}
