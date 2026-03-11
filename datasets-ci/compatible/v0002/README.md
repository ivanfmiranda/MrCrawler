# Dataset Release v0002

## Files
- `dataset-v0002.jsonl`
- `dataset-v0002.manifest.json`
- `dataset-v0002.report.json`
- `dataset-v0002.filter-report.json`
- `golden-evaluation-v2.json`

## Extraction Mode
- Current run mode: `COMPATIBLE`
- Layer package: `compatible/`

## Quality Snapshot
- Gate passed: `true`
- Rows in/out: `1252` / `1123`
- Removed rows: `129`
- Product rate: `85.31%`
- Avg score (all): `0.3988`
- Avg score (PRODUCT): `0.4467`
- Signals coverage (PRODUCT brand/year): `93.83%`

## Evaluation Metrics
Golden set compares stable IDs across versions to measure extraction consistency.
Metrics:
- Brand/Year/Part: precision, recall and F1.
- Content type: accuracy.
- Version-over-version comparison: run the same golden file on each dataset release.

Current evaluation (`golden-evaluation-v2.json`):
- Evaluated examples: `60` / `60`
- Coverage: `1.0000`
- F1 brand: `0.9123`
- False positive rate brand: `0.0333`
- F1 year: `0.8732`
- F1 part: `0.8471`
- Accuracy contentType: `1.0000`

## Contract
- Schema: `datasets/schema/dataset.schema.json`
- Compatibility policy: `datasets/schema/COMPATIBILITY.md`
