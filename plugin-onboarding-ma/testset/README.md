# onboarding-ma test set

25 synthetic onboarding packets (SPEC section 10, D2). Every person, date and signature is made up.

- `packets/ob-g01..ob-g20`: generated from `generator.yaml` (seed 7375): clean templates plus injected defects
  (a late or unsigned I-9 section, a missing or unsigned form, a late PFML notice or new-hire report, a misspelled
  name, a wrong date of birth), so the labels in each `expected.json` are known by construction. `truth.json`
  holds the field values a perfect extraction would record, verbatim from the page.
- `packets/ob-h01..ob-h05`: hand-written hard cases built by `make_hand_cases.py` from the first clean generated
  packet (see the notes in their `expected.json`).
- `split.json`: 5 dev packets and 20 test packets; only test-split numbers are headline results.

Regenerate (the committed set must equal a fresh run, `OnboardingGeneratorTest`). From this plugin's folder, with
the EnrollCheck CLI jar (`enrollcheck.jar`, built by `mvn package` in the EnrollCheck repo):

```bash
java -jar "$ENROLLCHECK_JAR" generate testset/generator.yaml --out testset/packets
python3 -I testset/make_hand_cases.py testset/packets
```
