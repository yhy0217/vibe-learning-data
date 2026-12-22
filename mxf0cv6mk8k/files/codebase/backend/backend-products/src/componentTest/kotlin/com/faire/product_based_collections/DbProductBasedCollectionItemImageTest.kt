package com.faire.product_based_collections

import com.faire.brand.BrandComponentTestFixture
import com.faire.brand.DbBrand
import com.faire.common.Either
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.DbImage
import com.faire.localization.ImplicitLocaleStringTranslator
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.prepack.DbBackendProductCollection
import com.faire.product.DbBackendProduct
import com.faire.product.DbBackendProductOption
import com.faire.product.ProductComponentTestFixture
import com.faire.product.ProductOptionComponentTestFixture
import com.faire.proto.data.Image
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val COLLECTION_PRODUCT_IMAGE_URL = "https://example.com/collection-product.jpg"
private const val COLLECTION_OPTION_IMAGE_URL = "https://example.com/collection-option.jpg"

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class DbProductBasedCollectionItemImageTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBrand::class,
            DbImage::class,
        )
        .addModules(BackendDbInfraTestModule)
        .withClassUnderTest(DbProductBasedCollection.Factory::class, DbProductBasedCollectionItem.Factory::class)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbProductBasedCollectionFactory: DbProductBasedCollection.Factory

    @Inject
    private lateinit var dbProductBasedCollectionItemFactory: DbProductBasedCollectionItem.Factory

    @Test
    fun `toWire uses the product image before option hero fallback when the product has an image`() {
        val (itemId, productImageToken) = transactor.callPrimary { session ->
            val dbBrand = BrandComponentTestFixture.create(session = session, name = "Test Brand")
            val dbProduct = ProductComponentTestFixture.create(
                session = session,
                brandToken = dbBrand.token,
                images = listOf(productImage(COLLECTION_PRODUCT_IMAGE_URL, Image.Type.PRODUCT)),
            )
            val dbOption = ProductOptionComponentTestFixture.create(
                session = session,
                brandToken = dbBrand.token,
                productToken = dbProduct.token,
                images = listOf(productImage(COLLECTION_OPTION_IMAGE_URL, Image.Type.HERO)),
            )
            val dbItem = createCollectionItem(
                session = session,
                dbBrand = dbBrand,
                dbProduct = dbProduct,
                dbOption = dbOption,
            )

            dbItem.id to dbProduct.images.single().token.id
        }
        val selectedImageToken = transactor.callPrimaryReadOnly { session ->
            session.load(itemId).toWire(wireAdapter()).product!!.image!!.token
        }

        assertThat(selectedImageToken).isEqualTo(productImageToken)
    }

    @Test
    fun `toWire falls back to an option image when the product has no image`() {
        val (itemId, optionImageToken) = transactor.callPrimary { session ->
            val dbBrand = BrandComponentTestFixture.create(session = session, name = "Test Brand")
            val dbProduct = ProductComponentTestFixture.create(session = session, brandToken = dbBrand.token)
            val dbOption = ProductOptionComponentTestFixture.create(
                session = session,
                brandToken = dbBrand.token,
                productToken = dbProduct.token,
                images = listOf(productImage(COLLECTION_OPTION_IMAGE_URL, Image.Type.PRODUCT_OPTION)),
            )
            val dbItem = createCollectionItem(
                session = session,
                dbBrand = dbBrand,
                dbProduct = dbProduct,
                dbOption = dbOption,
            )

            dbItem.id to dbOption.images.single().token.id
        }
        val selectedImageToken = transactor.callPrimaryReadOnly { session ->
            session.load(itemId).toWire(wireAdapter()).product!!.image!!.token
        }

        assertThat(selectedImageToken).isEqualTo(optionImageToken)
    }

    private fun createCollectionItem(
        session: WriteSession,
        dbBrand: DbBrand,
        dbProduct: DbBackendProduct,
        dbOption: DbBackendProductOption,
    ): DbProductBasedCollectionItem {
        val dbCollection = dbProductBasedCollectionFactory.create(
            session = session,
            state = ProductBasedCollectionState.PUBLISHED,
            type = ProductBasedCollectionType.COLLECTION,
            brand = dbBrand,
            name = "Test collection",
            description = null,
            image = null,
            bannerImage = null,
            localeKey = LocaleKey.ENGLISH,
        )
        return dbProductBasedCollectionItemFactory.create(
            session = session,
            collection = dbCollection,
            product = dbProduct,
            ordering = null,
            optionsOrPrepacks = listOf(
                Either.Left<DbBackendProductOption, DbBackendProductCollection>(dbOption),
            ),
        )
    }

    private fun wireAdapter(): WireAdapter {
        val stringTranslator = mockk<ImplicitLocaleStringTranslator>()
        every { stringTranslator.getLocaleKey() } returns LocaleKey.ENGLISH

        val wireAdapter = mockk<WireAdapter>()
        every { wireAdapter.getStringTranslator() } returns stringTranslator
        every { wireAdapter.toWire(any<DbImage>()) } answers { toWire(invocation.args[0] as DbImage) }
        return wireAdapter
    }

    private fun productImage(
        url: String,
        type: Image.Type,
    ): Image {
        return Image(
            url = url,
            width = 100,
            height = 100,
            type = type,
            sequence = 0,
        )
    }

    private fun toWire(image: DbImage): Image {
        return Image(
            token = image.token.id,
            url = image.url,
            width = image.width,
            height = image.height,
            type = image.type,
            sequence = image.sequence,
        )
    }
}
