package com.faire.catalogs.inventory.actions

import com.faire.api.isBadRequest
import com.faire.catalogs.inventory.api.ProductOptionTokenFetcher
import com.faire.catalogs.inventory.endpoint.GetProductInventoryCsvMappingAction
import com.faire.catalogs.inventory.service.CatalogsProductInventoryCsvParser
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.BRAND_CODE
import com.faire.catalogs.proto.GetProductInventoryCsvMappingResponse.FieldName.ON_HAND_UNITS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.mockk
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
internal class GetProductInventoryCsvMappingActionTest {
    private val action = GetProductInventoryCsvMappingAction(CatalogsProductInventoryCsvParser(mockk<ProductOptionTokenFetcher>()))

    @Test
    fun `maps csv upload payload`() {
        val response = action.getProductInventoryCsvMapping(
            createMultipartReader(
                """
                sku,units_on_hand
                12345,8
                """,
            ),
        )

        assertThat(response.fieldMappings.map { it.mappedFieldName }).containsExactly(BRAND_CODE, ON_HAND_UNITS)
    }

    @Test
    fun `throws bad request for empty payload`() {
        assertThatThrownBy {
            action.getProductInventoryCsvMapping(createMultipartReader(""))
        }.isBadRequest("The provided CSV file is empty")
    }

    private fun createMultipartReader(csvContent: String): MultipartReader {
        val multipartBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                "inventory.csv",
                csvContent.trimIndent().toRequestBody("text/csv".toMediaType()),
            )
            .build()

        val buffer = Buffer()
        multipartBody.writeTo(buffer)
        return MultipartReader(buffer, multipartBody.boundary)
    }
}
