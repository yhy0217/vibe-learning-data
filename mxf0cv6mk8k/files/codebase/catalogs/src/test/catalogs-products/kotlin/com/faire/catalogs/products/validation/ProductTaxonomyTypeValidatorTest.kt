package com.faire.catalogs.products.validation

import com.faire.catalogs.products.validation.service.ProductTaxonomyTypeValidator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.ProductCreationSource
import com.faire.product.exceptions.ProductValidationException.Type.TAXONOMY_TYPE_IS_MISSING
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.TaxonomyType.TargetCustomer.ALL_CUSTOMERS
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
internal class ProductTaxonomyTypeValidatorTest {

    private val validator = ProductTaxonomyTypeValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `empty result if the product is not PUBLISHED`() {
        // given
        assertThat(Product.LifecycleState.entries - PUBLISHED).allSatisfy { lifecycleState ->
            val productUpdate = BrandProductUpdate(lifecycleState = lifecycleState)

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
        }
    }

    @Test
    fun `empty result if the taxonomyType fields are null and product is not created from product editor`() {
        // given - product is PUBLISHED but its taxonomyType fields are null
        val productUpdate = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            taxonomyType = TaxonomyType(),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `error is returned if the TaxonomyType is null`() {
        // given
        val productUpdate = BrandProductUpdate(lifecycleState = PUBLISHED)

        // then
        val errors = validator.validate(
            productUpdate = productUpdate,
            updateMask = FieldMaskTree.allFields(),
            productCreationSource = ProductCreationSource(
                createdBy = null,
                createdByUserToken = null,
                createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            ),
        )
        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("taxonomyType")
            assertThat(error.type).isEqualTo(TAXONOMY_TYPE_IS_MISSING)
        }
    }

    @Test
    fun `error is returned if the taxonomyType fields are null and product is created from product editor`() {
        val productUpdate = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            taxonomyType = TaxonomyType(),
        )

        // then
        val errors = validator.validate(
            productUpdate = productUpdate,
            updateMask = FieldMaskTree.allFields(),
            productCreationSource = ProductCreationSource(
                createdBy = null,
                createdByUserToken = null,
                createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            ),
        )
        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("taxonomyType")
            assertThat(error.type).isEqualTo(TAXONOMY_TYPE_IS_MISSING)
        }
    }

    @Test
    fun `empty result if taxonomyType is valid`() {
        // given - non-null token
        val productUpdate = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            taxonomyType = TaxonomyType(
                token = "token",
            ),
        )

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()

        // given - non-null name
        val productUpdate2 = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            taxonomyType = TaxonomyType(
                name = "name",
            ),
        )

        // then
        assertThat(validator.validate(productUpdate2, FieldMaskTree.allFields())).isEmpty()

        // given - non-null cleanName
        val productUpdate3 = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            taxonomyType = TaxonomyType(
                cleanName = "cleanName",
            ),
        )

        // then
        assertThat(validator.validate(productUpdate3, FieldMaskTree.allFields())).isEmpty()

        // given - non-null targetCustomer
        val productUpdate4 = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            taxonomyType = TaxonomyType(
                targetCustomer = ALL_CUSTOMERS,
            ),
        )

        // then
        assertThat(validator.validate(productUpdate4, FieldMaskTree.allFields())).isEmpty()

        // given - non-null targetCustomerDisplayName
        val productUpdate5 = BrandProductUpdate(
            lifecycleState = PUBLISHED,
            taxonomyType = TaxonomyType(
                targetCustomerDisplayName = "targetCustomerDisplayName",
            ),
        )

        // then
        assertThat(validator.validate(productUpdate5, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `specific FieldMask - empty result if the lifecycle state is not being updated`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific FieldMask - empty result if the product is not PUBLISHED`() {
        // given
        assertThat(Product.LifecycleState.entries - PUBLISHED).allSatisfy { lifecycleState ->
            val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
                .addProperty(BrandProductUpdate::lifecycleState).withValue(lifecycleState)
                .build()

            // then
            assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
        }
    }

    @Test
    fun `specific FieldMask - empty result if the taxonomy type is not being updated`() {
        // given - product is PUBLISHED but its taxonomyType is not being updated
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific FieldMask - empty result if the taxonomyType fields are null and product is not created from product editor`() {
        // given - product is PUBLISHED but its taxonomyType fields are null
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(TaxonomyType())
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `specific FieldMask - error is returned if the taxonomyType fields are null and product is created from product editor`() {
        // given - product is PUBLISHED but its taxonomyType fields are null
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(TaxonomyType())
            .build()

        // then
        val errors = validator.validate(
            productUpdate = productUpdate,
            updateMask = FieldMaskTree.create(updateMask),
            productCreationSource = ProductCreationSource(
                createdBy = null,
                createdByUserToken = null,
                createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            ),
        )
        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.fieldName).isEqualTo("taxonomyType")
            assertThat(error.type).isEqualTo(TAXONOMY_TYPE_IS_MISSING)
        }
    }

    @Test
    fun `specific FieldMask - empty result if taxonomyType is valid`() {
        // given - non-null token
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(TaxonomyType(token = "token"))
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()

        // given - non-null name
        val (productUpdate2, updateMask2) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(TaxonomyType(name = "Fake Taxonomy"))
            .build()

        // then
        assertThat(validator.validate(productUpdate2, FieldMaskTree.create(updateMask2))).isEmpty()

        // given - non-null cleanName
        val (productUpdate3, updateMask3) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(TaxonomyType(cleanName = "cleanName"))
            .build()

        // then
        assertThat(validator.validate(productUpdate3, FieldMaskTree.create(updateMask3))).isEmpty()

        // given - non-null targetCustomer
        val (productUpdate4, updateMask4) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(TaxonomyType(targetCustomer = ALL_CUSTOMERS))
            .build()

        // then
        assertThat(validator.validate(productUpdate4, FieldMaskTree.create(updateMask4))).isEmpty()

        // given - non-null targetCustomerDisplayName
        val (productUpdate5, updateMask5) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::lifecycleState).withValue(PUBLISHED)
            .addProperty(BrandProductUpdate::taxonomyType).withValue(TaxonomyType(targetCustomerDisplayName = "tcd"))
            .build()

        // then
        assertThat(validator.validate(productUpdate5, FieldMaskTree.create(updateMask5))).isEmpty()
    }
}
