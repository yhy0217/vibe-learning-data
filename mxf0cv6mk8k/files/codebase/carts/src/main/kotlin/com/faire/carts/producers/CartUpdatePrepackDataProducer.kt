package com.faire.carts.producers

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.persistence.DbProductCollection
import com.faire.carts.persistence.ProductCollectionQueries
import com.faire.carts.persistence.ProductPrepackSettingsQueries
import com.faire.common.mapToSet
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartUpdatePrepackDataProducer @Inject internal constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        context: CartUpdateContext,
        cartItemsToModify: List<UpdateRequestCartItem>,
        productData: CartUpdateProductData,
    ): CartUpdatePrepackData {
        if (context.isForBrandInvoice) {
            return CartUpdatePrepackData(
                prepacks = listOf(),
                enableOpenSizingForUnpublishedPrePacksByProductToken = mapOf(),
            )
        }

        val productOptionTokenToProductOption = productData.productOptionTokenToProductOption
        return transactor.callPrimaryReadOnly { session ->
            val prepacks = ProductCollectionQueries
                .findPrePacksByProductOptionTokens(
                    session = session,
                    productOptionTokens = productOptionTokenToProductOption.values.map { it.token },
                    publishedOnly = false,
                )
                .filter { it.state == ProductCollection.State.PUBLISHED || it.state == ProductCollection.State.DRAFT }
                .map { it.toCartUpdatePrepack() }

            val addedUnsellableOnlyProductTokens = prepacks
                .addedUnsellableOnlyCartItems(cartItemsToModify)
                .mapToSet { productOptionTokenToProductOption.getValue(it.productOptionToken).productToken }

            CartUpdatePrepackData(
                prepacks = prepacks,
                enableOpenSizingForUnpublishedPrePacksByProductToken = ProductPrepackSettingsQueries
                    .findByProductTokens(session, addedUnsellableOnlyProductTokens)
                    .associate { it.productToken to it.enableOpenSizingForUnpublishedPrePacks },
            )
        }
    }

    private fun DbProductCollection.toCartUpdatePrepack(): CartUpdatePrepack {
        val isPublished = state == ProductCollection.State.PUBLISHED
        return CartUpdatePrepack(
            token = token,
            isPublished = isPublished,
            isSellable = isPublished && isSellable(),
            description = description,
            activeItems = getActiveItems().map { item ->
                CartUpdatePrepackItem(
                    productOptionToken = item.productOptionToken!!,
                    quantity = item.quantity,
                    isProductOptionPublished = item.productOption?.isPublished == true,
                )
            },
        )
    }
}
