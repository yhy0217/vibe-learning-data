package com.faire.carts

import com.faire.catalogs.products.getProductOptionsByProduct
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsConstructedProductLoader @Inject constructor(
    private val serviceEventFixture: ServiceEventFixture,
) : ReplicationBasedProductBuilder.ConstructedProductLoader {
    override fun loadProduct(productToken: Token<PRODUCT>): Product {
        return Product(
            token = productToken.id,
            options = serviceEventFixture.getProductOptionsByProduct(productToken).map { productOptionEvent ->
                ProductOption(
                    token = productOptionEvent.token.id,
                    name = productOptionEvent.name,
                )
            },
        )
    }
}
