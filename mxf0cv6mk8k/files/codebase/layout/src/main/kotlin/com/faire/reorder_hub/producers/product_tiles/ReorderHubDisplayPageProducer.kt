package com.faire.reorder_hub.producers.product_tiles

import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class ReorderHubDisplayPageProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): ComponentDisplayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN
}
