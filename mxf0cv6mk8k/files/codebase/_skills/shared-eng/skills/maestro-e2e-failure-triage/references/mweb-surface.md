# mWeb surface

Some flows run through web pages (mWeb) rendered inside an in-app WebView. When the failed step is on
such a page, Frontend owns the fix. The ticket says so in its title and first line.

## WebView screens per app

Only Retailer's in-app web screen has a container id. The other WebView screens have none.

|             | **Retailer**                                                                                                                                                        | **Brand**                                                                                                                                             |
| ----------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Android** | In-app web screen with container id `WEBVIEW_SCREEN` (`WebViewView`); web signup (`WebSignUpView`, no container id; web element ids such as `signupFirstNameInput`) | Web browser (`WebBrowserView` / `ComposeWebView`, no container id); product editor web view when `ANDROID_BRAND_PRODUCT_EDITOR_WEB_VIEW_260624` is on |
| **iOS**     | In-app web screen with container id `View.webViewScreen` (`InterceptingWebview`); web signup form (embedded `WKWebView`, text selectors)                            | Product editor web view (`ProductEditorWebView`); mobile web browser (`MobileWebBrowser`). No container ids                                           |

Use only this app's row.

## Native vs mWeb

Decide from **this run's failed step**, not from the flow name or an earlier webview step in the same
flow. The surface is **mWeb** when the failed selector is web content rendered inside an in-app
WebView. Use the first signal that applies:

1. The failed step's hierarchy has this app's WebView container id (`WEBVIEW_SCREEN` on Android
   Retailer, `View.webViewScreen` on iOS Retailer) around the target area.
2. The failed step's hierarchy shows a web view node (Android `android.webkit.WebView`, iOS web view
   element) around the target area.
3. The failed step is on one of this app's WebView screens (table above), shown by the YAML step,
   its subflow, or their comments/labels (e.g. `open_webview_signup.yaml`, "web form", "embedded
   web view").
4. Otherwise the surface is **native**.

It is **native** when:

- The flow passes through a WebView and fails on a native screen.
- The WebView never appeared (native navigation into it failed, or the native control that opens it
  is missing).
- The YAML expected a native screen and an unpinned setting sent the run to a WebView instead. The
  YAML / XP coverage is the problem, not the web page.
- The flow crashed. Crash groups are always mobile-owned.

If the signals conflict or the hierarchy is missing, write `unconfirmed: failure surface` and treat
it as native.

## What changes for an mWeb failure

The class still comes from [funnel step 7](funnel.md#7-classify). Only ownership changes:

- **Title:** `[mWeb]` after the app prefix, ending with `— Frontend (mWeb page)`. See
  [Linear ticket](linear-ticket.md#title).
- **Description, first line:** the Frontend owner line. See
  [Linear ticket](linear-ticket.md#section-order).
- **Slack thread reply:** add `Owner: Frontend (mWeb page)`.
- **Logs:** WebView traffic is not in native HTTP logs; use the Datadog link.
- **Suggested fix:** Frontend owns the fix for the mWeb page. Suggest a mobile / YAML change only
  when the problem is in the native WebView container, navigation into it, or how Maestro interacts
  with it, and say that part is mobile-owned.
- **Team:** the ticket still goes to **Mobile E2E**. Do not read or search frontend code.
