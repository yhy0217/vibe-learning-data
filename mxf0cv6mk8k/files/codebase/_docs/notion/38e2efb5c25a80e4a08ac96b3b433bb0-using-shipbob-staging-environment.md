# Using ShipBob Staging Environment

- **URL**: https://app.notion.com/p/38e2efb5c25a80e4a08ac96b3b433bb0?pvs=204
- **Path**: Pillars / Value Pillar Hub / Fulfillment Hub / Fulfillment Hub Unfiled Docs / ShipBob Hub
- **Last Edited**: 2026-12-21T17:31:25.035Z

---

Here is the result of "fetch" for the Page with URL https://app.notion.com/p/38e2efb5c25a80e4a08ac96b3b433bb0 as of 2026-12-21T17:31:25.072Z:
<page url="https://app.notion.com/p/38e2efb5c25a80e4a08ac96b3b433bb0" icon="🚢">
<ancestor-path></ancestor-path>
<properties>
{"title":"Using ShipBob Staging Environment"}
</properties>
<iconMetadata>{"type":"emoji","emoji":"🚢"}</iconMetadata>
<content>
Here is a walkthrough on setting up a ShipBob subaccount, syncing a Faire brand with ShipBob, and setting inventory ourselves! Since it takes \~30min for the ShipBob inventory changes to reflect on Faire, the demo shows how you can use Admin to trigger the event to update the inventory immediately.

<video source="notion-file-block://38f2efb5-c25a-80ab-86be-c62300b91e72/fed53bde-ec9f-470e-8160-b2cf1091a657?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=Shipbob.mp4" />

<p />

## Steps to set inventory through ShipBob staging:

### Prerequisites

Before you start, make sure you have:

- A <b>staging brand token</b> (<code>b_token</code>) for a <b>Faire Source brand</b> from [www.staging.faire.dev/admin2](http://www.staging.faire.dev/admin2)
- Access to [Fulfillment Admin Tools](https://www.staging.faire.dev/admin2/fulfillment-tools) on staging
- Access to the [ShipBob sandbox](https://webstage.shipbob.dev/app/merchant/#/dashboard) (Request from <code>#pod-fulfillment</code> to make an account)
- The brand has <b>products published</b> on staging (needed for product sync)

### Step 1: Create or switch to a ShipBob subaccount for your brand

1. Go to the [ShipBob sandbox](https://webstage.shipbob.dev/app/merchant/#/dashboard) and sign in.
2. Either:
   - <b>Create a new subaccount</b> under the main Faire account (<code>Settings</code> → <code>Manage Subaccounts</code> → <code>Create Subaccount</code>)
     <image source="notion-file-block://3912efb5-c25a-8012-9f43-d542b623b7c2/7a857d96-65d8-4593-9e8f-f4ab375c867d?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />

     <image source="notion-file-block://3912efb5-c25a-8035-a3fe-db6d23159835/aff77c00-ed4f-453e-bcb2-6c2445c7f6b4?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
   - When creating a subaccount, make sure you use the same email and brand name for <code>Account Email ID</code> and <code>Business Name</code> respectively. For example:

   <p />

   <image source="notion-file-block://3912efb5-c25a-8070-aa1d-de97ba44da3f/987631e5-a8a7-413c-8229-83da38d3cf90?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />

   <image source="notion-file-block://3912efb5-c25a-80c6-b60b-c943cde3bf0e/3ed5b590-7339-4971-bd09-b00c947c2633?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
3. Confirm you are on the <b>brand subaccount </b>in the top left, not the primary Faire account. The subaccount you are on determines where synced products and inventory land.
   <image source="notion-file-block://3912efb5-c25a-8092-aad8-dc7482dfa985/45fe843b-7c21-4fb8-8296-c2485be4001f?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />

### Step 2: Onboard the Faire brand via OAuth

1. In [www.staging.faire.dev/admin2](http://www.staging.faire.dev/admin2), copy the brand token you want to test with.
2. Open [Fulfillment Admin Tools](https://www.staging.faire.dev/admin2/fulfillment-tools).
3. In <b>ShipBob Brand Onboarding</b>, paste the brand token and click to <b>fetch an OAuth URL</b>. Copy the URL.
   <image source="notion-file-block://3912efb5-c25a-8039-b032-c19364064eaf/1af5f157-ff9c-459d-95d1-283f593f6e9d?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
4. Open this URL in Incognito and log into the subaccount. <i><b><u>Make sure you are using your subaccount email and password you set!</u></b></i>
   <image source="notion-file-block://3912efb5-c25a-804f-8283-e55174470311/62c844ed-9364-45b2-8d1d-eb5c4273976b?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
5. On the ShipBob OAuth screen:
   - Confirm the email in the top left corner is your subaccount email and the channel name is <b><code>Faire</code></b>.
   - Scroll down and click <b>Allow & Install</b>.
6. You should be redirected back to the Faire brand portal. OAuth is complete.

### Step 3: Configure webhooks and sync settings

1. Back in [Fulfillment Admin Tools](https://www.staging.faire.dev/admin2/fulfillment-tools), paste the brand token into the <b>Configure Webhooks</b> tool and run it.
2. In <b>Fulfillment Syncs</b>, paste the same brand token and Update:
   - <b>Product Sync</b> is ON (enabled automatically after OAuth)
   - <b>Inventory Sync</b> is ON
   - Recommended to turn all sync ON

   <image source="notion-file-block://3912efb5-c25a-8048-b247-f1357a7f48d3/5c2ea16c-f9d2-4182-b6c2-2bfd9dc489bd?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
3. Wait for products to sync to ShipBob (\~5 minutes). Confirm they appear in the ShipBob sandbox under <b>Inventory</b> → <b>Products</b>.

### Step 4: Set inventory in ShipBob

In production, inventory is set when a WRO is received at the warehouse. In <b>staging</b>, you can simulate this yourself by creating a receiving order and running it through the ShipBob simulation terminal.

<callout icon="📌" color="blue_bg">
If you run into issues, post in <b>#ext-shipbob-faire-tech</b> with your subaccount name, product/inventory IDs, and desired quantities — they can set on-hand inventory manually.
</callout>

<ol>
<li>
In ShipBob, go to <b>Receiving</b> → <b>Receiving Orders</b>.

<image source="notion-file-block://3912efb5-c25a-8046-99b0-fcc85c11445a/a0b15205-0a78-4edf-8ede-cdeba993af52?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
<li>
Click <b>Send Inventory</b> in the top right to create a simulated WRO.

<image source="notion-file-block://3912efb5-c25a-8040-bfab-de2a348fa537/b57179dc-8e44-4dae-814f-adb76ef729bf?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
<li>
Complete the receiving order wizard:

- <b>Step 1:</b> Select any warehouse to ship to.
- <b>Step 2:</b> Search by product name or inventory ID, then enter the <b>Quantity To Send</b>.
- <b>Step 3:</b> For how inventory arrives at the fulfillment center, choose <b>Floor loaded container</b>.
- <b>Step 4:</b> Click <b>Save & Continue</b>.
- <b>Step 5:</b> Set the estimated arrival date to today (the exact date does not matter).
- Click <b>Submit Receiving Order</b>.

<image source="notion-file-block://3912efb5-c25a-80b8-91b3-c77b2c40192f/88ed5050-cad8-4448-b304-6d90ef492b94?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
<li>
Open the <b>Simulations</b> terminal by pressing <b>Ctrl + M</b>.

<image source="notion-file-block://3912efb5-c25a-8087-8ce1-d2332758cd5f/0f11f49b-81f2-47f4-8a4c-942e5ab6f30c?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
<li>
Run <code>/receive-wro</code> and enter the <b>WRO #</b> shown under <b>Summary</b>.

<image source="notion-file-block://3912efb5-c25a-8058-b2f7-e94fbc30cc62/a7cf418e-d4d6-4b28-a260-c5f24a0c45bb?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
<li>
When prompted for <b>Available Stages</b>, press <b>Enter</b> to run all stages and complete the full receive workflow. 
</li>
<li>
When prompted for <b>Receiving Mode</b>, select “Receive expected quantities”:

<image source="notion-file-block://3912efb5-c25a-80e2-8922-d251356eaeea/976adf04-bcdd-4fac-a2ef-3903d262a444?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
<li>
When prompted for <b>Stow Tag Split</b>, press Enter to continue:

<image source="notion-file-block://3912efb5-c25a-80b6-a7f2-ce362b04248e/3701cfa0-cd36-4566-a848-aab16925ed3d?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
<li>
When prompted for <b>Stow Mode</b>, press Stow all items:

<image source="notion-file-block://3912efb5-c25a-8028-bdc3-df0a34599759/069e7369-3ebb-43ad-993c-5b026ee5df45?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
<li>
Once you see “Workflow completed”, inventory should now be updated in ShipBob, and eventually in \~30minutes on Faire. See Step 5 to speed up this sync.

<image source="notion-file-block://3912efb5-c25a-8050-b061-c25aed945d72/20ceaa50-72c6-448e-9e8b-16c31c72ba4b?space_id=2aba138a-237c-46f5-a910-227f0a7dc570&name=image.png" />
</li>
</ol>

### Step 5: Trigger inventory sync immediately (don't wait 30 minutes)

Faire polls ShipBob for inventory every <b>30 minutes</b> via <code>FulfillmentSyncInventoryTask</code>. To see changes right away instead of waiting:

<ol>
<li>
Go to [Faire Admin Tasks ](https://www.staging.faire.dev/admin2/eng/tasks)on staging and pre-release.
</li>
<li>
Use the Admin tool shown in the video to <b>trigger an inventory sync</b> for your brand (e.g. add <code>FulfillmentSyncInventoryTask</code> in “Task class name” and <code>shipping-worker</code> in “Service name”. Then click <b>Run Task.</b>
</li>
<li>
Repeat this for [https://www.prerelease.faire.dev/admin2/eng/tasks](https://www.prerelease.faire.dev/admin2/eng/tasks) 
</li>
</ol>

### Step 6: Verify inventory on Faire

1. Impersonate the brand on [staging.faire.dev](http://staging.faire.dev) (or check the brand portal).
2. Open the product(s) you set inventory for in ShipBob.
3. Confirm <b>available inventory on Faire matches ShipBob on-hand</b> (accounting for unit multipliers on cases).
4. If inventory is still stale, wait a few minutes for the sync job to finish, then re-check.

<p />

## <b>Useful links:</b>

- [Testing the ShipBob Integration](https://app.notion.com/p/2ce2efb5c25a80a490aeee7d783bb283) — full integration testing guide
- [ShipBob Inventory Sync — Timing Gap Investigation](https://app.notion.com/p/3762efb5c25a81c7971afcff5a7ebd72) — how on-hand / committed / available work
- [Native Integration Runbook](https://app.notion.com/p/3672efb5c25a80a099f3e817ada2f77b) — production debugging

<p />
</content>
</page>
