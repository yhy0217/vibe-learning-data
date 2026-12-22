package com.faire.shipping.documents

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.common.toInputStream
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.localization.LocaleKey
import com.faire.proto.data.BasicUser
import com.faire.proto.data.Image
import com.faire.proto.data.User
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.GetShipmentDocumentsResponse
import com.faire.proto.shipping.ShipmentDocument
import com.faire.proto.shipping.UploadShipmentDocumentBatchRequest
import com.faire.proto.shipping.UploadShipmentDocumentBatchResponse
import com.faire.shipping.documents.actions.GetShippingDocumentsAction
import com.faire.shipping.documents.actions.UploadShippingDocumentsAction
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.MultipartReader
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.InputStream

private const val TEST_FILE_CONTENT = "Test file content"
private const val TEST_FILE_NAME = "document.pdf"
private val TEST_MEDIA_TYPE = "application/pdf".toMediaType()
private val TEST_DOCUMENT_TYPE = ShipmentDocument.Type.CERTIFICATE_OF_ORIGIN

/**
 * Test utilities for shipping document tests.
 */
@Singleton
internal class ShippingDocumentTestUtils @Inject constructor(
    private val getShippingDocumentsAction: GetShippingDocumentsAction,
    private val uploadShippingDocumentsAction: UploadShippingDocumentsAction,
    private val gson: Gson,
    private val actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider,
) {
    fun uploadSingleDocument(brandOrderToken: Token<BRAND_ORDER>): UploadShipmentDocumentBatchResponse {
        return uploadShipmentDocumentBatch(
            brandOrderToken = brandOrderToken,
            documentTypes = mapOf(TEST_FILE_NAME to TEST_DOCUMENT_TYPE),
            documentStreams = listOf(TEST_FILE_CONTENT.toInputStream()),
            documentNames = listOf(TEST_FILE_NAME),
            documentMediaTypes = listOf(TEST_MEDIA_TYPE),
        )
    }

    fun uploadShipmentDocumentBatch(
        brandOrderToken: Token<BRAND_ORDER>,
        documentNames: List<String>,
        documentTypes: Map<String, ShipmentDocument.Type>,
        documentStreams: List<InputStream>,
        documentMediaTypes: List<MediaType>,
    ): UploadShipmentDocumentBatchResponse {
        val multipartReader = createMultipartReader(
            documentStreams = documentStreams,
            documentNames = documentNames,
            documentMediaTypes = documentMediaTypes,
            brandOrderToken = brandOrderToken,
            documentTypes = documentTypes,
        )

        // Drive the action inside a real Misk action scope (as a request would) so its
        // MigratingEntityRouter.route(...) call can resolve the action-scoped DatabaseSelector.
        return actionScopedRequestInformationProvider.enteringActionScope {
            uploadShippingDocumentsAction.uploadShippingDocuments(multipartReader)
        }
    }

    fun getShipmentDocuments(brandOrderToken: Token<BRAND_ORDER>): GetShipmentDocumentsResponse {
        return actionScopedRequestInformationProvider.enteringActionScope {
            getShippingDocumentsAction.getShippingDocuments(brandOrderToken)
        }
    }

    fun createBrandUserBasicUser(brandToken: Token<BRAND>): BasicUser {
        return BasicUser(
            type = User.Type.BRAND_USER,
            token = Token.generate<USER>().id,
            brandToken = brandToken.id,
            firstName = "Brand",
            lastName = "Owner",
            emailAddress = "brandowner@faire.com",
            localeKey = LocaleKey.ENGLISH.toProto(),
            active = true,
            blacklisted = false,
            isEmployee = false,
            roles = listOf(UserRole.MAKER),
            profileImage = Image(
                token = Token.generate<IMAGE>().id,
                url = "https://cdn.faire.com/profile.png",
            ),
        )
    }

    private fun createMultipartReader(
        documentStreams: List<InputStream>,
        documentNames: List<String>,
        documentMediaTypes: List<MediaType>,
        brandOrderToken: Token<BRAND_ORDER>,
        documentTypes: Map<String, ShipmentDocument.Type>,
    ): MultipartReader {
        require(documentStreams.size == documentNames.size && documentStreams.size == documentMediaTypes.size) {
            "Must specify the same number of streams (${documentStreams.size}) as names (${documentNames.size}) and as " +
                "document media types (${documentMediaTypes.size})"
        }

        val request = UploadShipmentDocumentBatchRequest(
            brandOrderToken = brandOrderToken.id,
            documentTypes = documentTypes,
        )

        val multipartBodyBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("params", gson.toJson(request))

        for ((i, inputStream) in documentStreams.withIndex()) {
            val fileBytes = inputStream.readBytes()
            val requestBody = fileBytes.toRequestBody(documentMediaTypes[i])
            multipartBodyBuilder.addFormDataPart("files", documentNames[i], requestBody)
        }

        val multipartBody = multipartBodyBuilder.build()
        val buffer = Buffer()
        multipartBody.writeTo(buffer)

        return MultipartReader(buffer, multipartBody.boundary)
    }
}
