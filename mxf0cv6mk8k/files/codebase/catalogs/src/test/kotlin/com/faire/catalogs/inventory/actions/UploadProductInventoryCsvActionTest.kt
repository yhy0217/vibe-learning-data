package com.faire.catalogs.inventory.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.inventory.endpoint.UploadProductInventoryCsvAction
import com.faire.catalogs.inventory.service.CatalogsProductInventoryCsvParser
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldMapping
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.BRAND_CODE
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.ON_HAND_UNITS
import com.faire.catalogs.proto.UploadProductInventoryCsvParseRequest
import com.faire.catalogs.proto.UploadProductInventoryCsvParseResponse.MatchedRow
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CoreSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.UserMilestone
import com.faire.users.InternalMilestoneServiceApi
import com.faire.users.internal_service.SetBrandMilestoneRequest
import com.faire.users.internal_service.SetBrandMilestoneResponse
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import retrofit2.Call
import retrofit2.Response

@TagProductArea(ProductArea.INVENTORY)
internal class UploadProductInventoryCsvActionTest {
    private val catalogsProductInventoryCsvParser = mockk<CatalogsProductInventoryCsvParser>()
    private val internalMilestoneServiceApi = mockk<InternalMilestoneServiceApi>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val gson = Gson()
    private val action = UploadProductInventoryCsvAction(
        catalogsProductInventoryCsvParser,
        internalMilestoneServiceApi,
        sessionDataProvider,
        gson,
    )

    private val brandToken = Token.generate<BRAND>()

    private val csvHeader = "${BRAND_CODE.name},${ON_HAND_UNITS.name}"

    init {
        every { sessionDataProvider.getOrThrow() } returns mockk<CoreSessionData> {
            every { brandToken } returns this@UploadProductInventoryCsvActionTest.brandToken
        }
    }

    @Test
    fun `successfully parses multipart request and returns matched rows`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val expectedRow = MatchedRow(
            brandCode = "ABC",
            productOptionToken = optionToken.toString(),
            onHandUnits = 5,
        )
        every {
            catalogsProductInventoryCsvParser.extractRows(
                inputStream = any(),
                brandToken = brandToken,
                brandCodeIndex = 0,
                inventoryUnitsIndex = 1,
            )
        } returns CatalogsProductInventoryCsvParser.ExtractedRowsResponse(
            matchedRows = listOf(expectedRow),
            rowErrors = listOf(),
        )
        val expectedMilestoneRequest = SetBrandMilestoneRequest(
            brandMilestones = listOf(
                SetBrandMilestoneRequest.BrandMilestonePair(
                    brandToken = brandToken.id,
                    brandMilestone = UserMilestone.BrandMilestone.INVENTORY_CSV_UPLOAD,
                ),
            ),
        )
        val mockCall = mockk<Call<SetBrandMilestoneResponse>> {
            every { execute() } returns Response.success(SetBrandMilestoneResponse())
        }
        every { internalMilestoneServiceApi.setBrandMilestones(expectedMilestoneRequest) } returns mockCall

        val request = UploadProductInventoryCsvParseRequest(
            fieldMappings = listOf(
                FieldMapping(mappedFieldName = BRAND_CODE, columnIndex = 0),
                FieldMapping(mappedFieldName = ON_HAND_UNITS, columnIndex = 1),
            ),
        )

        val response = action.uploadProductInventoryCsv(
            createMultipartReader(
                csvContent = "$csvHeader\nABC,5",
                paramsJson = gson.toJson(request),
            ),
        )

        assertThat(response.matchedRows).containsExactly(expectedRow)
        assertThat(response.rowErrors).isEmpty()
    }

    @Test
    fun `throws bad request when file is missing`() {
        val request = UploadProductInventoryCsvParseRequest(
            fieldMappings = listOf(
                FieldMapping(mappedFieldName = BRAND_CODE, columnIndex = 0),
                FieldMapping(mappedFieldName = ON_HAND_UNITS, columnIndex = 1),
            ),
        )

        assertThatThrownBy {
            action.uploadProductInventoryCsv(
                createMultipartReader(csvContent = null, paramsJson = gson.toJson(request)),
            )
        }.isBadRequest("Please upload a csv file.")
    }

    @Test
    fun `throws bad request when params is missing`() {
        assertThatThrownBy {
            action.uploadProductInventoryCsv(
                createMultipartReader(csvContent = "$csvHeader\nABC,5", paramsJson = null),
            )
        }.isBadRequest("Missing parameters")
    }

    @Test
    fun `throws bad request when field mappings are missing mapped field name`() {
        val request = UploadProductInventoryCsvParseRequest(
            fieldMappings = listOf(
                FieldMapping(mappedFieldName = null, columnIndex = 0),
            ),
        )

        assertThatThrownBy {
            action.uploadProductInventoryCsv(
                createMultipartReader(
                    csvContent = "$csvHeader\nABC,5",
                    paramsJson = gson.toJson(request),
                ),
            )
        }.isBadRequest("Field mappings is missing a mapped field name")
    }

    @Test
    fun `throws bad request when field mappings are missing column index`() {
        val request = UploadProductInventoryCsvParseRequest(
            fieldMappings = listOf(
                FieldMapping(mappedFieldName = BRAND_CODE, columnIndex = null),
            ),
        )

        assertThatThrownBy {
            action.uploadProductInventoryCsv(
                createMultipartReader(
                    csvContent = "$csvHeader\nABC,5",
                    paramsJson = gson.toJson(request),
                ),
            )
        }.isBadRequest("Field mappings is missing a column index")
    }

    @Test
    fun `throws bad request when BRAND_CODE index mapping is missing`() {
        val request = UploadProductInventoryCsvParseRequest(
            fieldMappings = listOf(
                FieldMapping(mappedFieldName = ON_HAND_UNITS, columnIndex = 1),
            ),
        )

        assertThatThrownBy {
            action.uploadProductInventoryCsv(
                createMultipartReader(
                    csvContent = "$csvHeader\nABC,5",
                    paramsJson = gson.toJson(request),
                ),
            )
        }.isBadRequest("Missing index mapping for BRAND_CODE")
    }

    @Test
    fun `throws bad request when ON_HAND_UNITS index mapping is missing`() {
        val request = UploadProductInventoryCsvParseRequest(
            fieldMappings = listOf(
                FieldMapping(mappedFieldName = BRAND_CODE, columnIndex = 0),
            ),
        )

        assertThatThrownBy {
            action.uploadProductInventoryCsv(
                createMultipartReader(
                    csvContent = "$csvHeader\nABC,5",
                    paramsJson = gson.toJson(request),
                ),
            )
        }.isBadRequest("Missing index mapping for ON_HAND_UNITS")
    }

    private fun createMultipartReader(csvContent: String?, paramsJson: String?): MultipartReader {
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
        if (csvContent != null) {
            builder.addFormDataPart(
                "file",
                "inventory.csv",
                csvContent.toRequestBody("text/csv".toMediaType()),
            )
        }
        if (paramsJson != null) {
            builder.addFormDataPart("params", paramsJson)
        }
        val multipartBody = builder.build()
        val buffer = Buffer()
        multipartBody.writeTo(buffer)
        return MultipartReader(buffer, multipartBody.boundary)
    }
}
