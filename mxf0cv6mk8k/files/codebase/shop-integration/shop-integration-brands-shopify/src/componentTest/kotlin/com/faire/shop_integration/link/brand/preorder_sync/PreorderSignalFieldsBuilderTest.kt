package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosVariation
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductTemplateSuffixPersistor
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_TITLE = "Linen Shirt"
private const val PRODUCT_DESCRIPTION_HTML = "<p>Preorder now</p>"
private val PRODUCT_TAGS = setOf("Preorder", "summer")
private val UNDELETED_OPTION_VALUES = listOf("Blue", "Large")
private const val PREORDER_TEMPLATE_SUFFIX = "preorder"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderSignalFieldsBuilderTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var optionFactory: DbPosProductOption.Factory

    @Inject
    private lateinit var builder: PreorderSignalFieldsBuilder

    @Inject
    private lateinit var templateSuffixPersistor: ShopifyProductTemplateSuffixPersistor

    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        posLinkId = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester().posLinkId!!
    }

    @Test
    fun `builds the fields from the product text and the option values of undeleted options`() {
        val productId = transactor.callPrimary { session ->
            val dbProduct = createProduct(session).apply {
                name = PRODUCT_TITLE
                description = PRODUCT_DESCRIPTION_HTML
                setTagsV2(session, PRODUCT_TAGS)
            }
            createOption(session, dbProduct, optionValues = UNDELETED_OPTION_VALUES)
            createOption(session, dbProduct, optionValues = listOf("Red", "Small")).delete()
            dbProduct.id
        }

        val signalFields = buildSignalFields(productId)

        with(signalFields) {
            assertThat(title).isEqualTo(PRODUCT_TITLE)
            assertThat(descriptionHtml).isEqualTo(PRODUCT_DESCRIPTION_HTML)
            assertThat(tags).containsExactlyInAnyOrderElementsOf(PRODUCT_TAGS)
            assertThat(templateSuffix).isNull()
            assertThat(variants.map { it.optionValues }).containsExactly(UNDELETED_OPTION_VALUES)
        }
    }

    @Test
    fun `builds the template suffix stored for the product`() {
        val productId = transactor.callPrimary { session ->
            val dbProduct = createProduct(session)
            templateSuffixPersistor.saveTemplateSuffix(
                session = session,
                dbPosProduct = dbProduct,
                templateSuffix = PREORDER_TEMPLATE_SUFFIX,
            )
            dbProduct.id
        }

        assertThat(buildSignalFields(productId).templateSuffix).isEqualTo(PREORDER_TEMPLATE_SUFFIX)
    }

    private fun buildSignalFields(productId: Id<DbPosProduct>): ProductPreorderSignalFields {
        return transactor.callPrimaryReadOnly { session -> builder.build(session, session.load(productId)) }
    }

    private fun createProduct(session: WriteSession): DbPosProduct {
        return session.save(
            DbPosProduct(session.load(posLinkId), "product-${Id.generate<DbPosProduct>().id}").apply {
                external_updated_at = clock.currentInstant()
                transientJson = "{}"
            },
        )
    }

    private fun createOption(
        session: WriteSession,
        dbProduct: DbPosProduct,
        optionValues: List<String> = listOf("Default"),
    ): DbPosProductOption {
        val dbOption = session.save(
            optionFactory.createInstance(
                dbPosLink = session.load(posLinkId),
                dbPosProduct = dbProduct,
                externalId = "option-${Id.generate<DbPosProductOption>().id}",
                externalUpdatedAt = clock.currentInstant(),
                transientJson = "{}",
            ),
        )
        for ((index, optionValue) in optionValues.withIndex()) {
            session.save(
                DbPosVariation(name = "Option ${index + 1}", value = optionValue, posProductOption = dbOption, index = index),
            )
        }
        return dbOption
    }
}
