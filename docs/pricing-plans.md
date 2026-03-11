# Pricing And Plan Entitlements

## Free
- Monthly price: `$0`
- Requests/day: `10,000`
- Searches/day: `8,000`
- Exports/day: `0`
- Max results/request: `50`
- Bytes out/day: `500 MB`
- Concurrent requests: `2`
- Rate limit: `30 rpm` (burst `60`)
- Export enabled: `false`

## Basic
- Monthly price: `$49`
- Requests/day: `50,000`
- Searches/day: `40,000`
- Exports/day: `200`
- Max results/request: `100`
- Bytes out/day: `2 GB`
- Concurrent requests: `4`
- Rate limit: `90 rpm` (burst `180`)
- Export enabled: `true`

## Pro
- Monthly price: `$149`
- Requests/day: `200,000`
- Searches/day: `160,000`
- Exports/day: `1,500`
- Max results/request: `200`
- Bytes out/day: `10 GB`
- Concurrent requests: `8`
- Rate limit: `180 rpm` (burst `360`)
- Export enabled: `true`

## Enterprise
- Monthly price: `$499`
- Requests/day: `1,000,000`
- Searches/day: `900,000`
- Exports/day: `20,000`
- Max results/request: `500`
- Bytes out/day: `50 GB`
- Concurrent requests: `20`
- Rate limit: `600 rpm` (burst `1200`)
- Export enabled: `true`

## Billing Behavior
- Cycle: monthly (`current_period_start`/`current_period_end`)
- Grace period: `3 days` by default (`grace_until`)
- Plan change:
  - `applyNow=true`: entitlement updated immediately
  - `applyNow=false`: scheduled for next cycle (audit in `billing_subscription_change`)
- Stripe webhook updates subscription status and entitlement through `/billing/webhooks/stripe`
