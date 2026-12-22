package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionRelocalizationClient.ProductResponse
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.FlareProductDescriptionRelocalizationClient.ProductResponseDeserializer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.http.safeExecute
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flare.message.FlareMessages
import com.faire.flare.proto.client.CreateSessionAndInputS2SRequest
import com.faire.flare.proto.client.FlareS2SServiceClient
import com.faire.flare.proto.client.PollInputS2SRequest
import com.faire.flare.proto.shared.FlareAppIdentifier
import com.faire.flare.user.EntityToken
import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import com.google.gson.reflect.TypeToken
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.lang.reflect.Type

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)
private const val POLL_TIMEOUT_MILLIS = 60_000

private val GSON: Gson = GsonBuilder()
    .disableHtmlEscaping()
    .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
    .registerTypeAdapter(ProductResponse::class.java, ProductResponseDeserializer())
    .create()

private val PRODUCT_RESPONSE_LIST_TYPE: Type =
    TypeToken.getParameterized(List::class.java, ProductResponse::class.java).type

class FlareProductDescriptionRelocalizationException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class FlareProductDescriptionRelocalizationClient @Inject internal constructor(
    private val flareS2SServiceClient: FlareS2SServiceClient,
) {

    fun relocalize(
        brandToken: Token<BRAND>,
        brandName: String,
        brandDescription: String,
        products: List<Request.ProductEntry>,
    ): List<ProductResponse> {
        val request = Request(
            brandName = brandName,
            brandDescription = brandDescription,
            products = products,
        )
        val outputContent = callFlareApp(brandToken, request)

        return parseFlareResponse(outputContent)
    }

    private fun callFlareApp(brandToken: Token<BRAND>, request: Request): String {
        val createResponse = flareS2SServiceClient.CreateSessionAndInput()
            .safeExecute(
                request = CreateSessionAndInputS2SRequest(
                    identifier = FlareAppIdentifier.PRODUCT_DESCRIPTION_RELOCALIZATION,
                    user = EntityToken.BrandToken(brandToken).toProto(),
                    message = FlareMessages.user(GSON.toJson(request)),
                ),
                defaultResponse = { _, throwable ->
                    logger.error(throwable) { "Failed to create FLARE session for product description relocalization" }
                    throw FlareProductDescriptionRelocalizationException(
                        "Failed to create FLARE session for product description relocalization",
                        cause = throwable,
                    )
                },
            )

        val inputToken = createResponse.input?.token
            ?: throw FlareProductDescriptionRelocalizationException(
                "FLARE CreateSessionAndInput returned no input token for product description relocalization",
            )

        val pollResponse = flareS2SServiceClient.PollInput()
            .safeExecute(
                request = PollInputS2SRequest(
                    flareAppInputToken = inputToken,
                    timeoutMillis = POLL_TIMEOUT_MILLIS,
                ),
                defaultResponse = { _, throwable ->
                    throw FlareProductDescriptionRelocalizationException(
                        "Failed to poll FLARE input for product description relocalization",
                        cause = throwable,
                    )
                },
            )

        val outputContent = pollResponse.result?.output?.content
            ?: throw FlareProductDescriptionRelocalizationException(
                "FLARE PollInput returned no output content for product description relocalization",
            )

        return outputContent.messages
            .asSequence()
            .flatMap { it.parts }
            .mapNotNull { it.textPart?.text }
            .joinToString("")
            .ifBlank {
                throw FlareProductDescriptionRelocalizationException(
                    "FLARE PollInput returned blank text content for product description relocalization",
                )
            }
    }

    private fun parseFlareResponse(outputContent: String): List<ProductResponse> {
        val jsonElement = try {
            JsonParser.parseString(outputContent)
        } catch (e: JsonSyntaxException) {
            throw FlareProductDescriptionRelocalizationException(
                "Failed to parse FLARE response for product description relocalization: $outputContent",
                cause = e,
            )
        } ?: throw FlareProductDescriptionRelocalizationException(
            "FLARE response was null for product description relocalization",
        )

        val errorResponse = tryToParseErrorResponse(jsonElement)
        if (errorResponse != null) {
            throw FlareProductDescriptionRelocalizationException(
                "FLARE error response for product description relocalization: $errorResponse",
            )
        }

        return tryToParseSuccessResponse(jsonElement)
            ?: throw FlareProductDescriptionRelocalizationException(
                "Unexpected FLARE response format for product description relocalization: $outputContent",
            )
    }

    private fun tryToParseErrorResponse(jsonElement: JsonElement): ErrorResponse? {
        if (!jsonElement.isJsonObject) {
            return null
        }

        val jsonObject = jsonElement.asJsonObject

        if (jsonObject.has("message") && !jsonObject.has("product_token")) {
            return try {
                GSON.fromJson(jsonElement, ErrorResponse::class.java)
            } catch (e: Exception) {
                null
            }
        }

        return null
    }

    private fun tryToParseSuccessResponse(jsonElement: JsonElement): List<ProductResponse>? {
        if (!jsonElement.isJsonObject) {
            return null
        }

        val results = jsonElement.asJsonObject.get("results")?.takeIf { it.isJsonArray } ?: return null

        return GSON.fromJson(results, PRODUCT_RESPONSE_LIST_TYPE)
    }

    data class Request(
        val brandName: String,
        val brandDescription: String,
        val products: List<ProductEntry>,
        val isRealtime: Boolean = true,
    ) {
        init {
            require(brandName.isNotBlank()) { "brand_name must not be empty" }
            require(brandDescription.isNotBlank()) { "brand_description must not be empty" }
            require(products.isNotEmpty()) { "products must not be empty" }
        }

        data class ProductEntry(
            val productToken: String,
            val targetLocale: String,
            val canonicalDescription: String,
            val originalProductName: String,
            val originalProductDescription: String,
            val examples: List<Example>,
        ) {
            init {
                require(targetLocale.isNotBlank()) { "target_locale must not be empty" }
                require(examples.size >= 2) { "examples must have at least 2 elements" }
            }

            data class Example(
                val canonical: String? = null,
                val localized: String? = null,
            )
        }
    }

    sealed interface ProductResponse {
        val productToken: String

        data class Success(
            override val productToken: String,
            val response: RelocalizedDescription,
        ) : ProductResponse {
            data class RelocalizedDescription(
                val localizedDescription: String,
            )
        }

        data class Error(
            override val productToken: String,
            val error: String,
            val detail: String,
            val raw: String,
        ) : ProductResponse
    }

    data class ErrorResponse(
        val message: String,
        val success: Boolean = false,
        val error: String? = null,
    )

    class ProductResponseDeserializer : JsonDeserializer<ProductResponse> {
        override fun deserialize(
            json: JsonElement,
            typeOfT: Type,
            context: JsonDeserializationContext,
        ): ProductResponse {
            val success = json.asJsonObject.get("success")?.asBoolean ?: false
            return if (success) {
                context.deserialize(json, ProductResponse.Success::class.java)
            } else {
                context.deserialize(json, ProductResponse.Error::class.java)
            }
        }
    }
}
