# Dataset Contract Compatibility

This repository follows a strict compatibility policy for dataset line format.

## Current Contract
- Schema file: `datasets/schema/dataset.schema.json`
- Base required fields: `id`, `url`, `title`, `chunk`, `terms`, `ts`, `runId`, `dataset`, `datasetVersion`
- Current optional enrichments: `extractionMode`, `contentType`, `qualityScore`, `signals`, `entities`
- Current optional signal fields include layered extraction fields:
  - `signals.brandMentions`
  - `signals.vehicleBrands`
  - `signals.lowConfidenceBrandMentions`
  - `signals.brandContextEvidence`
  - `signals.codes[]` (`type`, `value`, `brand?`, `confidence`, `provenance`)
  - `signals.dimensions` (`lengthMm`, `widthMm`, `heightMm`, `weightG`, `packageType?`, `source`, `confidence`)

## Compatibility Rules
- Allowed without major bump:
  - Add new **optional** fields.
  - Add new optional nested fields inside optional objects.
  - Add new enum values only when consumers are expected to handle unknown values safely.
- Requires major dataset bump:
  - Remove field.
  - Rename field.
  - Change field type.
  - Convert optional field to required.
  - Change semantic meaning of an existing field in a non-backward-compatible way.

## Versioning
- Minor evolution: keep same `v000X` major, bump internal run/manifests as needed.
- Breaking change: create next major dataset line contract and bump dataset release version accordingly.

## Layered Releases
- `DISCOVER` layer: high recall for search/embedding and enrichment.
- `COMPATIBLE` layer: high precision for compatibility candidates and graph extraction.
- Layer files live under `datasets/vXXXX/discover/` or `datasets/vXXXX/compatible/` and do not alter base line compatibility rules.
