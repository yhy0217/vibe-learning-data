# Verified SQL for the four sources

All verified against Faire Snowflake on 2026-09-01. Tables fully qualified. Run each source as its own statement (Decagon at 30 days is the slow one; keep it under 60 s by not flattening `all_tags`).

Replace `<N>` (days), `<MATCH(x)>` (keyword patterns over expression x), `<NEG(x)>` (negative patterns, may be empty → `true`).

## GMV CTEs (prepend to every source query)

```sql
with gb as (select brand_id,    sum(gmv_usd) g from analytics.canonical.brand_orders
            where revenue_recognized_at >= dateadd(month,-12,current_date()) and state != 'CANCELED' group by 1),
     gr as (select retailer_id, sum(gmv_usd) g from analytics.canonical.brand_orders
            where revenue_recognized_at >= dateadd(month,-12,current_date()) and state != 'CANCELED' group by 1)
```

## Zendesk

```sql
select cast(t.id as varchar) as id, to_char(t.created_at,'YYYY-MM-DD') as d,
       left(trim(concat_ws(' | ', t.subject, t.contents)), 900) as txt,
       b.name bname, b.token btok, r.name rname, r.token rtok, round(coalesce(gb.g, gr.g)) gmv,
       t.topic, t.topic_pain_score pain,
       (lower(array_to_string(t.tags,',')) like '%jira_escalated%' or lower(array_to_string(t.tags,',')) like '%bpo-jira%') as jira
from analytics.cx.tickets t
left join analytics.canonical.brands b on t.brand_id=b.id
left join analytics.canonical.retailers r on t.retailer_id=r.id
left join gb on gb.brand_id=b.id left join gr on gr.retailer_id=r.id
where t.created_at >= dateadd(day,-<N>,current_date())
  and coalesce(t.is_internal_requester,false)=false
  and coalesce(t.is_autosolve,false)=false
  and (t.topic is null or t.topic not like '9_%')
  and not (lower(array_to_string(t.tags,',')) like '%auto_solved%' or lower(array_to_string(t.tags,',')) like '%auto_reply%'
           or lower(array_to_string(t.tags,',')) like '%automated_%' or lower(array_to_string(t.tags,',')) like '%macro%'
           or lower(array_to_string(t.tags,',')) like '%auto_response%')
  and <MATCH(lower(concat_ws(' ',t.subject,t.contents)))>
  and <NEG(lower(concat_ws(' ',t.subject,t.contents)))>
order by d desc
```

Match context when the keyword is beyond the 900-char cut:

```sql
select id, substr(full, greatest(1,pos-200), 400) ctx from (
  select id, concat_ws(' | ',subject,contents) full,
         regexp_instr(lower(concat_ws(' | ',subject,contents)), '<phrase1>|<phrase2>') pos
  from analytics.cx.tickets where id in (<ids>)) where pos>0
```

## Salesforce product feedback (Gong, manually submitted)

```sql
select 'sf_feedback' source, f.id, to_char(f.created_date,'YYYY-MM-DD') d, left(trim(f.product_feedback_c),900) txt,
       b.name bname, b.token btok, r.name rname, r.token rtok, round(coalesce(gb.g,gr.g)) gmv,
       f.account_owner_c owner, regexp_substr(f.gong_call_link_c,'https?://[^"< ]+') url
from analytics.salesforce.feedback_c f
left join analytics.salesforce.account a on f.account_c=a.id
left join analytics.canonical.brands b on b.token = case
     when coalesce(a.type__c,a.type,'UNKNOWN')='Maker' then coalesce(a.token__c,f.account_token_c)
     when coalesce(a.token__c,f.account_token_c) ilike 'b\_%' escape '\\' then coalesce(a.token__c,f.account_token_c) end
left join analytics.canonical.retailers r on r.token = case
     when coalesce(a.type__c,a.type,'UNKNOWN')='Retailer' then coalesce(a.token__c,f.account_token_c)
     when coalesce(a.token__c,f.account_token_c) ilike 'r\_%' escape '\\' then coalesce(a.token__c,f.account_token_c) end
left join gb on gb.brand_id=b.id left join gr on gr.retailer_id=r.id
where f.created_date >= dateadd(day,-<N>,current_date())
  and coalesce(f.is_deleted,false)=false
  and coalesce(f.record_type_name_c,'')='Product Feedback'      -- drops ~82%: 'FYV Feedback' is internal sales-ops
  and <MATCH(lower(f.product_feedback_c))> and <NEG(lower(f.product_feedback_c))>
```

## Salesforce retailer objections (Gong, Chattermill-extracted, retailer-only)

```sql
select 'sf_objection' source, o.id, to_char(o.created_date,'YYYY-MM-DD') d, left(trim(o.objection_detail_c),900) txt,
       null bname, null btok, r.name rname, r.token rtok, round(gr.g) gmv,
       o.objection_category_c owner, regexp_substr(o.gong_call_link_c,'https?://[^"< ]+') url
from analytics.salesforce.objection_c o
left join analytics.canonical.retailers r on r.token=o.account_token_c
left join gr on gr.retailer_id=r.id
where o.created_date >= dateadd(day,-<N>,current_date())
  and coalesce(o.is_deleted,false)=false
  and o.objection_detail_c != 'No retailer objections identified in the transcript.'
  and <MATCH(lower(o.objection_detail_c))> and <NEG(lower(o.objection_detail_c))>
```

## Decagon (bot summary; account via user → owned brand/retailer)

```sql
select c.conversation_id id,
       to_char(coalesce(c.last_user_message_at,c.last_message_at,c.created_at),'YYYY-MM-DD') d,
       left(trim(c.summary),700) txt,
       b.name bname, b.token btok, r.name rname, r.token rtok, round(coalesce(gb.g,gr.g)) gmv,
       c.tags[0]:name::string side, c.tags[1]:name::string area, c.tags[2]:name::string sub
from analytics.decagon.conversation c
left join analytics.canonical.users u on u.token=c.user_id
left join analytics.canonical.retailers r on r.id=u.owned_retailer_id
left join analytics.canonical.brands b on b.id=u.owned_brand_id
left join gb on gb.brand_id=b.id left join gr on gr.retailer_id=r.id
where coalesce(c.last_user_message_at,c.last_message_at,c.created_at) >= dateadd(day,-<N>,current_date())   -- same expr as `d`: a long-lived conversation with a recent message stays in window
  and <MATCH(lower(c.summary))> and <NEG(lower(c.summary))>
order by d desc
```

Normalise Decagon `side` "Brand" → "Maker" so categories merge with Zendesk's `1_maker_*`.

## Cross-check query (Step 7.1)

Re-run the four counts for a 7-day sub-window using the **same date expressions** (`to_char(<date expr>,'YYYY-MM-DD') between '<start>' and '<end>'`) and the same MATCH/NEG. Sum must equal the page's kept + excluded for that window.

## Known facts (so you don't re-verify)

- `brand_orders.state` uses `CANCELED` (one L).
- Internal-requester tickets ≈ 13% of 90-day volume; `auto_solved` tag ≈ 26%; `9_*` topics ≈ 2.5%; `jira_escalated`/`bpo-jira` ≈ 0.5%.
- Some legacy `topic` values lack the `__` separator (e.g. `1_maker_faire_direct_commission_request_commission_update_on_an_order`); category parsing yields a long label — cosmetic.
- `decagon.conversation.all_tags` is an object keyed by tag-head id; the `Intents Tags` head is one per conversation. Flattening it over 30 days exceeds 60 s — only do it if intents are explicitly requested.
