package com.faire.catalogs.images

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toTagName
import com.faire.images.FakeInternalImageServiceApi
import com.faire.images.toImageEvent
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.InternalImage
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsImageFactoryTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Test
    fun `create images will store results locally`() {
        val images = catalogsImageFactory.createImages(
            images = listOf(
                Image(url = "https://example.com/pic1.jpg"),
                Image(token = "i_fake", url = "https://example.com/pic2.jpg", width = 11, height = 22),
                Image(url = "https://example.com/pic3.jpg", type = Image.Type.PRODUCT, tags = listOf("new")),
            ),
            ownerUserToken = "u_fakeuser".toToken(),
        )

        assertThat(images).hasSize(3)
        assertThat(images).noneMatch { it.token == "i_fake" }

        transactor.callPrimary { session ->
            with(ImageQueries.findByToken(session, images[0].token!!)) {
                assertThat(url).isEqualTo("https://example.com/pic1.jpg")
                assertThat(tags).isEmpty()
                assertThat(type).isNull()
                assertThat(width).isNull()
                assertThat(height).isNull()
            }
            with(ImageQueries.findByToken(session, images[1].token!!)) {
                assertThat(url).isEqualTo("https://example.com/pic2.jpg")
                assertThat(tags).isEmpty()
                assertThat(type).isNull()
                assertThat(width).isEqualTo(11)
                assertThat(height).isEqualTo(22)
            }
            with(ImageQueries.findByToken(session, images[2].token!!)) {
                assertThat(url).isEqualTo("https://example.com/pic3.jpg")
                assertThat(tags).containsExactlyInAnyOrder("new", Image.Type.PRODUCT.toTagName())
                assertThat(type).isEqualTo(Image.Type.PRODUCT)
                assertThat(width).isNull()
                assertThat(height).isNull()
            }
        }
    }

    @Test
    fun `get internal images will store results locally`() {
        // Manually set existing images - calling create will publish events and insert the images in our db,
        // and we want CatalogsImageFactory to do that work in fetchExistingImages.
        val oldPic1 = InternalImage(
            token = "i_pic1",
            version = 2,
            url = "https://example.com/old_pic1.jpg",
        )
        internalImageServiceApi.images.putAll(
            listOf(
                oldPic1,
                InternalImage(
                    token = "i_pic2",
                    version = 2,
                    url = "https://example.com/pic2.jpg",
                    width = 11,
                    height = 22,
                ),
                InternalImage(
                    token = "i_pic3",
                    version = 1,
                    url = "https://example.com/pic3.jpg",
                    type = Image.Type.PRODUCT,
                    tags = listOf("new"),
                ),
            ).associateBy { it.token!!.toToken() },
        )

        // Put a newer version of i_pic1 in the db to test we don't overwrite it.
        transactor.callPrimary { session ->
            val dbImage = DbCatalogImage()
            val event = oldPic1.copy(url = "https://example.com/pic1.jpg").toImageEvent()
            dbImage.initialize(session, event)
            dbImage.sync(event)
            dbImage.sourceVersion = 3L
            session.save(dbImage)
        }

        val images = catalogsImageFactory.fetchExistingImages(
            listOf("i_pic1", "i_pic2", "i_pic2", "i_pic3", "i_fake").mapToSet { it.toToken() },
        )
        assertThat(images).hasSize(3)
        assertThat(images).noneMatch { it.token == "i_fake" }

        transactor.callPrimary { session ->
            with(ImageQueries.findByToken(session, images[0].token!!)) {
                assertThat(url).isEqualTo("https://example.com/pic1.jpg")
                assertThat(tags).isEmpty()
                assertThat(type).isNull()
                assertThat(width).isNull()
                assertThat(height).isNull()
                assertThat(sourceVersion).isEqualTo(3L)
            }
            with(ImageQueries.findByToken(session, images[1].token!!)) {
                assertThat(url).isEqualTo("https://example.com/pic2.jpg")
                assertThat(tags).isEmpty()
                assertThat(type).isNull()
                assertThat(width).isEqualTo(11)
                assertThat(height).isEqualTo(22)
                assertThat(sourceVersion).isEqualTo(2L)
            }
            with(ImageQueries.findByToken(session, images[2].token!!)) {
                assertThat(url).isEqualTo("https://example.com/pic3.jpg")
                assertThat(tags).containsExactly("new")
                assertThat(type).isEqualTo(Image.Type.PRODUCT)
                assertThat(width).isNull()
                assertThat(height).isNull()
                assertThat(sourceVersion).isEqualTo(1)
            }
        }
    }
}
