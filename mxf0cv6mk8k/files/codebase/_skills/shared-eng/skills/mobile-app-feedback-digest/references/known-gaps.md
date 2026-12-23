# Known gaps

Two sources that sound like they should feed this digest, and why they don't.

## App store reviews

**Faire ingests no App Store or Play Store review data anywhere.** Verified across Snowflake and
Slack. App health is monitored via Embrace, Datadog and Mode; Runway handles submission and phased
rollout; none carry review text. Ratings get discussed manually (the brand app sat at 3.7 iOS / 3.5
Play in 2024) but there is no pipeline.

Adding them needs new plumbing — App Store Connect API and Google Play Developer API, or a vendor
like Appbot/AppFollow, landing in Snowflake. Say this plainly if asked; never substitute in-app
feedback and call it store reviews.

## Salesforce product feedback is brand-voice, not retailer-voice

Salesforce `Product Feedback` (`analytics.salesforce.feedback_c`, `record_type_name_c = 'Product
Feedback'`) was checked directly against production Snowflake on 2026-08-13: of the last 180 days,
14,352 rows carried a brand account token vs. 1 with a retailer token (`FYV Feedback`: 24,075 vs.
2). The text is brand-side — brands describing brand-app or platform problems, where "retailer"
appears only as the third party they're complaining about — so it cannot serve a retailer-app
digest. Retailer voice for this digest lives in the in-app form, Zendesk and Decagon instead.

Don't re-add Salesforce as a source without new evidence that a retailer-side object exists.
