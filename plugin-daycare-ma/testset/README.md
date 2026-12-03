# daycare-ma test set

25 synthetic packets (D2), all made up: no real person, address or record.

- `packets/dc-g01` … `dc-g20`: generated from `generator.yaml` with seed 7374. Each is a clean packet,
  or a clean packet with one or two injected defects; the labels in `expected.json` follow from the defects.
- `packets/dc-h01` … `dc-h05`: hand-written hard cases built by `make_hand_cases.py` from `dc-g01`
  (date formats, a nickname, a wrong declared type, a contradiction only reading can catch, dates on the
  edge of the 12-month window). Each `expected.json` has a `note`.
- `split.json`: 5 dev packets for prompt work, 20 test packets for reported numbers.

Each packet folder holds `manifest.json` and the documents (what a reviewer sees), `expected.json` (the
labels: `{requirementId, type, documentId?}`), and `truth.json` (the true field values per document,
verbatim from the page; used only by the offline `truth` client, never shown to a reviewer).

Regenerate (the committed set must equal a fresh run, `GeneratorDeterminismTest`):

From this plugin's folder, with the EnrollCheck CLI jar (`enrollcheck.jar`, built by `mvn package` in the
EnrollCheck repo):

```bash
java -jar "$ENROLLCHECK_JAR" generate testset/generator.yaml --out testset/packets
python3 -I testset/make_hand_cases.py testset/packets
```
