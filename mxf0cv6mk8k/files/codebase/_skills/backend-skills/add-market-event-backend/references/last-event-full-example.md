# `LAST_EVENT` — full worked example and field reference

This is the real `LAST_EVENT` block from
`PromotionalEventSettingConfigurationModule.kt` as of the July 2026 cycle. By the time you run
this skill, it will already have been moved into `PAST_EVENTS_LIST` and replaced — read it here
for the exact field shape, not as current state. Use this to make sure you copy **every** field
forward; it's easy to drop a less obvious one (`componentTitlePrefixIconType`,
`preShowEnrolledlayoutElementColors`) when copying by hand.

```kotlin
private val LAST_EVENT = CurrentPromotionalEventResponse(
    event = PromotionalEvent(
        eventType = FAIRE_MARKET_JULY_2026,
        eventName = "Faire Market",
        mainStyle = Style(
            primaryColor2 = "F8F1E9",
            textColor = "333333",
            backgroundColor = "F8F1E9",
            badgeBackgroundColor = "F8F1E9",
            textPrimaryLight = "7D3E1E",
            imageUrl = MARKET_MOBILE_HOMEPAGE_ICON_IMAGE_VALUE.url,
            layoutElementColors = ConfigurableLayoutElementColors(
                mainTextColor = "#FFFFFF",
                descriptionTextColor = "#FFFFFF",
                backgroundColor = "#56160C",
            ),
            marketListlayoutElementColors = ConfigurableLayoutElementColors(
                mainTextColor = "#333333",
                descriptionTextColor = "#333333",
                backgroundColor = "#F7F7F7",
            ),
            preShowEnrolledlayoutElementColors = ConfigurableLayoutElementColors(
                mainTextColor = "#FFFFFF",
                descriptionTextColor = "#FFFFFF",
                backgroundColor = "#154548",
            ),
            componentTitlePrefixIconType = FaireIcon.Type.FAIRE_SUMMER_MARKET,
        ),
        images = Images(
            mobilePreShowBannerIneligibleImage = MARKET_MOBILE_PRESHOW_BANNER_INELIGIBLE_IMAGE_VALUE,
            mobilePreShowBannerEnrolledImage = MARKET_MOBILE_PRESHOW_BANNER_ENROLLED_IMAGE_VALUE,
            mobilePreShowBannerInactiveImage = MARKET_MOBILE_PRESHOW_BANNER_INACTIVE_IMAGE_VALUE,
            mobileHeroBannerImage = MARKET_MOBILE_HERO_BANNER_IMAGE_VALUE,
            mobileInterstitialBannerImage = MARKET_MOBILE_INTERSTITIAL_BANNER_IMAGE_VALUE,
            mobileInsiderBannerTitleIconImage = MARKET_MOBILE_INSIDER_BANNER_TITLEICON_IMAGE_VALUE,
            mobileTransparentTitleIconImage = MARKET_MOBILE_TRANSPARENT_TITLEICON_IMAGE_VALUE,
            mobileHomepageIconImage = MARKET_MOBILE_HOMEPAGE_ICON_IMAGE_VALUE,
            mobileHomepageEnrolledIconImage = MARKET_MOBILE_HOMEPAGE_ENROLLED_ICON_IMAGE_VALUE,
            insiderIconImage = MARKET_INSIDER_ICON_IMAGE_VALUE,
            insiderEnrolledIconImage = MARKET_INSIDER_ENROLLED_ICON_IMAGE_VALUE,
            desktopHomepageIconImage = MARKET_DESKTOP_HOMEPAGE_ICON_IMAGE_VALUE,
            desktopHomepageEnrolledIconImage = MARKET_DESKTOP_HOMEPAGE_ENROLLED_ICON_IMAGE_VALUE,
            desktopHomepageLogoImage = MARKET_DESKTOP_HOMEPAGE_LOGO_IMAGE_VALUE,
            webHomepageFooterIconImage = MARKET_WEB_FOOTER_ICON_IMAGE,
        ),
        onlyStyleHighlightedForPromotionalEvent = false,
        eventGroup = MARKET,
        logoUrl = "$FASTLY_CDN_BASE_URL/e6fd118eaa7817e3b48143594c236da264322e9af572c0096d71678d07cb2d3f.png",
        blogUrl = "https://www.faire.com/blog/events/July-2026-Faire-Market-recap",
    ),
    brandPortalLaunchTime = DateTime(2026, 6, 15, 13, 0, 0, DateTimes.EASTERN_TIMEZONE).getTimestamp(),
    marketListLaunchTime = DateTime(2026, 6, 29, 13, 0, 0, 0, DateTimes.EASTERN_TIMEZONE).getTimestamp(),
    retailerPreShowLaunchTime = DateTime(2026, 7, 13, 13, 0, 0, DateTimes.EASTERN_TIMEZONE).getTimestamp(),
    preComputeHomepageLaunchTime = DateTime(2026, 7, 17, 13, 0, 0, DateTimes.EASTERN_TIMEZONE).getTimestamp(),
    insiderEarlyAccessStartAt = DateTime(2026, 7, 20, 0, 0, 0, DateTimes.EASTERN_TIMEZONE).millis,
    startAt = DateTime(2026, 7, 21, 0, 0, 0, DateTimes.EASTERN_TIMEZONE).millis,
    endAt = DateTime(2026, 7, 23, 23, 59, 59, DateTimes.EASTERN_TIMEZONE).millis,
)
```

## Field-by-field notes

- **`mainStyle`** (`Style`): `primaryColor2`, `textColor`, `backgroundColor`, `badgeBackgroundColor`,
  `textPrimaryLight` are plain hex strings (no `#`). `imageUrl` points at the same constant used in
  `images.mobileHomepageIconImage` — don't invent a separate URL for it. The three
  `*layoutElementColors` blocks (`layoutElementColors`, `marketListlayoutElementColors`,
  `preShowEnrolledlayoutElementColors`) each carry their own 3 hex fields (with `#`) — all three
  blocks must be present, not just the first. `componentTitlePrefixIconType` has historically
  always been `FaireIcon.Type.FAIRE_SUMMER_MARKET` regardless of actual season (this looks like a
  long-standing copy-paste artifact, not a deliberate seasonal choice) — copy it forward as-is
  rather than "fixing" it to match the season, since that would be an undiscussed behavior change.
- **`images`**: 15 named image fields, each referencing a `private val ..._IMAGE_VALUE` constant
  defined above `LAST_EVENT` in the same file. These constants have been reused unchanged across
  every cycle since at least 2024 — copy the same constant references forward unless the caller
  supplied new CDN URLs via `newPalette`, in which case new `private val` constants need to be
  added above `LAST_EVENT` (following the same `MARKET_..._IMAGE_VALUE` naming pattern) and
  referenced here instead.
- **`logoUrl`** and **`blogUrl`** live on `event`, not on the outer response — don't confuse them
  with `images.desktopHomepageLogoImage` (a different, separate logo image reference).
- The 7 outer timestamp fields use `DateTimes.EASTERN_TIMEZONE` consistently; older `PAST_EVENTS_LIST`
  entries use raw `UTC` instead — that's fine for history, but new entries should follow the
  `LAST_EVENT` convention (`DateTimes.EASTERN_TIMEZONE`), not the older `UTC` one.
