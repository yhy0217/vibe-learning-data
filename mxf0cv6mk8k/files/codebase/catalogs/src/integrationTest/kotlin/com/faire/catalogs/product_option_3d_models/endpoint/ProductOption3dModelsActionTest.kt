package com.faire.catalogs.product_option_3d_models.endpoint

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.api.isSessionException
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.product_option_3d_models.jobs.GenerateProductOption3dModelJob
import com.faire.catalogs.product_option_3d_models.persistence.entities.DbProductOption3dModel
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelSource
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelState
import com.faire.catalogs.product_option_3d_models.persistence.queries.ProductOption3dModelQueries
import com.faire.catalogs.product_option_3d_models.service.GenerateProductOption3dModelRequestValidator
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbCdnStore.Companion.s3Key
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.GLB_CONTENT_TYPE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.GLB_TOO_LARGE_MESSAGE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.INVALID_CONTENT_TYPE_MESSAGE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator.INVALID_GLB_MESSAGE
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dModelProtoAdapter
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dModelsSecretConfigKey
import com.faire.catalogs.products.settings.Product3dModelsSettings.ENABLE_PRODUCT_3D_MODELS_260914
import com.faire.catalogs.products.settings.Product3dModelsSettings.MAX_PRODUCT_3D_MODEL_GLB_BYTES
import com.faire.catalogs.products.settings.Product3dModelsSettings.PRODUCT_OPTION_3D_MODEL_GENERATION_TIMEOUT_MS
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.cdn.CdnBackendBucket
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.ImagesCdnHostProvider
import com.faire.jobqueue.TestJobPublisher
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.proto.catalogs.DeleteProductOption3dModelResponse
import com.faire.proto.catalogs.GenerateProductOption3dModelRequest
import com.faire.proto.catalogs.GenerateProductOption3dModelResponse
import com.faire.proto.catalogs.GetPublishedProductOption3dModelResponse
import com.faire.proto.catalogs.ListProductOption3dModelsResponse
import com.faire.proto.catalogs.ProductOption3dModel
import com.faire.proto.catalogs.UploadProductOption3dModelResponse
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.Headers
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SEEDED_GLB_CDN_URL = "https://cdn.faire.com/product-3d/po3d_seeded.glb"
private const val SEEDED_GLB_S3_KEY = "product-3d/po3d_seeded.glb"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dModelsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var cdnBackendBucket: CdnBackendBucket

    @Inject
    private lateinit var dbProductOption3dModelFactory: DbProductOption3dModel.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var okHttpClientConfiguration: FakeOkHttpClientConfiguration

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var imagesCdnHostProvider: ImagesCdnHostProvider

    @Inject
    private lateinit var protoAdapter: ProductOption3dModelProtoAdapter

    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setUp() {
        brandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        retailerUser = retailerUserTesterFactory.signUp()
        adminUser = adminUserTesterFactory.create(
            capabilities = setOf(
                CapabilityEnum.DEFAULT_EMPLOYEE,
                CapabilityEnum.READ_CATALOG_PRODUCTS,
                CapabilityEnum.MANAGE_CATALOG_PRODUCTS,
            ),
        )
    }

    @Test
    fun `brand list returns an empty response when the product has no models`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())

        assertThat(listProductOption3dModels(product.token!!).productOption3dModels).isEmpty()
    }

    @Test
    fun `brand list returns every model on the product`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val firstModelToken = createProductOption3dModel(product.token!!.toToken())
        val secondModelToken = createProductOption3dModel(product.token!!.toToken())

        val response = listProductOption3dModels(product.token!!)

        assertThat(response.productOption3dModels.map { it.token })
            .containsExactlyInAnyOrder(firstModelToken.id, secondModelToken.id)
    }

    @Test
    fun `brand list maps a model onto the proto`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val modelToken = createProductOption3dModel(
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
        )

        val model = listProductOption3dModels(product.token!!).productOption3dModels.single()

        with(model) {
            assertThat(token).isEqualTo(modelToken.id)
            assertThat(brandToken).isEqualTo(brandUser.getBrandToken().id)
            assertThat(this.productToken).isEqualTo(product.token)
            assertThat(this.productOptionToken).isEqualTo(productOptionToken.id)
            assertThat(state).isEqualTo(ProductOption3dModel.State.PUBLISHED)
            assertThat(glbCdnUrl).isEqualTo(expectedGlbCdnUrl(SEEDED_GLB_S3_KEY))
            assertThat(source).isEqualTo(ProductOption3dModel.Source.BRAND_UPLOADED)
            assertThat(firstPublishedAt).isNotNull()
            assertThat(createdAt).isNotNull()
            assertThat(updatedAt).isNotNull()
        }
    }

    @Test
    fun `brand list maps a generated model onto the proto`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        createProductOption3dModel(
            productToken = product.token!!.toToken(),
            source = ProductOption3dModelSource.GENERATED_FROM_IMAGES,
        )

        val model = listProductOption3dModels(product.token!!).productOption3dModels.single()

        assertThat(model.source).isEqualTo(ProductOption3dModel.Source.GENERATED_FROM_IMAGES)
    }

    @Test
    fun `brand list excludes soft-deleted models`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(product.token!!.toToken())
        val deletedModelToken = createProductOption3dModel(product.token!!.toToken())
        transactor.callPrimary { session ->
            session.load(DbProductOption3dModel::class, deletedModelToken).softDelete(session)
        }

        val response = listProductOption3dModels(product.token!!)

        assertThat(response.productOption3dModels.map { it.token }).containsExactly(modelToken.id)
    }

    @Test
    fun `brand list excludes models on another product`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val otherProduct = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(product.token!!.toToken())
        createProductOption3dModel(otherProduct.token!!.toToken())

        val response = listProductOption3dModels(product.token!!)

        assertThat(response.productOption3dModels.map { it.token }).containsExactly(modelToken.id)
    }

    @Test
    fun `brand list returns an empty response when the setting is off`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        createProductOption3dModel(product.token!!.toToken())
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_3D_MODELS_260914, false)

        assertThat(listProductOption3dModels(product.token!!).productOption3dModels).isEmpty()
    }

    @Test
    fun `brand list rejects a product owned by another brand`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        createProductOption3dModel(product.token!!.toToken())
        val otherBrandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())

        assertThatThrownBy {
            otherBrandUser.action<ListProductOption3dModelsAction>()
                .listProductOption3dModels(product.token!!)
        }.isSessionException()
    }

    @Test
    fun `retailer published get returns empty when there is no model`() {
        val response = getPublishedProductOption3dModel(Token.generate<PRODUCT_OPTION>().id)

        assertThat(response.productOption3dModel).isNull()
    }

    @Test
    fun `retailer published get returns the published model with the CDN URL`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val modelToken = createProductOption3dModel(
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
        )

        val productOption3dModel = getPublishedProductOption3dModel(productOptionToken.id).productOption3dModel!!

        with(productOption3dModel) {
            assertThat(token).isEqualTo(modelToken.id)
            assertThat(brandToken).isEqualTo(brandUser.getBrandToken().id)
            assertThat(this.productToken).isEqualTo(product.token)
            assertThat(this.productOptionToken).isEqualTo(productOptionToken.id)
            assertThat(state).isEqualTo(ProductOption3dModel.State.PUBLISHED)
            assertThat(glbCdnUrl).isEqualTo(expectedGlbCdnUrl(SEEDED_GLB_S3_KEY))
            assertThat(source).isEqualTo(ProductOption3dModel.Source.BRAND_UPLOADED)
            assertThat(createdAt).isNotNull()
            assertThat(updatedAt).isNotNull()
        }
    }

    @Test
    fun `retailer published get returns empty for a soft-deleted published model`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val modelToken = createProductOption3dModel(
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
        )
        transactor.callPrimary { session ->
            session.load(DbProductOption3dModel::class, modelToken).softDelete(session)
        }

        val response = getPublishedProductOption3dModel(productOptionToken.id)

        assertThat(response.productOption3dModel).isNull()
    }

    @Test
    fun `retailer published get returns empty for a different option token`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        createProductOption3dModel(product.token!!.toToken())

        val response = getPublishedProductOption3dModel(Token.generate<PRODUCT_OPTION>().id)

        assertThat(response.productOption3dModel).isNull()
    }

    @Test
    fun `retailer published get returns empty when the setting is off`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        createProductOption3dModel(
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
        )
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_3D_MODELS_260914, false)

        val response = getPublishedProductOption3dModel(productOptionToken.id)

        assertThat(response.productOption3dModel).isNull()
    }

    @Test
    fun `brand upload puts the GLB on the CDN and returns a published model`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = product.getDefaultOption().token!!
        val glbBytes = validGlbBytes()

        val response = upload(productOptionToken, glbBytes)

        val model = response.productOption3dModel!!
        with(model) {
            assertThat(token).startsWith("po3d_")
            assertThat(brandToken).isEqualTo(brandUser.getBrandToken().id)
            assertThat(this.productToken).isEqualTo(product.token)
            assertThat(this.productOptionToken).isEqualTo(productOptionToken)
            assertThat(state).isEqualTo(ProductOption3dModel.State.PUBLISHED)
            assertThat(source).isEqualTo(ProductOption3dModel.Source.BRAND_UPLOADED)
            assertThat(glbCdnUrl).isEqualTo(expectedGlbCdnUrl(s3Key(token!!.toToken<PRODUCT_OPTION_3D_MODEL>())))
            assertThat(firstPublishedAt).isNotNull()
            assertThat(createdAt).isEqualTo(firstPublishedAt)
            assertThat(updatedAt).isNotNull()
        }

        val storedBytes = cdnBackendBucket.getImage(
            s3Key(model.token!!.toToken<PRODUCT_OPTION_3D_MODEL>()),
        ) { it.readBytes() }
        assertThat(storedBytes).isEqualTo(glbBytes)
    }

    @Test
    fun `brand upload replaces an existing model for the option`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = product.getDefaultOption().token!!
        val existingToken = upload(productOptionToken).productOption3dModel!!.token!!

        val replacement = upload(productOptionToken).productOption3dModel!!

        with(replacement) {
            assertThat(token).isNotEqualTo(existingToken)
            assertThat(state).isEqualTo(ProductOption3dModel.State.PUBLISHED)
            assertThat(this.productOptionToken).isEqualTo(productOptionToken)
            assertThat(source).isEqualTo(ProductOption3dModel.Source.BRAND_UPLOADED)
        }
        assertThat(isModelDeleted(existingToken)).isTrue()
        assertThat(listProductOption3dModels(product.token!!).productOption3dModels.map { it.token })
            .containsExactly(replacement.token)
    }

    @Test
    fun `brand upload returns not found for another brand option`() {
        val otherBrandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val otherOptionToken = productBuilderProvider.get()
            .build(otherBrandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        assertThatThrownBy { upload(otherOptionToken, ByteArray(12)) }.isNotFound()
    }

    @Test
    fun `brand upload returns not found for an unknown option`() {
        assertThatThrownBy { upload(Token.generate<PRODUCT_OPTION>().id, ByteArray(12)) }.isNotFound()
    }

    @Test
    fun `brand upload returns not found for a soft-deleted option`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, productOptionToken.toToken<PRODUCT_OPTION>())
            dbOption.states.delete()
            session.update(dbOption)
        }

        assertThatThrownBy { upload(productOptionToken, ByteArray(12)) }.isNotFound()
    }

    @Test
    fun `brand upload with an invalid glb does not replace an existing model`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = product.getDefaultOption().token!!
        val existingToken = upload(productOptionToken).productOption3dModel!!.token!!

        assertThatThrownBy {
            upload(productOptionToken, ByteArray(12))
        }.isBadRequest(INVALID_GLB_MESSAGE)

        assertThat(isModelDeleted(existingToken)).isFalse()
        assertThat(listProductOption3dModels(product.token!!).productOption3dModels.single().token)
            .isEqualTo(existingToken)
    }

    @Test
    fun `brand upload returns bad request for an invalid GLB`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        assertThatThrownBy {
            upload(productOptionToken, ByteArray(12))
        }.isBadRequest(INVALID_GLB_MESSAGE)
    }

    @Test
    fun `brand upload returns bad request for an invalid content type`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        assertThatThrownBy {
            upload(productOptionToken, contentType = "application/json")
        }.isBadRequest(INVALID_CONTENT_TYPE_MESSAGE)
    }

    @Test
    fun `brand upload rejects a GLB larger than the configured max size`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!
        settingsMutator.writeSingleValue(MAX_PRODUCT_3D_MODEL_GLB_BYTES, 4)

        assertThatThrownBy { upload(productOptionToken) }.isBadRequest(GLB_TOO_LARGE_MESSAGE)
    }

    @Test
    fun `brand upload returns not found when the setting is off`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_3D_MODELS_260914, false)

        assertThatThrownBy { upload(productOptionToken) }.isNotFound()
    }

    @Test
    fun `retailer upload is forbidden`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        assertThatThrownBy {
            retailerUser.action<UploadProductOption3dModelAction>().uploadProductOption3dModel(
                productOptionToken,
                Buffer().write(validGlbBytes()),
                Headers.headersOf("Content-Type", GLB_CONTENT_TYPE),
            )
        }.isForbidden()
    }

    @Test
    fun `brand generate starts tripo and publishes the glb after the job succeeds`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = product.getDefaultOption().token!!
        val glbBytes = validGlbBytes()
        stubTripoCreateSuccess()
        stubTripoTaskSuccess()
        stubTripoGlbDownload(glbBytes)

        val response = generate(productOptionToken)

        val generating = response.productOption3dModel!!
        with(generating) {
            assertThat(token).startsWith("po3d_")
            assertThat(brandToken).isEqualTo(brandUser.getBrandToken().id)
            assertThat(this.productToken).isEqualTo(product.token)
            assertThat(this.productOptionToken).isEqualTo(productOptionToken)
            assertThat(state).isEqualTo(ProductOption3dModel.State.GENERATING)
            assertThat(source).isEqualTo(ProductOption3dModel.Source.GENERATED_FROM_IMAGES)
            assertThat(glbCdnUrl).isNull()
            assertThat(firstPublishedAt).isNull()
        }

        val createRequest = okHttpClientConfiguration.requests.single { request ->
            request.url.toString().contains("multiview-to-model")
        }
        assertThat(createRequest.header("Authorization"))
            .isEqualTo("Bearer ${ProductOption3dModelsSecretConfigKey.TRIPO_API_KEY.getTestValue()}")
        val requestBody = Buffer()
        createRequest.body!!.writeTo(requestBody)
        assertThat(requestBody.readUtf8()).contains(FRONT_IMAGE_URL).contains(BACK_IMAGE_URL)

        jobPublisher.processJobsOfType<GenerateProductOption3dModelJob>()

        val published = loadModel(generating.token!!)
        with(published) {
            assertThat(state).isEqualTo(ProductOption3dModel.State.PUBLISHED)
            assertThat(source).isEqualTo(ProductOption3dModel.Source.GENERATED_FROM_IMAGES)
            assertThat(glbCdnUrl).isEqualTo(expectedGlbCdnUrl(s3Key(token!!.toToken<PRODUCT_OPTION_3D_MODEL>())))
            assertThat(firstPublishedAt).isNotNull()
        }

        val storedBytes = cdnBackendBucket.getImage(
            s3Key(published.token!!.toToken<PRODUCT_OPTION_3D_MODEL>()),
        ) { it.readBytes() }
        assertThat(storedBytes).isEqualTo(glbBytes)
    }

    @Test
    fun `brand generate leaves the model generating while tripo is in progress`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!
        stubTripoCreateSuccess()
        stubTripoTaskInProgress()

        val generating = generate(productOptionToken).productOption3dModel!!
        jobPublisher.processJobsOfType<GenerateProductOption3dModelJob>()

        val model = loadModel(generating.token!!)
        assertThat(model.state).isEqualTo(ProductOption3dModel.State.GENERATING)
        assertThat(model.glbCdnUrl).isNull()
    }

    @Test
    fun `brand generate marks error when tripo create fails`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!
        stubTripoCreateFailure()

        val model = generate(productOptionToken).productOption3dModel!!

        with(model) {
            assertThat(state).isEqualTo(ProductOption3dModel.State.ERROR)
            assertThat(source).isEqualTo(ProductOption3dModel.Source.GENERATED_FROM_IMAGES)
            assertThat(glbCdnUrl).isNull()
        }
        assertThat(jobPublisher.publishedJobsCount(GenerateProductOption3dModelJob::class.java)).isEqualTo(0)
    }

    @Test
    fun `brand generate keeps the existing model when tripo create fails`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = product.getDefaultOption().token!!
        val existing = upload(productOptionToken).productOption3dModel!!
        stubTripoCreateFailure()

        val model = generate(productOptionToken).productOption3dModel!!

        with(model) {
            assertThat(token).isEqualTo(existing.token)
            assertThat(state).isEqualTo(ProductOption3dModel.State.PUBLISHED)
            assertThat(glbCdnUrl).isEqualTo(existing.glbCdnUrl)
        }
        assertThat(isModelDeleted(existing.token!!)).isFalse()
        assertThat(listProductOption3dModels(product.token!!).productOption3dModels.single().token)
            .isEqualTo(existing.token)
        assertThat(jobPublisher.publishedJobsCount(GenerateProductOption3dModelJob::class.java)).isEqualTo(0)
    }

    @Test
    fun `brand generate job marks error when tripo reports failure`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!
        stubTripoCreateSuccess()
        stubTripoTaskFailure()

        val generating = generate(productOptionToken).productOption3dModel!!
        jobPublisher.processJobsOfType<GenerateProductOption3dModelJob>()

        val model = loadModel(generating.token!!)
        assertThat(model.state).isEqualTo(ProductOption3dModel.State.ERROR)
        assertThat(model.glbCdnUrl).isNull()
    }

    @Test
    fun `brand generate job marks error when generation times out`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!
        settingsMutator.writeSingleValue(PRODUCT_OPTION_3D_MODEL_GENERATION_TIMEOUT_MS, 300_000L)
        stubTripoCreateSuccess()
        stubTripoTaskInProgress()

        val generating = generate(productOptionToken).productOption3dModel!!
        clock.advance(180_000L)
        jobPublisher.processJobsOfType<GenerateProductOption3dModelJob>()

        assertThat(loadModel(generating.token!!).state).isEqualTo(ProductOption3dModel.State.GENERATING)

        clock.advance(120_000L)
        jobPublisher.processJobsOfType<GenerateProductOption3dModelJob>()

        val model = loadModel(generating.token!!)
        assertThat(model.state).isEqualTo(ProductOption3dModel.State.ERROR)
    }

    @Test
    fun `brand generate job marks error when tripo returns an invalid glb`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!
        stubTripoCreateSuccess()
        stubTripoTaskSuccess()
        stubTripoGlbDownload("not-a-glb".toByteArray())

        val generating = generate(productOptionToken).productOption3dModel!!
        jobPublisher.processJobsOfType<GenerateProductOption3dModelJob>()

        val model = loadModel(generating.token!!)
        assertThat(model.state).isEqualTo(ProductOption3dModel.State.ERROR)
        assertThat(model.glbCdnUrl).isNull()
    }

    @Test
    fun `brand generate replaces an existing model for the option`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = product.getDefaultOption().token!!
        stubTripoCreateSuccess()
        val existingToken = generate(productOptionToken).productOption3dModel!!.token!!

        val replacement = generate(productOptionToken).productOption3dModel!!

        with(replacement) {
            assertThat(token).isNotEqualTo(existingToken)
            assertThat(state).isEqualTo(ProductOption3dModel.State.GENERATING)
            assertThat(source).isEqualTo(ProductOption3dModel.Source.GENERATED_FROM_IMAGES)
        }
        assertThat(isModelDeleted(existingToken)).isTrue()
        assertThat(listProductOption3dModels(product.token!!).productOption3dModels.map { it.token })
            .containsExactly(replacement.token)
    }

    @Test
    fun `brand generate returns not found for another brand option`() {
        val otherBrandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val otherOptionToken = productBuilderProvider.get()
            .build(otherBrandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        assertThatThrownBy { generate(otherOptionToken) }.isNotFound()
    }

    @Test
    fun `brand generate returns not found when the setting is off`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_3D_MODELS_260914, false)

        assertThatThrownBy { generate(productOptionToken) }.isNotFound()
    }

    @Test
    fun `brand generate returns bad request when only one view is provided`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        assertThatThrownBy {
            generate(productOptionToken, backImageUrl = null)
        }.isBadRequest(GenerateProductOption3dModelRequestValidator.AT_LEAST_TWO_VIEWS_REQUIRED)
    }

    @Test
    fun `brand generate returns bad request for http image urls`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        assertThatThrownBy {
            generate(productOptionToken, frontImageUrl = "http://cdn.faire.com/front.jpg")
        }.isBadRequest(GenerateProductOption3dModelRequestValidator.HTTPS_IMAGE_URLS_REQUIRED)
    }

    @Test
    fun `retailer generate is forbidden`() {
        val productOptionToken = productBuilderProvider.get()
            .build(brandUser.getBrandToken())
            .getDefaultOption()
            .token!!

        assertThatThrownBy {
            retailerUser.action<GenerateProductOption3dModelAction>().generateProductOption3dModel(
                productOptionToken,
                GenerateProductOption3dModelRequest(
                    frontImageUrl = FRONT_IMAGE_URL,
                    backImageUrl = BACK_IMAGE_URL,
                ),
            )
        }.isForbidden()
    }

    @Test
    fun `brand delete soft-deletes the model and hides it from the list`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(product.token!!.toToken())

        val response = delete(modelToken)

        assertThat(response.token).isEqualTo(modelToken.id)
        assertThat(isDeleted(modelToken)).isTrue()
        assertThat(listProductOption3dModels(product.token!!).productOption3dModels).isEmpty()
    }

    @Test
    fun `brand delete leaves the other models on the product intact`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val deletedModelToken = createProductOption3dModel(product.token!!.toToken())
        val remainingModelToken = createProductOption3dModel(product.token!!.toToken())

        delete(deletedModelToken)

        assertThat(isDeleted(remainingModelToken)).isFalse()
        assertThat(listProductOption3dModels(product.token!!).productOption3dModels.map { it.token })
            .containsExactlyInAnyOrder(remainingModelToken.id)
    }

    @Test
    fun `brand delete soft-deletes a model that is still generating`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(
            productToken = product.token!!.toToken(),
            state = ProductOption3dModelState.GENERATING,
        )

        delete(modelToken)

        assertThat(isDeleted(modelToken)).isTrue()
        assertThat(listProductOption3dModels(product.token!!).productOption3dModels).isEmpty()
    }

    @Test
    fun `brand delete returns not found for an unknown model`() {
        assertThatThrownBy { delete(Token.generate()) }.isNotFound()
    }

    @Test
    fun `brand delete returns not found for another brand model`() {
        val otherBrandUser = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())
        val otherProduct = productBuilderProvider.get().build(otherBrandUser.getBrandToken())
        val otherModelToken = createProductOption3dModel(
            productToken = otherProduct.token!!.toToken(),
            brandToken = otherBrandUser.getBrandToken(),
        )

        assertThatThrownBy { delete(otherModelToken) }.isNotFound()

        assertThat(isDeleted(otherModelToken)).isFalse()
    }

    @Test
    fun `brand delete returns not found for an already-deleted model`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(product.token!!.toToken())
        delete(modelToken)

        assertThatThrownBy { delete(modelToken) }.isNotFound()
    }

    @Test
    fun `brand delete returns not found when the setting is off`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(product.token!!.toToken())
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_3D_MODELS_260914, false)

        assertThatThrownBy { delete(modelToken) }.isNotFound()

        assertThat(isDeleted(modelToken)).isFalse()
    }

    @Test
    fun `retailer delete is forbidden`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(product.token!!.toToken())

        assertThatThrownBy {
            retailerUser.action<DeleteProductOption3dModelAction>().deleteProductOption3dModel(modelToken.id)
        }.isForbidden()

        assertThat(isDeleted(modelToken)).isFalse()
    }

    @Test
    fun `admin list returns models without impersonating`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(product.token!!.toToken())

        val response = adminUser.action<ListProductOption3dModelsAction>().listProductOption3dModels(product.token!!)

        assertThat(response.productOption3dModels.map { it.token }).containsExactly(modelToken.id)
    }

    @Test
    fun `admin published get returns the published model without impersonating`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val modelToken = createProductOption3dModel(
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
        )

        val productOption3dModel = adminUser.action<GetPublishedProductOption3dModelAction>()
            .getPublishedProductOption3dModel(productOptionToken.id)
            .productOption3dModel!!

        with(productOption3dModel) {
            assertThat(token).isEqualTo(modelToken.id)
            assertThat(state).isEqualTo(ProductOption3dModel.State.PUBLISHED)
        }
    }

    @Test
    fun `admin impersonating a brand can get the published model`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val modelToken = createProductOption3dModel(
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
        )
        val impersonatedBrandUser = adminUser.impersonate(brandUser.brand)

        val productOption3dModel = impersonatedBrandUser.action<GetPublishedProductOption3dModelAction>()
            .getPublishedProductOption3dModel(productOptionToken.id)
            .productOption3dModel!!

        assertThat(productOption3dModel.token).isEqualTo(modelToken.id)
    }

    @Test
    fun `admin upload publishes a model without impersonating`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = product.getDefaultOption().token!!

        val model = adminUser.action<UploadProductOption3dModelAction>().uploadProductOption3dModel(
            productOptionToken,
            Buffer().write(validGlbBytes()),
            Headers.headersOf("Content-Type", GLB_CONTENT_TYPE),
        ).productOption3dModel!!

        with(model) {
            assertThat(brandToken).isEqualTo(brandUser.getBrandToken().id)
            assertThat(this.productToken).isEqualTo(product.token)
            assertThat(this.productOptionToken).isEqualTo(productOptionToken)
            assertThat(state).isEqualTo(ProductOption3dModel.State.PUBLISHED)
        }
    }

    @Test
    fun `admin generate starts generation without impersonating`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val productOptionToken = product.getDefaultOption().token!!
        stubTripoCreateSuccess()

        val model = adminUser.action<GenerateProductOption3dModelAction>().generateProductOption3dModel(
            productOptionToken,
            GenerateProductOption3dModelRequest(
                frontImageUrl = FRONT_IMAGE_URL,
                backImageUrl = BACK_IMAGE_URL,
            ),
        ).productOption3dModel!!

        with(model) {
            assertThat(brandToken).isEqualTo(brandUser.getBrandToken().id)
            assertThat(this.productOptionToken).isEqualTo(productOptionToken)
            assertThat(state).isEqualTo(ProductOption3dModel.State.GENERATING)
            assertThat(source).isEqualTo(ProductOption3dModel.Source.GENERATED_FROM_IMAGES)
        }
    }

    @Test
    fun `admin delete soft-deletes the model without impersonating`() {
        val product = productBuilderProvider.get().build(brandUser.getBrandToken())
        val modelToken = createProductOption3dModel(product.token!!.toToken())

        val response = adminUser.action<DeleteProductOption3dModelAction>().deleteProductOption3dModel(modelToken.id)

        assertThat(response.token).isEqualTo(modelToken.id)
        assertThat(isDeleted(modelToken)).isTrue()
    }

    private fun listProductOption3dModels(productToken: String): ListProductOption3dModelsResponse =
        brandUser.action<ListProductOption3dModelsAction>().listProductOption3dModels(productToken)

    private fun getPublishedProductOption3dModel(productOptionToken: String): GetPublishedProductOption3dModelResponse =
        retailerUser.action<GetPublishedProductOption3dModelAction>()
            .getPublishedProductOption3dModel(productOptionToken)

    private fun createProductOption3dModel(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        source: ProductOption3dModelSource = ProductOption3dModelSource.BRAND_UPLOADED,
        brandToken: Token<BRAND> = brandUser.getBrandToken(),
        state: ProductOption3dModelState = ProductOption3dModelState.PUBLISHED,
    ): Token<PRODUCT_OPTION_3D_MODEL> {
        return transactor.callPrimary { session ->
            dbProductOption3dModelFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                source = source,
                glbS3Key = SEEDED_GLB_S3_KEY,
                glbCdnUrl = SEEDED_GLB_CDN_URL,
                state = state,
            ).token
        }
    }

    private fun upload(
        productOptionToken: String,
        glbBytes: ByteArray = validGlbBytes(),
        contentType: String = GLB_CONTENT_TYPE,
    ): UploadProductOption3dModelResponse {
        return brandUser.action<UploadProductOption3dModelAction>().uploadProductOption3dModel(
            productOptionToken,
            Buffer().write(glbBytes),
            Headers.headersOf("Content-Type", contentType),
        )
    }

    private fun generate(
        productOptionToken: String,
        frontImageUrl: String = FRONT_IMAGE_URL,
        backImageUrl: String? = BACK_IMAGE_URL,
    ): GenerateProductOption3dModelResponse {
        return brandUser.action<GenerateProductOption3dModelAction>().generateProductOption3dModel(
            productOptionToken,
            GenerateProductOption3dModelRequest(
                frontImageUrl = frontImageUrl,
                backImageUrl = backImageUrl,
            ),
        )
    }

    private fun delete(modelToken: Token<PRODUCT_OPTION_3D_MODEL>): DeleteProductOption3dModelResponse =
        brandUser.action<DeleteProductOption3dModelAction>().deleteProductOption3dModel(modelToken.id)

    private fun isDeleted(modelToken: Token<PRODUCT_OPTION_3D_MODEL>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            ProductOption3dModelQueries.findByToken(session, modelToken).isDeleted
        }
    }

    private fun loadModel(token: String): ProductOption3dModel {
        return transactor.callPrimaryReadOnly { session ->
            protoAdapter.toProto(
                session,
                ProductOption3dModelQueries.findByToken(session, token.toToken()),
            )
        }
    }

    private fun expectedGlbCdnUrl(s3Key: String): String {
        return imagesCdnHostProvider.cdnHost.newBuilder()
            .addPathSegments(s3Key)
            .build()
            .toString()
    }

    private fun isModelDeleted(token: String): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            session.load(DbProductOption3dModel::class, token.toToken<PRODUCT_OPTION_3D_MODEL>()).isDeleted
        }
    }

    private fun stubTripoCreateSuccess() {
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = "multiview-to-model",
            responseBody = """{"code":0,"data":{"task_id":"$TRIPO_TASK_ID"}}""",
            code = 200,
            mediaType = "application/json",
            method = "POST",
        )
    }

    private fun stubTripoCreateFailure() {
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = "multiview-to-model",
            responseBody = """{"code":1004}""",
            code = 500,
            mediaType = "application/json",
            method = "POST",
        )
    }

    private fun stubTripoTaskSuccess() {
        stubTripoTask("""{"code":0,"data":{"status":"success","output":{"model_url":"$TRIPO_MODEL_URL"}}}""")
    }

    private fun stubTripoTaskInProgress() {
        stubTripoTask("""{"code":0,"data":{"status":"running"}}""")
    }

    private fun stubTripoTaskFailure() {
        stubTripoTask("""{"code":0,"data":{"status":"failed"}}""")
    }

    private fun stubTripoTask(responseBody: String) {
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = "/v3/tasks/",
            responseBody = responseBody,
            code = 200,
            mediaType = "application/json",
            method = "GET",
        )
    }

    private fun stubTripoGlbDownload(glbBytes: ByteArray) {
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = TRIPO_MODEL_URL,
            responseBody = String(glbBytes, Charsets.ISO_8859_1),
            code = 200,
            mediaType = GLB_CONTENT_TYPE,
            method = "GET",
        )
    }
}

private const val FRONT_IMAGE_URL = "https://cdn.faire.com/front.jpg"
private const val BACK_IMAGE_URL = "https://cdn.faire.com/back.jpg"
private const val TRIPO_TASK_ID = "task_test_123"
private const val TRIPO_MODEL_URL = "https://cdn.tripo3d.ai/output/model.glb"

private fun validGlbBytes(): ByteArray {
    val glbBytes = ByteArray(12)
    glbBytes[0] = 0x67
    glbBytes[1] = 0x6C
    glbBytes[2] = 0x54
    glbBytes[3] = 0x46
    return glbBytes
}
