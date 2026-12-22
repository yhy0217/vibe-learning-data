package com.faire.catalogs.product_option_3d_models.service

import com.faire.catalogs.product_option_3d_models.service.ProductOption3dModelsSecretConfigKey.TRIPO_API_KEY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.secret_config_vars.SecretConfigVars
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal class TripoGenerationException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal sealed class TripoTaskResult {
    data class Success(val modelUrl: String) : TripoTaskResult()
    data class Failed(val message: String) : TripoTaskResult()
    data object InProgress : TripoTaskResult()
}

internal object TripoMultiviewApi {
    const val MODEL = "v3.1-20260211"
    const val FACE_LIMIT = 20_000
    const val CREATE_TASK_URL = "https://openapi.tripo3d.ai/v3/generation/multiview-to-model"
    const val TASK_URL_PREFIX = "https://openapi.tripo3d.ai/v3/tasks/"

    fun createTaskRequestJson(views: ValidatedGenerateProductOption3dViews): String {
        val inputs = JsonArray()
        inputs.add(viewInput("front", views.frontImageUrl))
        if (views.leftImageUrl != null) {
            inputs.add(viewInput("left", views.leftImageUrl))
        }
        if (views.backImageUrl != null) {
            inputs.add(viewInput("back", views.backImageUrl))
        }
        if (views.rightImageUrl != null) {
            inputs.add(viewInput("right", views.rightImageUrl))
        }

        val body = JsonObject()
        body.add("inputs", inputs)
        body.addProperty("model", MODEL)
        body.addProperty("texture", true)
        body.addProperty("pbr", true)
        body.addProperty("face_limit", FACE_LIMIT)
        return body.toString()
    }

    fun parseCreateTaskResponse(body: String): String {
        val json = JsonParser.parseString(body).asJsonObject
        val code = json.optionalInt("code")
        if (code != 0) {
            throw TripoGenerationException("Tripo create task failed with code $code")
        }
        val data = json.optionalObject("data")
            ?: throw TripoGenerationException("Tripo create task missing data")
        val taskId = data.optionalString("task_id")
        if (taskId.isNullOrBlank()) {
            throw TripoGenerationException("Tripo create task missing task_id")
        }
        return taskId
    }

    fun parseTaskResult(body: String): TripoTaskResult {
        val json = JsonParser.parseString(body).asJsonObject
        val code = json.optionalInt("code")
        if (code != 0) {
            return TripoTaskResult.Failed("Tripo task failed with code $code")
        }
        val data = json.optionalObject("data")
            ?: return TripoTaskResult.Failed("Tripo task missing data")
        val status = data.optionalString("status")?.lowercase()
        return when (status) {
            "success" -> {
                val modelUrl = data.optionalObject("output")?.optionalString("model_url")
                if (modelUrl.isNullOrBlank()) {
                    TripoTaskResult.Failed("Tripo task missing model_url")
                } else {
                    TripoTaskResult.Success(modelUrl)
                }
            }
            "failed", "cancelled", "canceled", "unknown", "expired" -> {
                TripoTaskResult.Failed("Tripo task status $status")
            }
            else -> TripoTaskResult.InProgress
        }
    }

    private fun viewInput(view: String, url: String): JsonObject {
        val jsonObject = JsonObject()
        jsonObject.addProperty(view, url)
        return jsonObject
    }
}

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class TripoMultiviewClient @Inject internal constructor(
    private val okHttpClient: OkHttpClient,
    private val secretConfigVars: SecretConfigVars,
) {
    fun createMultiviewTask(views: ValidatedGenerateProductOption3dViews): String {
        val request = authorizedRequest(TripoMultiviewApi.CREATE_TASK_URL)
            .post(TripoMultiviewApi.createTaskRequestJson(views).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return execute(request) { body ->
            TripoMultiviewApi.parseCreateTaskResponse(body)
        }
    }

    fun getTask(taskId: String): TripoTaskResult {
        val request = authorizedRequest("${TripoMultiviewApi.TASK_URL_PREFIX}$taskId")
            .get()
            .build()
        return execute(request) { body ->
            TripoMultiviewApi.parseTaskResult(body)
        }
    }

    fun downloadGlb(modelUrl: String, maxBytes: Int): ByteArray {
        val request = Request.Builder()
            .url(modelUrl)
            .get()
            .build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw TripoGenerationException("Tripo GLB download failed with HTTP ${response.code}")
            }
            val source = response.body.source()
            if (source.request(maxBytes.toLong() + 1)) {
                throw TripoGenerationException("Tripo GLB is too large")
            }
            return source.readByteArray()
        }
    }

    private fun authorizedRequest(url: String): Request.Builder {
        val apiKey = secretConfigVars.getSecretOrThrow(TRIPO_API_KEY).unsafelyDecode()
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $apiKey")
    }

    private fun <T> execute(request: Request, parse: (String) -> T): T {
        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                throw TripoGenerationException("Tripo request failed with HTTP ${response.code}")
            }
            return parse(body)
        }
    }
}

private val JSON_MEDIA_TYPE = "application/json".toMediaType()

private fun JsonObject.optionalObject(name: String): JsonObject? {
    val element = get(name)
    return if (element != null && element.isJsonObject) {
        element.asJsonObject
    } else {
        null
    }
}

private fun JsonObject.optionalString(name: String): String? {
    val element = get(name)
    return if (element != null && element.isJsonPrimitive) {
        element.asString
    } else {
        null
    }
}

private fun JsonObject.optionalInt(name: String): Int? {
    val element = get(name)
    return if (element != null && element.isJsonPrimitive && element.asJsonPrimitive.isNumber) {
        element.asInt
    } else {
        null
    }
}
