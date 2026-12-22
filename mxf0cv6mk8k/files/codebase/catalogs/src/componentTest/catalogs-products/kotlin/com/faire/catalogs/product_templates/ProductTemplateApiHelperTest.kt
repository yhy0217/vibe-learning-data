package com.faire.catalogs.product_templates

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.api.isSessionException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_templates.endpoint.ProductTemplateApiHelper
import com.faire.catalogs.products.settings.ProductTemplatesSetting.ENABLE_PRODUCT_TEMPLATES_260914
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_TEMPLATE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.product.ProductBuilder
import com.faire.proto.data.BasicUser
import com.faire.proto.data.TemplateField.ATTRIBUTES
import com.faire.proto.data.TemplateField.PRODUCT_TYPE
import com.faire.proto.data.TemplateField.SELLING_METHOD
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object ProductTemplateApiHelperTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductTemplateApiHelperTest {
    @MiskTestModule
    private val module = ProductTemplateApiHelperTestModule

    @Inject
    private lateinit var apiHelper: ProductTemplateApiHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        sessionDataProvider.setBrandUser(brandToken = brand.token)
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_TEMPLATES_260914, true)
    }

    @Test
    fun `creates a template from an existing product with only the ticked fields`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)

        val template = apiHelper.createProductTemplate(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            name = "Footwear PPK",
            includedFields = listOf(SELLING_METHOD),
        )

        assertThat(template.name).isEqualTo("Footwear PPK")
        assertThat(template.includedFields).containsExactly(SELLING_METHOD)
        assertThat(template.templateData!!.unitMultiplier).isEqualTo(1L)
        assertThat(template.templateData!!.taxonomyType).isNull()
        assertThat(apiHelper.listProductTemplates(brand.token).map { it.name }).containsExactly("Footwear PPK")
    }

    @Test
    fun `updates a template's name and included fields`() {
        val product = productBuilderProvider.get().build(brand)
        val created = apiHelper.createProductTemplate(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            name = "Original name",
            includedFields = listOf(SELLING_METHOD),
        )

        val updated = apiHelper.updateProductTemplate(
            brandToken = brand.token,
            token = created.token!!.toToken(),
            name = "Renamed",
            includedFields = null,
        )

        assertThat(updated.name).isEqualTo("Renamed")
        assertThat(updated.includedFields).containsExactly(SELLING_METHOD)
    }

    @Test
    fun `deletes a template`() {
        val product = productBuilderProvider.get().build(brand)
        val created = apiHelper.createProductTemplate(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            name = "To delete",
            includedFields = listOf(SELLING_METHOD),
        )

        apiHelper.deleteProductTemplate(brandToken = brand.token, token = created.token!!.toToken())

        assertThat(apiHelper.listProductTemplates(brand.token)).isEmpty()
    }

    @Test
    fun `rejects a duplicate template name for the same brand`() {
        val product = productBuilderProvider.get().build(brand)
        apiHelper.createProductTemplate(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            name = "Footwear PPK",
            includedFields = listOf(SELLING_METHOD),
        )

        assertThatThrownBy {
            apiHelper.createProductTemplate(
                brandToken = brand.token,
                productToken = product.token!!.toToken(),
                name = "footwear ppk",
                includedFields = listOf(SELLING_METHOD),
            )
        }.isBadRequest("A template named 'footwear ppk' already exists")
    }

    @Test
    fun `rejects product type without attributes at create time`() {
        val product = productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            apiHelper.createProductTemplate(
                brandToken = brand.token,
                productToken = product.token!!.toToken(),
                name = "Bad template",
                includedFields = listOf(PRODUCT_TYPE),
            )
        }.isBadRequest("A template that includes product type must also include attributes")
    }

    @Test
    fun `rejects product type without attributes on update`() {
        val product = productBuilderProvider.get().build(brand)
        val created = apiHelper.createProductTemplate(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            name = "Original",
            includedFields = listOf(PRODUCT_TYPE, ATTRIBUTES),
        )

        assertThatThrownBy {
            apiHelper.updateProductTemplate(
                brandToken = brand.token,
                token = created.token!!.toToken(),
                name = null,
                includedFields = listOf(PRODUCT_TYPE),
            )
        }.isBadRequest("A template that includes product type must also include attributes")
    }

    @Test
    fun `throws not found when creating a template from a product owned by another brand`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherProduct = productBuilderProvider.get().build(otherBrand)

        assertThatThrownBy {
            apiHelper.createProductTemplate(
                brandToken = brand.token,
                productToken = otherProduct.token!!.toToken<PRODUCT>(),
                name = "Cross-brand",
                includedFields = listOf(SELLING_METHOD),
            )
        }.isNotFound()
    }

    @Test
    fun `a brand cannot update or delete another brand's template`() {
        val product = productBuilderProvider.get().build(brand)
        val created = apiHelper.createProductTemplate(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            name = "Brand A's template",
            includedFields = listOf(SELLING_METHOD),
        )

        val otherBrand = brandBuilderProvider.get().build()
        sessionDataProvider.setBrandUser(brandToken = otherBrand.token)

        assertThatThrownBy {
            apiHelper.updateProductTemplate(
                brandToken = otherBrand.token,
                token = created.token!!.toToken<PRODUCT_TEMPLATE>(),
                name = "Hijacked",
                includedFields = null,
            )
        }.isNotFound()

        assertThatThrownBy {
            apiHelper.deleteProductTemplate(brandToken = otherBrand.token, token = created.token!!.toToken())
        }.isNotFound()

        assertThat(apiHelper.listProductTemplates(otherBrand.token)).isEmpty()
    }

    @Test
    fun `rejects an employee editing as brand, not just a genuine brand user`() {
        val product = productBuilderProvider.get().build(brand)
        sessionDataProvider.set(user = BasicUser(token = "u_123456"), editingAsBrandToken = brand.token)

        assertThatThrownBy {
            apiHelper.createProductTemplate(
                brandToken = brand.token,
                productToken = product.token!!.toToken(),
                name = "Edit-as-brand",
                includedFields = listOf(SELLING_METHOD),
            )
        }.isSessionException()
    }

    @Test
    fun `every action fails closed with not found when the setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_TEMPLATES_260914, false)
        val product = productBuilderProvider.get().build(brand)

        assertThatThrownBy {
            apiHelper.createProductTemplate(
                brandToken = brand.token,
                productToken = product.token!!.toToken(),
                name = "Gated",
                includedFields = listOf(SELLING_METHOD),
            )
        }.isNotFound()

        assertThatThrownBy {
            apiHelper.listProductTemplates(brand.token)
        }.isNotFound()

        settingsMutator.writeSingleValue(ENABLE_PRODUCT_TEMPLATES_260914, true)
        val created = apiHelper.createProductTemplate(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            name = "Created while on",
            includedFields = listOf(SELLING_METHOD),
        )
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_TEMPLATES_260914, false)

        assertThatThrownBy {
            apiHelper.updateProductTemplate(
                brandToken = brand.token,
                token = created.token!!.toToken(),
                name = "Still gated",
                includedFields = null,
            )
        }.isNotFound()

        assertThatThrownBy {
            apiHelper.deleteProductTemplate(brandToken = brand.token, token = created.token!!.toToken())
        }.isNotFound()
    }
}
