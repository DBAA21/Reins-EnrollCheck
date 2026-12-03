# Sample packets

Synthetic onboarding-ma packets for demos and the CLI. No real people or records.

- `complete/`: every form is present, signed and on time, so no findings are expected.
- `missing-i9/`: Form I-9 is not in the packet, so OB-01 and OB-02 each report a MISSING finding. Its Form M-4 is
  also unsigned (OB-04), which shows only when the Reviewer extracts the fields.

From this plugin's folder, with the EnrollCheck CLI jar (`enrollcheck.jar`, built by `mvn package` in the
EnrollCheck repo):

```
java -jar "$ENROLLCHECK_JAR" review samples/missing-i9 --llm fake
```
