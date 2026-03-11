# Dataset Release v0002

## Files
- `metadata-check-20260226-233239-v0002.jsonl`
- `metadata-check-20260226-233239-v0002.manifest.json`
- `metadata-check-20260226-233239-v0002.report.json`
- `metadata-check-20260226-233239-v0002.filter-report.json`

## Extraction Mode
- Current run mode: `DISCOVER`
- Layer package: `discover/`

## Quality Snapshot
- Gate passed: `true`
- Rows in/out: `1252` / `1123`
- Removed rows: `129`
- Product rate: `85.31%`
- Avg score (all): `0.4671`
- Avg score (PRODUCT): `0.5026`
- PRODUCT com dimensoes completas: `0.94%`
- PRODUCT com codigo util: `59.81%`
- Signals coverage (PRODUCT brand/year): `93.83%`

## Evaluation Metrics
Golden set compares stable IDs across versions to measure extraction consistency.
Metrics:
- Brand/Year/Part: precision, recall and F1.
- Content type: accuracy.
- Version-over-version comparison: run the same golden file on each dataset release.

Golden evaluation was not executed for this release.

## Contract
- Schema: `datasets/schema/dataset.schema.json`
- Compatibility policy: `datasets/schema/COMPATIBILITY.md`
