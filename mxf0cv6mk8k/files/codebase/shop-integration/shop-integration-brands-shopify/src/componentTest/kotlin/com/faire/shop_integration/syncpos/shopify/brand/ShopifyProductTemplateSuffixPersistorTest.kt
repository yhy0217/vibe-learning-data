package com.faire.shop_integration.syncpos.shopify.brand

import com.faire.changetracking.PropertyChange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.castAs
import com.faire.persistence.get
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductTemplateSuffixPersistor
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val PREORDER_TEMPLATE_SUFFIX = "preorder"
private const val CUSTOM_TEMPLATE_SUFFIX = "custom"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyProductTemplateSuffixPersistorTest {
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
    private lateinit var persistor: ShopifyProductTemplateSuffixPersistor

    private lateinit var posLinkId: Id<DbPosLink>
    private lateinit var posProductId: Id<DbPosProduct>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        posLinkId = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester().posLinkId!!
        posProductId = transactor.callPrimary { session ->
            session.save(
                DbPosProduct(session.load(posLinkId), "product-${Id.generate<DbPosProduct>().id}").apply {
                    external_updated_at = clock.currentInstant()
                    transientJson = "{}"
                },
            ).id
        }
    }

    @Test
    fun `a custom suffix with no row creates a row for the product`() {
        saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)

        val storedTemplateSuffix = findTemplateSuffix()!!
        assertThat(storedTemplateSuffix.templateSuffix).isEqualTo(PREORDER_TEMPLATE_SUFFIX)
        assertThat(storedTemplateSuffix.posLinkId).isEqualTo(posLinkId)
    }

    @Test
    fun `the default template with no row creates no row`() {
        saveTemplateSuffix(null)
        saveTemplateSuffix(" ")

        assertThat(findTemplateSuffix()).isNull()
    }

    @Test
    fun `a different suffix updates the row`() {
        saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)
        val originalTemplateSuffix = findTemplateSuffix()!!
        clock.advance(Duration.ofMinutes(5))

        saveTemplateSuffix(CUSTOM_TEMPLATE_SUFFIX)

        val updatedTemplateSuffix = findTemplateSuffix()!!
        assertThat(updatedTemplateSuffix.templateSuffix).isEqualTo(CUSTOM_TEMPLATE_SUFFIX)
        assertThat(updatedTemplateSuffix.version).isEqualTo(originalTemplateSuffix.version + 1)
        assertThat(updatedTemplateSuffix.createdAt).isEqualTo(originalTemplateSuffix.createdAt)
        assertThat(updatedTemplateSuffix.updatedAt).isGreaterThan(originalTemplateSuffix.updatedAt)
    }

    @Test
    fun `moving back to the default template keeps the row with no suffix`() {
        saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)

        saveTemplateSuffix(null)

        assertThat(findTemplateSuffix()!!.templateSuffix).isNull()
    }

    @Test
    fun `the same suffix leaves the row untouched`() {
        saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)
        val originalVersion = findTemplateSuffix()!!.version

        saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)

        assertThat(findTemplateSuffix()!!.version).isEqualTo(originalVersion)
    }

    @Test
    fun `a new custom suffix returns a change from no suffix`() {
        val templateSuffixChange = saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)

        assertThat(templateSuffixChange).isEqualTo(
            PropertyChange.Scalar(
                property = DbShopifyPosProductTemplateSuffix::templateSuffix,
                oldValue = null,
                newValue = PREORDER_TEMPLATE_SUFFIX,
            ),
        )
    }

    @Test
    fun `a different suffix returns a change from the stored suffix`() {
        saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)

        val templateSuffixChange = saveTemplateSuffix(CUSTOM_TEMPLATE_SUFFIX)

        assertThat(templateSuffixChange).isEqualTo(
            PropertyChange.Scalar(
                property = DbShopifyPosProductTemplateSuffix::templateSuffix,
                oldValue = PREORDER_TEMPLATE_SUFFIX,
                newValue = CUSTOM_TEMPLATE_SUFFIX,
            ),
        )
    }

    @Test
    fun `moving back to the default template returns a change to no suffix`() {
        saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)

        val templateSuffixChange = saveTemplateSuffix(" ")

        assertThat(templateSuffixChange).isEqualTo(
            PropertyChange.Scalar(
                property = DbShopifyPosProductTemplateSuffix::templateSuffix,
                oldValue = PREORDER_TEMPLATE_SUFFIX,
                newValue = null,
            ),
        )
    }

    @Test
    fun `an unchanged suffix or the default template with no row returns unchanged`() {
        assertThat(saveTemplateSuffix(null))
            .isEqualTo(PropertyChange.Unchanged(DbShopifyPosProductTemplateSuffix::templateSuffix))

        saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX)

        assertThat(saveTemplateSuffix(PREORDER_TEMPLATE_SUFFIX))
            .isEqualTo(PropertyChange.Unchanged(DbShopifyPosProductTemplateSuffix::templateSuffix))
    }

    @Test
    fun `a suffix over 255 characters is stored as its first 255 characters`() {
        val longTemplateSuffix = "a".repeat(300)

        saveTemplateSuffix(longTemplateSuffix)

        assertThat(findTemplateSuffix()!!.templateSuffix).isEqualTo(longTemplateSuffix.take(255))
    }

    private fun saveTemplateSuffix(templateSuffix: String?): PropertyChange {
        return transactor.callPrimary { session ->
            persistor.saveTemplateSuffix(
                session = session,
                dbPosProduct = session.load(posProductId),
                templateSuffix = templateSuffix,
            )
        }
    }

    private fun findTemplateSuffix(): StoredTemplateSuffix? {
        return transactor.callPrimaryReadOnly { session ->
            session.get<DbShopifyPosProductTemplateSuffix>(posProductId.castAs())?.let { dbTemplateSuffix ->
                StoredTemplateSuffix(
                    templateSuffix = dbTemplateSuffix.templateSuffix,
                    posLinkId = dbTemplateSuffix.posLinkId,
                    version = dbTemplateSuffix.version,
                    createdAt = dbTemplateSuffix.createdAt,
                    updatedAt = dbTemplateSuffix.updatedAt,
                )
            }
        }
    }

    private data class StoredTemplateSuffix(
        val templateSuffix: String?,
        val posLinkId: Id<DbPosLink>,
        val version: Long,
        val createdAt: DateTime,
        val updatedAt: DateTime,
    )
}
