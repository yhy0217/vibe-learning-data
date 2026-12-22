package com.faire.brand.seams

import com.faire.common.Token
import com.faire.common.TokenType.BRAND

interface BrandPageHeaderSettingsFetcher {
    /**
     * The brand's custom header settings, or null when the brand has none or has them switched off.
     *
     * Semantics to reproduce:
     * - A settings row with `enabled = false` is the same as no row: return null.
     * - The profile and banner images are looked up by their image tokens. A token that no longer resolves to an
     *   image yields a null image, not an error, and the other image and the color are still returned.
     * - Do NOT substitute the brand's own `profileImage` / `bannerImage` for a missing image. The caller (the header
     *   settings producer) applies that fallback per image, so an implementation that applied it too would hide the
     *   miss from the caller.
     */
    fun findEnabledHeaderSettings(brandToken: Token<BRAND>): BrandPageHeaderSettings?
}
