package com.faire.catalogs.product_option_3d_models.persistence.entities

import com.faire.api.hasCauseInstanceOf
import com.faire.api.isPersistenceException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"
private const val GLB_S3_KEY = "product-3d/p3d_test.glb"
private const val GLB_CDN_URL = "https://cdn.faire.com/product-3d/p3d_test.glb"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_EDITOR)
internal class DbProductOption3dModelTest {
    @MiskTestModule
    private val module = dbProductOption3dModelTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbProductOption3dModel.Factory

    @Test
    fun `persists and loads a 3d model by token`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val modelToken = transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                glbS3Key = GLB_S3_KEY,
                glbCdnUrl = GLB_CDN_URL,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductOption3dModel = session.load(DbProductOption3dModel::class, modelToken)
            with(dbProductOption3dModel) {
                assertThat(token).isEqualTo(modelToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.productOptionToken).isEqualTo(productOptionToken)
                assertThat(state).isEqualTo(ProductOption3dModelState.PUBLISHED)
                assertThat(source).isEqualTo(ProductOption3dModelSource.BRAND_UPLOADED)
                assertThat(glbS3Key).isEqualTo(GLB_S3_KEY)
                assertThat(glbCdnUrl).isEqualTo(GLB_CDN_URL)
                assertThat(isDeleted).isFalse()
            }
        }
    }

    @Test
    fun `persists generated_from_images source`() {
        val modelToken = transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                source = ProductOption3dModelSource.GENERATED_FROM_IMAGES,
                glbS3Key = GLB_S3_KEY,
                glbCdnUrl = GLB_CDN_URL,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductOption3dModel = session.load(DbProductOption3dModel::class, modelToken)
            assertThat(dbProductOption3dModel.source).isEqualTo(ProductOption3dModelSource.GENERATED_FROM_IMAGES)
        }
    }

    @Test
    fun `duplicate non-deleted product option token violates unique constraint`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = productOptionToken,
                glbS3Key = GLB_S3_KEY,
                glbCdnUrl = GLB_CDN_URL,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    brandToken = Token.generate(),
                    productToken = Token.generate(),
                    productOptionToken = productOptionToken,
                    glbS3Key = GLB_S3_KEY,
                    glbCdnUrl = GLB_CDN_URL,
                )
            }
        }.isPersistenceException().hasCauseInstanceOf<ConstraintViolationException>()
    }

    @Test
    fun `persists a generating model without glb urls`() {
        val modelToken = transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                state = ProductOption3dModelState.GENERATING,
                source = ProductOption3dModelSource.GENERATED_FROM_IMAGES,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductOption3dModel = session.load(DbProductOption3dModel::class, modelToken)
            with(dbProductOption3dModel) {
                assertThat(state).isEqualTo(ProductOption3dModelState.GENERATING)
                assertThat(source).isEqualTo(ProductOption3dModelSource.GENERATED_FROM_IMAGES)
                assertThat(glbS3Key).isNull()
                assertThat(glbCdnUrl).isNull()
            }
        }
    }

    @Test
    fun `markPublished writes glb urls and published state`() {
        val modelToken = transactor.callPrimary { session ->
            val dbProductOption3dModel = factory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                state = ProductOption3dModelState.GENERATING,
                source = ProductOption3dModelSource.GENERATED_FROM_IMAGES,
            )
            dbProductOption3dModel.markPublished(
                session = session,
                glbS3Key = GLB_S3_KEY,
                glbCdnUrl = GLB_CDN_URL,
            )
            dbProductOption3dModel.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductOption3dModel = session.load(DbProductOption3dModel::class, modelToken)
            with(dbProductOption3dModel) {
                assertThat(state).isEqualTo(ProductOption3dModelState.PUBLISHED)
                assertThat(glbS3Key).isEqualTo(GLB_S3_KEY)
                assertThat(glbCdnUrl).isEqualTo(GLB_CDN_URL)
            }
        }
    }

    @Test
    fun `markError sets error state`() {
        val modelToken = transactor.callPrimary { session ->
            val dbProductOption3dModel = factory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = Token.generate(),
                state = ProductOption3dModelState.GENERATING,
                source = ProductOption3dModelSource.GENERATED_FROM_IMAGES,
            )
            dbProductOption3dModel.markError(session)
            dbProductOption3dModel.token
        }

        transactor.callPrimaryReadOnly { session ->
            val dbProductOption3dModel = session.load(DbProductOption3dModel::class, modelToken)
            assertThat(dbProductOption3dModel.state).isEqualTo(ProductOption3dModelState.ERROR)
        }
    }

    @Test
    fun `deleted model does not block a new row for the same product option`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val deletedModelToken = transactor.callPrimary { session ->
            val dbProductOption3dModel = factory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = productOptionToken,
                glbS3Key = GLB_S3_KEY,
                glbCdnUrl = GLB_CDN_URL,
            )
            dbProductOption3dModel.softDelete(session)
            dbProductOption3dModel.token
        }

        val newModelToken = transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = productOptionToken,
                glbS3Key = GLB_S3_KEY,
                glbCdnUrl = GLB_CDN_URL,
            ).token
        }

        assertThat(newModelToken).isNotEqualTo(deletedModelToken)

        transactor.callPrimaryReadOnly { session ->
            val dbDeletedProductOption3dModel = session.load(DbProductOption3dModel::class, deletedModelToken)
            with(dbDeletedProductOption3dModel) {
                assertThat(token).isEqualTo(deletedModelToken)
                assertThat(this.productOptionToken).isEqualTo(productOptionToken)
                assertThat(isDeleted).isTrue()
            }

            val dbProductOption3dModel = session.load(DbProductOption3dModel::class, newModelToken)
            with(dbProductOption3dModel) {
                assertThat(token).isEqualTo(newModelToken)
                assertThat(this.productOptionToken).isEqualTo(productOptionToken)
                assertThat(isDeleted).isFalse()
            }
        }
    }
}

private fun dbProductOption3dModelTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = WebConfig(port = 0),
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsProductOption3dModelsPersistenceModule)
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
