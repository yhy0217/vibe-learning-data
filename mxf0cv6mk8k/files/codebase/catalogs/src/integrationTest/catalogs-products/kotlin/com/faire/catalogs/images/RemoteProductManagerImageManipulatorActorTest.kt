package com.faire.catalogs.images

import com.faire.api.common.toValidatedToken
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toTagName
import com.faire.core.retrofit.safeExecute
import com.faire.images.FakeInternalImageServiceApi
import com.faire.images.ImageEvent
import com.faire.images.createImage
import com.faire.images.toImage
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.CreateImagesRequest
import com.faire.retailers.internal_service.InternalImage
import com.faire.retailers.internal_service.UpdateImagesRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class RemoteProductManagerImageManipulatorActorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var remoteProductManagerImageManipulatorActor: RemoteProductManagerImageManipulatorActor

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private val existingImage: Image by lazy {
        // Use a lazy to make it easier to test flows w/o an existing image.
        val existingImageToken = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE)
        internalImageServiceApi.addFakeImages(existingImageToken.id)

        val image = internalImageServiceApi.updateImages(
            UpdateImagesRequest(
                imageUpdates = listOf(
                    UpdateImagesRequest.ImageUpdate(
                        token = existingImageToken.id,
                        sequence = 0,
                        tags = listOf("existing"),
                    ),
                ),
            ),
        ).safeExecute().success!!
            .images.single().toImage()

        // Clear the existing events, ensure tests are more accurate
        eventBus.clearEvents<ImageEvent>()
        internalImageServiceApi.clearCallCounts()

        image
    }

    private val newImage = Image(
        url = "https://example.com/ghost.jpg",
        type = Image.Type.HERO,
        sequence = 0,
        tags = listOf(),
        width = 100,
        height = 100,
    )

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionToken: Token<PRODUCT_OPTION>
    private lateinit var ownerUserToken: Token<USER>
    private lateinit var productImages: List<Image>
    private lateinit var optionImage: Image
    private lateinit var blueVariationMapEntryImage: Image

    @BeforeEach
    fun setup() {
        val brandEvent = serviceEventFixture.createBrand()
        ownerUserToken = tokenGenerator.generateToken<USER>(TokenType.USER)

        productImages = listOf(
            Image(
                token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
                url = "http://pics.com/first.bmp",
                type = Image.Type.HERO,
            ),
            Image(
                token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
                url = "http://pics.com/second.bmp",
            ),
        )

        optionImage = Image(
            token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            url = "http://pics.com/third.bmp",
        )

        blueVariationMapEntryImage = Image(
            token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            url = "http://pics.com/blue.bmp",
        )
        serviceEventFixture.createImage(blueVariationMapEntryImage)

        val product = productBuilderProvider.get()
            .setImages(productImages)
            .withVariationMap(
                ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            name = "color",
                            type = ProductVariationType.COLOR,
                            entryValues = listOf(
                                ProductVariationMap.Entry.Value(
                                    value_ = "red",
                                    image = null,
                                ),
                                ProductVariationMap.Entry.Value(
                                    value_ = "blue",
                                    image = blueVariationMapEntryImage,
                                ),
                            ),
                        ),
                    ),
                ),
            )
            .addProductOption(listOf(ProductVariation("color", "red"))) {
                images(listOf(optionImage))
            }
            .build(brandEvent)
        productToken = product.token!!.toToken()
        optionToken = product.options.single().token!!.toToken()

        // Clear the existing events, ensure tests are more accurate
        eventBus.clearEvents<ImageEvent>()
        internalImageServiceApi.clearCallCounts()
    }

    @Test
    fun `updateImages creates missing images`() {
        remoteProductManagerImageManipulatorActor.updateImages(
            existingImages = setOf(existingImage),
            displayableEntityHumanIdentifier = "identifier",
            ownerUserToken = "u_123".toToken(),
            images = listOf(newImage),
        )

        assertThat(eventBus.takeEvents<ImageEvent>()).singleElement().satisfies { event ->
            assertThat(event.url).isEqualTo(newImage.url)
        }
    }

    @Test
    fun `updateImages updates existing images - match by token`() {
        remoteProductManagerImageManipulatorActor.updateImages(
            existingImages = setOf(existingImage),
            displayableEntityHumanIdentifier = "identifier",
            ownerUserToken = "u_123".toToken(),
            images = listOf(
                existingImage.copy(
                    type = Image.Type.PRODUCT,
                    tags = listOf("updated"),
                ),
            ),
        )

        assertThat(getImage(existingImage.token!!).tags).containsExactlyInAnyOrder(
            Image.Type.PRODUCT.toTagName(),
            "updated",
        )

        assertThat(eventBus.takeEvents<ImageEvent>()).singleElement().satisfies { event ->
            assertThat(event.token.id).isEqualTo(existingImage.token!!)
            assertThat(event.type).isEqualTo(Image.Type.PRODUCT)
            assertThat(event.tags).containsExactlyInAnyOrder(
                Image.Type.PRODUCT.toTagName(),
                "updated",
            )
        }
    }

    @Test
    fun `updateImages updates existing images - match by url`() {
        remoteProductManagerImageManipulatorActor.updateImages(
            existingImages = setOf(existingImage),
            displayableEntityHumanIdentifier = "identifier",
            ownerUserToken = "u_123".toToken(),
            images = listOf(
                existingImage.copy(
                    token = null,
                    type = Image.Type.PRODUCT,
                    tags = listOf("updated"),
                ),
            ),
        )

        assertThat(getImage(existingImage.token!!).tags).containsExactlyInAnyOrder(
            Image.Type.PRODUCT.toTagName(),
            "updated",
        )

        assertThat(eventBus.takeEvents<ImageEvent>()).singleElement().satisfies { event ->
            assertThat(event.token.id).isEqualTo(existingImage.token!!)
            assertThat(event.type).isEqualTo(Image.Type.PRODUCT)
            assertThat(event.tags).containsExactlyInAnyOrder(
                Image.Type.PRODUCT.toTagName(),
                "updated",
            )
        }
    }

    @Test
    fun `no calls to image service if all images exist and are properly associated already`() {
        val brandProductUpdate = getBrandProductUpdate()
        assertThat(remoteProductManagerImageManipulatorActor.resolveImages(brandProductUpdate, ownerUserToken))
            .isEqualTo(brandProductUpdate)
        // should have created the images for the product and the option, exactly once.
        assertThat(internalImageServiceApi.images).hasSize(
            productImages.size + 1, // option image count
        )
    }

    @Test
    fun `resolveImages without image payload skips product and option lookup`() {
        val brandProductUpdate = BrandProductUpdate(
            token = tokenGenerator.generateToken<PRODUCT>(TokenType.PRODUCT).id,
            name = "Updated Product Name",
            options = listOf(
                BrandProductOptionUpdate(
                    token = tokenGenerator.generateToken<PRODUCT_OPTION>(TokenType.PRODUCT_OPTION).id,
                ),
            ),
        )

        val result = remoteProductManagerImageManipulatorActor.resolveImages(brandProductUpdate, ownerUserToken)

        assertThat(result).isEqualTo(brandProductUpdate)
        assertThat(internalImageServiceApi.createImagesCallCount).isEqualTo(0)
        assertThat(internalImageServiceApi.updateImagesCallCount).isEqualTo(0)
    }

    @Test
    fun `missing images are fetched for DbProductVariationMapEntryValue`() {
        val unsyncedInternalImage = InternalImage(
            token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            version = 11,
            url = "http://pics.com/red.bmp",
        )
        val unsyncedImage = unsyncedInternalImage.toImage()
        val missingImage = Image(
            token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            url = "http://pics.com/green.bmp",
        )
        internalImageServiceApi.images[unsyncedInternalImage.token!!.toToken()] = unsyncedInternalImage

        val originalUpdate = getBrandProductUpdate()
        val brandProductUpdate = originalUpdate.copy(
            variationMap = originalUpdate.variationMap?.copy(
                entries = originalUpdate.variationMap!!.entries.map { entry ->
                    entry.copy(
                        entryValues = entry.entryValues.mapIndexed { index, entryValue ->
                            entryValue.copy(
                                image = if (index == 0) unsyncedImage else missingImage,
                            )
                        },
                    )
                },
            ),
        )

        with(
            remoteProductManagerImageManipulatorActor.resolveImages(brandProductUpdate, ownerUserToken)
                .variationMap!!.entries.single(),
        ) {
            assertThat(entryValues.first().image).isEqualTo(unsyncedImage)
            assertThat(entryValues.last().image).isEqualTo(missingImage)
        }

        // unsyncedImage was fetched, missingImage doesn't exist.
        transactor.callPrimaryReadOnly { session ->
            assertThat(ImageQueries.existsWithToken(session, unsyncedImage.token!!)).isTrue()
            assertThat(ImageQueries.existsWithToken(session, missingImage.token!!)).isFalse()
        }
    }

    /**
     * ProductVariationManager requires that all variation map entries have a resolved image tokens before the create
     * call, so we shouldn't lazily create them ahead of time.
     */
    @Test
    fun `images are not created for DbProductVariationMapEntryValue`() {
        internalImageServiceApi.images.clear()

        val newImageWithNoToken = Image(
            url = "http://pics.com/red.bmp",
        )

        val originalUpdate = getBrandProductUpdate()
        val brandProductUpdate = originalUpdate.copy(
            variationMap = originalUpdate.variationMap?.copy(
                entries = originalUpdate.variationMap!!.entries.map { entry ->
                    entry.copy(
                        entryValues = entry.entryValues.mapIndexed { index, entryValue ->
                            entryValue.copy(
                                image = if (index == 0) newImageWithNoToken else null,
                            )
                        },
                    )
                },
            ),
        )

        with(
            remoteProductManagerImageManipulatorActor.resolveImages(brandProductUpdate, ownerUserToken)
                .variationMap!!.entries.single(),
        ) {
            assertThat(entryValues.first().image).isEqualTo(newImageWithNoToken)
            assertThat(entryValues.last().image).isNull()
        }
        // No images were created.
        assertThat(internalImageServiceApi.images).isEmpty()
    }

    @Test
    fun `existing product and option images are used if the url matches the one associated with the entity`() {
        val originalUpdate = getBrandProductUpdate()

        // Change all the image tokens to something else.
        val brandProductUpdate = originalUpdate.copy(
            images = originalUpdate.images.map { image ->
                image.copy(
                    token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
                )
            },
            options = originalUpdate.options.map { option ->
                option.copy(
                    images = option.images.map { image ->
                        image.copy(
                            token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
                        )
                    },
                )
            },
        )

        // The resolver found the existing images by matching URLs and replaced all the tokens.
        assertThat(remoteProductManagerImageManipulatorActor.resolveImages(brandProductUpdate, ownerUserToken))
            .isEqualTo(originalUpdate)
    }

    @Test
    fun `missing images are created for products and options`() {
        val newProductImage = Image(
            token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            url = "http://pics.com/new.bmp",
        )
        val newOptionImage = Image(
            url = "http://pics.com/new_option.bmp",
        )
        val originalUpdate = getBrandProductUpdate()
        val brandProductUpdate = originalUpdate.copy(
            images = originalUpdate.images + newProductImage,
            options = originalUpdate.options.map { option ->
                option.copy(
                    images = option.images + newOptionImage,
                )
            },
        )

        // Only images from original creation
        assertThat(internalImageServiceApi.images.keys).hasSize(1 + 2) // (2 product + 1 option)

        // resolve images won't create any new images.
        val resolvedBrandProductUpdate = remoteProductManagerImageManipulatorActor
            .resolveImages(brandProductUpdate, ownerUserToken)
        assertThat(internalImageServiceApi.images).hasSize(1 + 2)

        assertThat(resolvedBrandProductUpdate).isEqualTo(
            originalUpdate.copy(
                images = originalUpdate.images + newProductImage.copy(token = null),
                options = originalUpdate.options.map { option ->
                    option.copy(
                        images = option.images + newOptionImage,
                    )
                },
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(ImageQueries.existsWithToken(session, newProductImage.token!!)).isFalse()
            assertThat(ImageQueries.existsWithToken(session, optionImage.token!!)).isFalse()
        }
    }

    @Test
    fun `product and option images are recreated if not associated with the entity`() {
        val newImages = internalImageServiceApi.createImages(
            CreateImagesRequest(
                imageCreates = listOf(
                    CreateImagesRequest.ImageCreate(
                        idempotenceToken = "new",
                        url = "http://pics.com/new.bmp",
                    ),
                    CreateImagesRequest.ImageCreate(
                        idempotenceToken = "new_option",
                        url = "http://pics.com/new_option.bmp",
                    ),
                ),
            ),
        ).safeExecute().success!!.images

        val newProductImage = newImages.first().toImage()
        val newOptionImage = newImages.last().toImage()

        val originalUpdate = getBrandProductUpdate()

        val brandProductUpdate = originalUpdate.copy(
            images = originalUpdate.images + newProductImage,
            options = originalUpdate.options.map { option ->
                option.copy(
                    images = option.images + newOptionImage,
                )
            },
        )

        val resolvedBrandProductUpdate = remoteProductManagerImageManipulatorActor
            .resolveImages(brandProductUpdate, ownerUserToken)
        assertThat(internalImageServiceApi.images).hasSize(1 + 2 + 2) // (2 product + 1 option) + 2 new
        assertThat(internalImageServiceApi.images.values.filter { it.url == "http://pics.com/new.bmp" }).hasSize(1)
        assertThat(internalImageServiceApi.images.values.filter { it.url == "http://pics.com/new_option.bmp" }).hasSize(
            1,
        )

        assertThat(resolvedBrandProductUpdate).isEqualTo(
            originalUpdate.copy(
                images = originalUpdate.images + newProductImage.copy(token = null),
                options = originalUpdate.options.map { option ->
                    option.copy(
                        images = option.images + newOptionImage.copy(token = null),
                    )
                },
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(ImageQueries.existsWithToken(session, newProductImage.token!!)).isTrue()
            assertThat(ImageQueries.existsWithToken(session, newOptionImage.token!!)).isTrue()
        }
    }

    @Test
    fun `updateImages with duplicate URLs matches by token not URL`() {
        val sharedUrl = "https://example.com/shared.jpg"
        val existingImage1 = createExistingImage(url = sharedUrl, tags = listOf("first"))
        val existingImage2 = createExistingImage(url = sharedUrl, tags = listOf("second"))

        val result = remoteProductManagerImageManipulatorActor.updateImages(
            existingImages = setOf(existingImage1, existingImage2),
            displayableEntityHumanIdentifier = "identifier",
            ownerUserToken = "u_123".toToken(),
            images = listOf(
                existingImage1.copy(
                    type = Image.Type.PRODUCT,
                    tags = listOf("updated_first"),
                ),
                existingImage2.copy(
                    type = Image.Type.LIFESTYLE,
                    tags = listOf("updated_second"),
                ),
            ),
        )

        assertThat(result).hasSize(2)
        assertThat(result.map { it.token }).containsExactlyInAnyOrder(existingImage1.token, existingImage2.token)
    }

    @Test
    fun `updateImages with duplicate URLs does not match two inputs to same existing image`() {
        val sharedUrl = "https://example.com/shared.jpg"
        val existingImage1 = createExistingImage(url = sharedUrl, tags = listOf("first"))
        val existingImage2 = createExistingImage(url = sharedUrl, tags = listOf("second"))

        val result = remoteProductManagerImageManipulatorActor.updateImages(
            existingImages = setOf(existingImage1, existingImage2),
            displayableEntityHumanIdentifier = "identifier",
            ownerUserToken = "u_123".toToken(),
            images = listOf(
                existingImage1.copy(tags = listOf("updated_first")),
                Image(url = sharedUrl, tags = listOf("url_only")),
            ),
        )

        assertThat(result).hasSize(2)
        val tokens = result.mapNotNull { it.token }
        assertThat(tokens).containsExactlyInAnyOrder(existingImage1.token, existingImage2.token)
    }

    @Test
    fun `updateImages with duplicate URLs and no token match treats both as new`() {
        val sharedUrl = "https://example.com/shared.jpg"
        val existingImage1 = createExistingImage(url = sharedUrl, tags = listOf("first"))
        val existingImage2 = createExistingImage(url = sharedUrl, tags = listOf("second"))

        val result = remoteProductManagerImageManipulatorActor.updateImages(
            existingImages = setOf(existingImage1, existingImage2),
            displayableEntityHumanIdentifier = "identifier",
            ownerUserToken = "u_123".toToken(),
            images = listOf(
                Image(url = sharedUrl, type = Image.Type.HERO, tags = listOf("new_by_url")),
            ),
        )

        assertThat(result).hasSize(1)
        assertThat(result.single().token).isNotIn(existingImage1.token, existingImage2.token)
    }

    @Test
    fun `resolveImages with duplicate URLs resolves each input image to distinct existing image`() {
        val sharedUrl = productImages.first().url!!

        val secondImageWithSameUrl = Image(
            token = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE).id,
            url = sharedUrl,
        )
        val dupeProductImages = productImages + secondImageWithSameUrl
        val brandEvent = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setImages(dupeProductImages)
            .build(brandEvent)
        val dupeProductToken = product.token!!.toToken<PRODUCT>()

        eventBus.clearEvents<ImageEvent>()
        internalImageServiceApi.clearCallCounts()

        val originalUpdate = transactor.callPrimaryReadOnly { session ->
            val p = wireAdapter.toWire(ProductQueries.findByToken(session, dupeProductToken))
            BrandProductUpdate(
                token = p.token,
                name = p.name,
                brandToken = p.brandToken,
                images = p.images,
                options = listOf(),
            )
        }

        val resolved = remoteProductManagerImageManipulatorActor.resolveImages(originalUpdate, ownerUserToken)

        val resolvedTokens = resolved.images.mapNotNull { it.token }
        assertThat(resolvedTokens).doesNotHaveDuplicates()
        assertThat(resolvedTokens).hasSize(originalUpdate.images.size)
    }

    private fun createExistingImage(url: String, tags: List<String> = listOf()): Image {
        val imageToken = tokenGenerator.generateToken<IMAGE>(TokenType.IMAGE)
        internalImageServiceApi.images[imageToken] = InternalImage(
            token = imageToken.id,
            version = 0,
            url = url,
            tags = tags,
        )

        val image = internalImageServiceApi.updateImages(
            UpdateImagesRequest(
                imageUpdates = listOf(
                    UpdateImagesRequest.ImageUpdate(
                        token = imageToken.id,
                        sequence = 0,
                        tags = tags,
                    ),
                ),
            ),
        ).safeExecute().success!!
            .images.single().toImage()

        eventBus.clearEvents<ImageEvent>()
        internalImageServiceApi.clearCallCounts()

        return image
    }

    private fun getImage(token: String): Image {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(ImageQueries.findByToken(session, token.toValidatedToken<IMAGE>()))
        }
    }

    private fun getBrandProductUpdate(): BrandProductUpdate {
        return transactor.callPrimaryReadOnly { session ->
            val product = wireAdapter.toWire(ProductQueries.findByToken(session, productToken))
            BrandProductUpdate(
                token = product.token,
                name = product.name,
                brandToken = product.brandToken,
                images = product.images,
                variationMap = product.variationMap,
                options = product.options.map { option ->
                    BrandProductOptionUpdate(
                        token = option.token,
                        images = option.images,
                    )
                },
            )
        }
    }
}
