package com.faire.carts.replication

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.RefreshOrderedBrandsJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.ORDERS)
internal class RefreshCartsOrderedBrandsJobHandler @Inject constructor() : RefreshOrderedBrandsJobHandler()
