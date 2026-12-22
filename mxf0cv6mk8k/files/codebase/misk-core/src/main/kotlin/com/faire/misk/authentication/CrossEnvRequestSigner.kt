package com.faire.misk.authentication

import com.faire.common.SecureComparator
import com.faire.common.filterNotNullValues
import com.faire.common.fromJson
import com.faire.core.http.toUtf8String
import com.faire.secret_config_vars.SecretConfigVars
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.RequestBody
import okio.ByteString.Companion.encodeUtf8
import okio.HashingSink
import okio.blackholeSink
import okio.buffer

@Singleton
class CrossEnvRequestSigner @Inject internal constructor(
    private val gson: Gson,
    private val secretConfigVars: SecretConfigVars,
) {
    fun getRequestSignature(envName: String, request: Request): String {
        return getRequestSignature(envName, request.url, request.body)
    }

    fun getRequestSignature(envName: String, url: HttpUrl, body: RequestBody?): String {
        val rawSecrets = secretConfigVars.getSecretOrThrow(CrossEnvSecretConfigKey.OTHER_ENV_SIGNATURE_SECRETS).unsafelyDecode()
        val secretsByEnv = gson.fromJson<Map<String, String>>(rawSecrets)
        val secret = secretsByEnv[envName] ?: throw IllegalArgumentException("No signing secret for env $envName")

        return computeSignature(url, body, secret)
    }

    fun isSignatureValid(request: Request, signature: String): Boolean {
        val secret = secretConfigVars.getSecretOrThrow(CrossEnvSecretConfigKey.CROSS_ENV_SIGNATURE_SECRET).unsafelyDecode()

        val actualSignature = computeSignature(request.url, request.body, secret)
        return SecureComparator.secureCompare(actualSignature, signature)
    }

    private fun computeSignature(url: HttpUrl, body: RequestBody?, secret: String): String {
        if (secret.isEmpty()) {
            throw IllegalStateException("Signing secret cannot be empty string!")
        }

        val path = url.encodedPath.toByteArray()

        val queryParamMap = url.queryParameterNames
            .associateWith { url.queryParameter(it) }
            .filterNotNullValues()
        val sortedQueryString = queryParamMap.asSequence()
            .sortedBy { it.key }
            .map { "${it.key}=${it.value}" }
            .joinToString(separator = "&")
            .toByteArray()

        val body = body?.toUtf8String()

        val digester = HashingSink.hmacSha256(blackholeSink(), secret.encodeUtf8())
        digester.buffer().use { buffer ->
            buffer.write(path)
            buffer.write(sortedQueryString)
            if (body != null) {
                buffer.write(body.toByteArray())
            }
        }

        return "sha256=${digester.hash.hex()}"
    }

    companion object {
        const val HEADER_NAME = "X-FAIRE-CROSS-ENV-SIGNATURE"
    }
}
