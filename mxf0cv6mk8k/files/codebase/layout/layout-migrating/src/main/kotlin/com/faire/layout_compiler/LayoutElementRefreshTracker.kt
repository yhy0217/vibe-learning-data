package com.faire.layout_compiler

import com.faire.proto.data.LayoutElement
import org.joda.time.DateTime

/**
 * Stores or retrieves the layout element refresh time for a given [identifier] and [displayPage].
 */
interface LayoutElementRefreshTracker {
    fun storeRefreshDate(identifier: String, displayPage: LayoutElement.DisplayPage)

    fun getRefreshDate(identifier: String, displayPage: LayoutElement.DisplayPage): DateTime?
}
