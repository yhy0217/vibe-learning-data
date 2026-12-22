package com.faire.catalogs.taxonomy

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.UserRole
import com.faire.taxonomy.GptTagRegenerateRecorder
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.taxonomy.proto.GptTagRegenerateRecord as GptTagRegenerateRecordProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsGptTagRegenerateTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var gptTagRegenerateRecorder: GptTagRegenerateRecorder

    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setup() {
        categoryTestUtils.createTaxonomiesForTest()
        adminUser = adminUserTesterFactory.create(
            additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
        )

        kinesisFirehoseClient.reset()
    }

    @Test
    @RunJobs
    fun `Editing Product name, description or type writes to kinesis stream`() {
        kinesisFirehoseClient.reset()
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product1 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)

        // Edit non relevant field
        brandUser.updateProduct(
            product1.copy(madeInCountry = "France"),
        )
        gptTagRegenerateRecorder.flush()
        assertThat(kinesisFirehoseClient.getRecords(KinesisFirehoseClient.GPT_TAGS_PRODUCTS_TO_GENERATE_STREAM_NAME))
            .isEmpty()

        // Edit name
        kinesisFirehoseClient.reset()
        brandUser.updateProduct(
            product1.copy(name = "new name"),
        )
        gptTagRegenerateRecorder.flush()
        val recordName =
            kinesisFirehoseClient.getRecord(KinesisFirehoseClient.GPT_TAGS_PRODUCTS_TO_GENERATE_STREAM_NAME)
        assertThat(recordName).hasFieldOrPropertyWithValue("productToken", product1.token)
        assertThat(recordName).hasFieldOrPropertyWithValue("attributeToken", null)
        assertThat(recordName).hasFieldOrPropertyWithValue("reason", GptTagRegenerateRecordProto.Reason.PRODUCT_UPDATE)
        assertThat(recordName).hasFieldOrPropertyWithValue("taxonomyTypeToken", null)

        // Edit description
        kinesisFirehoseClient.reset()
        brandUser.updateProduct(
            product1.copy(description = "new description"),
        )
        gptTagRegenerateRecorder.flush()
        val recordDesc =
            kinesisFirehoseClient.getRecord(KinesisFirehoseClient.GPT_TAGS_PRODUCTS_TO_GENERATE_STREAM_NAME)
        assertThat(recordDesc).hasFieldOrPropertyWithValue("productToken", product1.token)
        assertThat(recordDesc).hasFieldOrPropertyWithValue("attributeToken", null)
        assertThat(recordDesc).hasFieldOrPropertyWithValue("reason", GptTagRegenerateRecordProto.Reason.PRODUCT_UPDATE)
        assertThat(recordDesc).hasFieldOrPropertyWithValue("taxonomyTypeToken", null)

        // Edit type
        kinesisFirehoseClient.reset()
        val newTaxonomyType = adminUser.createTaxonomyType("New Type")
        brandUser.updateProduct(
            product1.copy(taxonomyType = newTaxonomyType),
        )
        gptTagRegenerateRecorder.flush()
        val recordType =
            kinesisFirehoseClient.getRecord(KinesisFirehoseClient.GPT_TAGS_PRODUCTS_TO_GENERATE_STREAM_NAME)
        assertThat(recordType).hasFieldOrPropertyWithValue("productToken", product1.token)
        assertThat(recordType).hasFieldOrPropertyWithValue("attributeToken", null)
        assertThat(recordType).hasFieldOrPropertyWithValue("reason", GptTagRegenerateRecordProto.Reason.PRODUCT_UPDATE)
        assertThat(recordType).hasFieldOrPropertyWithValue("taxonomyTypeToken", null)
    }
}
