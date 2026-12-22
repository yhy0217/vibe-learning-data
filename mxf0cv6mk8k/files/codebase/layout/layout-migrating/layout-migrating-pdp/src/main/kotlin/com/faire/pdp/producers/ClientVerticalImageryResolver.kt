package com.faire.pdp.producers

import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.useragent.UserAgent
import com.faire.pdp.PdpSetting.MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929
import com.faire.settings.Settings

/**
 * Whether the client renders a vertical product's PDP gallery in a 3:4 container. Shared by the monolith's PDP
 * producer and Layout's port of it, so both serve, and assign listing-quality experiments to, the crop shape the
 * client shows.
 *
 * Web is estimated from the same inputs as the web server's viewport estimate, the browser-reported width cookie
 * and then the user agent. Tablet and desktop web always render 3:4. The apps, and web below tablet width, render
 * 3:4 only in the mobile vertical image ratio experiment, which is read without recording assignment because the
 * clients assign it when they show a flagged product.
 */
object ClientVerticalImageryResolver {
    const val CLIENT_WIDTH_COOKIE = "X-IF-CLIENT-WIDTH"

    fun rendersVerticalImagery(
        requestInformation: RequestInformation?,
        sessionData: SessionData,
        settings: Settings,
    ): Boolean {
        if (requestInformation == null) {
            return true
        }
        if (requestInformation.isWeb && !isBelowTabletWidth(requestInformation)) {
            return true
        }
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        return settings.get(retailerSessionData, MOBILE_PDP_VERTICAL_IMAGE_RATIO_260929)
    }

    private fun isBelowTabletWidth(requestInformation: RequestInformation): Boolean {
        val clientWidth = requestInformation.cookies
            .firstOrNull { it.name == CLIENT_WIDTH_COOKIE }
            ?.value
            ?.toIntOrNull()
            ?.takeIf { it > 0 }
        if (clientWidth != null) {
            return clientWidth < TABLET_MIN_WIDTH
        }
        return requestInformation.userAgent?.isPhone() == true
    }

    private fun UserAgent.isPhone(): Boolean =
        getMobileOperatingSystemIfExists() != null &&
            !deviceFamily.equals(IPAD_DEVICE_FAMILY, ignoreCase = true) &&
            value.contains(MOBILE_USER_AGENT_TOKEN)
}

// Must match the web's tablet breakpoint (MIN_WIDTH_BREAKPOINTS.TABLET), where the PDP gallery switches to 3:4.
private const val TABLET_MIN_WIDTH = 768

private const val IPAD_DEVICE_FAMILY = "iPad"
private const val MOBILE_USER_AGENT_TOKEN = "Mobile"
