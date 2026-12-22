package com.faire.misk.logging

import com.faire.core.http.httpHeadersOf
import com.faire.misk.TestEndpointInvoker
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody

internal fun String.asTestResponseJson(): String {
    return """
      {
        "test_parameter": "$this"
      }
    """.trimIndent()
}

internal fun TestEndpointInvoker.invokeJsonPost(
    path: String,
) {
    invoke(
        path,
        headers = httpHeadersOf("Accept" to "application/json"),
        method = "POST",
        requestBody = path.asTestResponseJson().toRequestBody("application/json".toMediaTypeOrNull()),
    )
}
