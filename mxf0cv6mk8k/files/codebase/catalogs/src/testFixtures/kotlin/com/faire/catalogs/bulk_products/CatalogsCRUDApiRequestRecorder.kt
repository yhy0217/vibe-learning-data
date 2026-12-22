package com.faire.catalogs.bulk_products

import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.CreateProductResponse
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkCreatePrepacksResponse
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksResponse
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductUpdate
import com.faire.proto.products.DeleteProductRequest
import com.faire.proto.products.DeleteProductResponse
import io.mockk.every
import io.mockk.spyk
import kotlin.reflect.KClass

class CatalogsCRUDApiRequestRecorder(
    delegate: CatalogsCRUDApiHelper,
    private val callThrough: Boolean = true,
) {
    private val requests = mutableListOf<Any>()
    private val failures = mutableMapOf<KClass<*>, Failure>()

    val helper: CatalogsCRUDApiHelper = spyk(delegate)

    init {
        every { helper.createProduct(any()) } answers {
            val request = firstArg<CreateProductRequest>()
            record(request)
            if (callThrough) {
                callOriginal()
            } else {
                CreateProductResponse(product = request.product!!.toProduct(Token.generate<PRODUCT>().id))
            }
        }
        every { helper.updateProduct(any()) } answers {
            val request = firstArg<UpdateProductRequest>()
            record(request)
            if (callThrough) {
                callOriginal()
            } else {
                UpdateProductResponse(product = request.product!!.toProduct(request.product!!.token))
            }
        }
        every { helper.deleteProduct(any()) } answers {
            record(firstArg<DeleteProductRequest>())
            if (callThrough) callOriginal() else DeleteProductResponse()
        }
        every { helper.internalBulkCreatePrepacks(any()) } answers {
            val request = firstArg<InternalBulkCreatePrepacksRequest>()
            record(request)
            if (callThrough) {
                callOriginal()
            } else {
                InternalBulkCreatePrepacksResponse(
                    prepacks = request.prepacks.map { it.copy(token = Token.generate<PREPACK>().id) },
                )
            }
        }
        every { helper.internalBulkUpdatePrepacks(any()) } answers {
            val request = firstArg<InternalBulkUpdatePrepacksRequest>()
            record(request)
            if (callThrough) callOriginal() else InternalBulkUpdatePrepacksResponse(prepacks = request.prepacks)
        }
    }

    fun <T : Any> takeRequests(requestType: KClass<T>): List<T> {
        val taken = requests.filter { requestType.isInstance(it) }
        requests.removeAll(taken)
        return taken.map { requestType.java.cast(it) }
    }

    fun <T : Any> throwException(
        requestType: KClass<T>,
        criteria: (T) -> Boolean = { true },
        exception: () -> Throwable,
    ) {
        failures[requestType] = Failure(
            criteria = { request -> criteria(requestType.java.cast(request)) },
            exception = exception,
        )
    }

    private fun record(request: Any) {
        requests += request
        val failure = failures[request::class]
        if (failure != null && failure.criteria(request)) {
            throw failure.exception()
        }
    }

    private fun BrandProductUpdate.toProduct(productToken: String?): Product = Product(
        token = productToken,
        brandToken = brandToken,
        name = name,
        lifecycleState = lifecycleState,
        customizationsV2 = customizationsV2,
    )

    private class Failure(val criteria: (Any) -> Boolean, val exception: () -> Throwable)
}
