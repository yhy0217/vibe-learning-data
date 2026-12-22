package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.brand.createBrand
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.endpoint.AdminProductCsvAction
import com.faire.catalogs.bulk_products.settings.BulkProductsMigratingSetting.BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.documents.FakeInternalDocumentClientModule
import com.faire.documents.FakeInternalDocumentServiceApi
import com.faire.proto.data.CreateProductsFromUploadedCsvRequest
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Response
import misk.web.ResponseBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val CSV_CONTENTS = "Product Name,Active,Wholesale Price,Retail Price,Case Size\nVanilla Candle,False,6,12,2\n"
private const val CSV_FILE_NAME = "products.csv"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CSV_IMPORT)
internal class AdminProductCsvActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(FakeInternalDocumentClientModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var internalDocumentServiceApi: FakeInternalDocumentServiceApi

    @Test
    fun `upload stores the csv for a catalogs-owned brand`() {
        val brandToken = createBrand(catalogsOwned = true)

        val summary = adminWith(CapabilityEnum.ADMIN_EDIT_PRODUCTS).action<AdminProductCsvAction>()
            .uploadProductCsv(brandToken.id, csvUpload())

        assertThat(summary.fileName).startsWith("createProductsFromUploadedCsv-${brandToken.id}-")
        assertThat(internalDocumentServiceApi.getDocuments().values.map { it.fileName })
            .containsExactly(summary.fileName)
    }

    @Test
    fun `upload is rejected for a monolith-owned brand`() {
        val brandToken = createBrand(catalogsOwned = false)

        assertThatThrownBy {
            adminWith(CapabilityEnum.ADMIN_EDIT_PRODUCTS).action<AdminProductCsvAction>()
                .uploadProductCsv(brandToken.id, csvUpload())
        }.isBadRequest("Catalogs is not the bulk products source of truth for ${brandToken.id}")
        assertThat(internalDocumentServiceApi.getDocuments()).isEmpty()
    }

    @Test
    fun `upload without a file part is rejected`() {
        val brandToken = createBrand(catalogsOwned = true)
        val emptyUpload = multipartReaderOf(
            MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("other", "value").build(),
        )

        assertThatThrownBy {
            adminWith(CapabilityEnum.ADMIN_EDIT_PRODUCTS).action<AdminProductCsvAction>()
                .uploadProductCsv(brandToken.id, emptyUpload)
        }.isBadRequest("Please upload a CSV file.")
    }

    @Test
    fun `create is rejected for a monolith-owned brand`() {
        val brandToken = createBrand(catalogsOwned = false)

        assertThatThrownBy {
            adminWith(CapabilityEnum.ADMIN_EDIT_PRODUCTS).action<AdminProductCsvAction>()
                .createProductsFromUploadedCsv(
                    brandToken.id,
                    CreateProductsFromUploadedCsvRequest(fileName = CSV_FILE_NAME),
                )
        }.isBadRequest("Catalogs is not the bulk products source of truth for ${brandToken.id}")
    }

    @Test
    fun `create without a file name is rejected`() {
        val brandToken = createBrand(catalogsOwned = true)

        assertThatThrownBy {
            adminWith(CapabilityEnum.ADMIN_EDIT_PRODUCTS).action<AdminProductCsvAction>()
                .createProductsFromUploadedCsv(brandToken.id, CreateProductsFromUploadedCsvRequest())
        }.isBadRequest("please specify fileName")
    }

    @Test
    fun `download writes the csv header as an attachment for a monolith-owned brand`() {
        val brandToken = createBrand(catalogsOwned = false)

        val response = adminWith(CapabilityEnum.GET_BRAND_INFORMATION).action<AdminProductCsvAction>()
            .getProductsCsv(brandToken.id)

        with(response) {
            assertThat(headers["Content-Disposition"])
                .isEqualTo("attachment; filename=\"${brandToken.id}-products.csv\"")
            assertThat(bodyString().lineSequence().first()).startsWith("\"Token\",\"Product Name\"")
        }
    }

    private fun createBrand(catalogsOwned: Boolean): Token<BRAND> {
        val brandToken = serviceEventFixture.createBrand().token
        settingsMutator.writeSingleValue(BULK_PRODUCTS_CATALOGS_AS_SOURCE_OF_TRUTH_260304, catalogsOwned, brandToken.id)
        return brandToken
    }

    private fun adminWith(capability: CapabilityEnum): AdminUserTester =
        adminUserTesterFactory.create(capabilities = setOf(capability))

    private fun csvUpload(): MultipartReader = multipartReaderOf(
        MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                CSV_FILE_NAME,
                CSV_CONTENTS.toRequestBody("text/csv".toMediaType()),
            )
            .build(),
    )

    private fun multipartReaderOf(body: MultipartBody): MultipartReader {
        val buffer = Buffer()
        body.writeTo(buffer)
        return MultipartReader(buffer, body.boundary)
    }

    private fun Response<ResponseBody>.bodyString(): String {
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readUtf8()
    }
}
