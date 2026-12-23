# Prompt Table Test Case Suggestions (WIP)

Use this as the feature-level prompt table reference when generating E2E test specs.

Primary source:
`DEFAULT - Rethinking Test Specs (Trial Template)` -> `View of Test Spec Prompts DB`.

## How to Use This Reference

1. Read PRD/FRD/EDD, **`tasks.md`**, and `acceptance-criteria.md` first.
2. **Every run:** complete **`references/cross-repo-grounding.md`** (mandatory **`frontend`** pass,
   including **Prompt-table applicability**) before locking the grid—not only when the FRD says “UI.”
3. Walk **every** category **§1–§12** below in order—**no row may be omitted** from the
   **`## Scope and Sources`** prompt-table summary.
4. For **each** category, assign exactly one **outcome**:
   - **`scenario`** — ship at least one concrete **`### Scenario`** in **`## Test Plan`** tied to
     this category before you finish.
   - **`N/A (grounded)`** — does not apply; give a **short rationale** grounded in FRD/EDD/tasks
     **and**, when this category has a **frontend** column in the applicability table, what you
     checked or why `frontend` was unavailable.
   - **`Deferred`** — blocked for this pass only; say **what blocks** and what would unblock (use
     sparingly).
5. When outcomes are **`scenario`**, list the **`S#`** scenario ids in the Scope grid **before
   returning** (after Test Plan ids exist).

## Forced grid rule (required)

- **All 12 categories** appear in Scope—never “skipped.”
- **`scenario`** is mandatory whenever specs **or** grounded **`frontend`** inspection shows the
  category **does** apply to this change (including **logged-out** when the route/surface is
  reachable without a retailer session).
- Use **`N/A (grounded)`** only when you can **cite** specs or code inspection showing non-applicability
  (e.g. authenticated-only route with no logged-out entry—after checking route guards/config).

Use the following information to decide outcomes:

- **PRD:** Users, scope, risks, dependencies.
- **FRD:** Platforms, actors, requirements, Gherkin-style coverage.
- **EDD:** Flags, technical behavior, analytics contracts, emails, money flows.
- **`tasks.md`:** Settings and experiments (pairs with category **2** and **4**).
- **`references/cross-repo-grounding.md`:** How each category maps to **frontend** signals (auth,
  platforms, flags, analytics, a11y, errors, etc.).

## Prompt Categories from Test Spec Prompts DB

### 1) International & Localization

Reference:
`https://www.notion.so/International-Localization-3412efb5c25a81348f93c7011b4e8b4a?pvs=21`

Suggestions:

- Test surfaces/emails in different languages.
- Try different countries/currencies/addresses/phone numbers.
- Check LQA criteria doc: `/d4068fb81c2545779fea3174c5eed69f?pvs=25`.

### 2) Control vs. Treatment

Reference:
`https://www.notion.so/Control-vs-Treatment-3412efb5c25a81c9a542cad177e40d77?pvs=21`

Suggestions:

- Test all possible setting values.
- If experiment-driven, clarify audience/criteria/conditions for bucketing.
- Cover bucketing actions in FE and BE.
- Cover user segments not included in the experiment.

### 3) Different Platforms

Reference:
`https://www.notion.so/Different-Platforms-3412efb5c25a81b1bed8ecf5f8cc841e?pvs=21`

Suggestions:

- Desktop vs mobile; web vs native.
- If iOS exists, consider iPad.
- Screen sizes, rotation, split views (iPad).
- Include small mobile stress checks (320-360px).
- Supported browsers/dimensions doc: `/dc2369adb63d46cd99a0d80224823343?pvs=25`.

### 4) Intersecting Features/XPs

Reference:
`https://www.notion.so/Intersecting-Features-XPs-3412efb5c25a81959327c421e18973d6?pvs=21`

Suggestions:

- If touching market surfaces, verify market experience is unaffected.
- If affecting Insider benefits/logic, consult `/8b5d9d0c9aec491084562edc3e32ce0d?pvs=25`.
- Consider ongoing feature work/experiments to test alongside.

### 5) Multi-User/Multi-brand Testing

Reference:
`https://www.notion.so/Multi-User-Multi-brand-Testing-3412efb5c25a8156b2d8ce3f3ca6d59c?pvs=21`

Suggestions:

- Test critical flows for sub-users (brand + retailer).
- If behavior differs from owner, verify permission differences.
- Retailer setup doc: `/88a362480ea248658397f0fbfcff184f?pvs=25`.
- Brand setup doc: `/18790dd85888493e89d4adf1099ced46?pvs=25`.
- Multi-brand switching behavior; setup guide:
  `https://www.notion.so/Multi-Brand-Testing-Guide-1ab2efb5c25a804b824ec65793c5b056?pvs=21`.

### 6) Analytics

Reference:
`https://www.notion.so/Analytics-3412efb5c25a8132b160fef5f1ab0fb0?pvs=21`

Suggestions:

- Verify events fire on correct triggers.
- Verify event payload/data is stored correctly.

### 7) Logged-out retailer Users

Reference:
`https://www.notion.so/Logged-out-retailer-Users-3412efb5c25a81eca11df5536d244c7d?pvs=21`

Suggestions:

- If surface is accessible logged-out, test the logged-out experience.
- For new links/images/page types:
  - unique alt tags
  - links use `<a>` rather than buttons
  - pre-rendering/caching works on new pages
- Consider testing in a social browser.
- More info: `/f44ca8fc4eb8475f994a097cd97b6725?pvs=25`.

### 8) Backwards Compatibility

Reference:
`https://www.notion.so/Backwards-Compatibility-3412efb5c25a8141bbccd21064ca4ffa?pvs=21`

Suggestions:

- Ensure existing historical data remains valid.
- Examples: old invoices still charge; old orders still fulfill.

### 9) Error Handling

Reference:
`https://www.notion.so/Error-Handling-3412efb5c25a813993eee3fff66ab696?pvs=21`

Suggestions:

- Consider SQL validators: `/1c27f7c63489489dacdd9b3f2cc9431e?pvs=25`.
- Test handling for different error types.
- Example checks:
  - shipping dates/times fallback when UPS unavailable
  - brand app image upload behavior without camera permission

### 10) Emails & Notifications

Reference:
`https://www.notion.so/Emails-Notifications-3412efb5c25a81379bf0e8d99c13f4a2?pvs=21`

Suggestions:

- Test emails end-to-end.
- Verify Braze audience/content correctness.
- Verify bucketing correctness vs feature experience.
- Cover push notifications (native).
- Cover portal notifications and dismissible banners.

### 11) Accessibility Testing

Reference:
`https://www.notion.so/Accessibility-Testing-3412efb5c25a818689c2f35039917fcb?pvs=21`

Suggestions:

- Keyboard accessibility for all touched features.
- Focus is visible and not trapped.
- Test with Mac VoiceOver.
- iOS examples doc: `/2bbe7aea737c4dbe9b93329c38112aec?pvs=25`.

### 12) Money-related features

Reference:
`https://www.notion.so/Money-related-features-3412efb5c25a81ec8ac2fc9d626e2b19?pvs=21`

Suggestions:

- Criteria doc: `/ea68673c41bc44d090ca5f15218851b7?pvs=25`.
- Ensure payment events map to financial event logs with expected fields.
- If calculator/receipt is affected, verify calculations are correct and repeatable.

## Output expectations for skill authors

- The Scope prompt-table summary **always** has **12 rows** (categories **1–12** in order).
- Every row has one outcome: **`scenario`**, **`N/A (grounded)`**, or **`Deferred`**—never blank.
- **`scenario`** rows map to real **`S#`** scenarios in **`## Test Plan`** before the spec is returned.
- Prefer **`N/A (grounded)`** over vague omission when a category truly does not apply.
