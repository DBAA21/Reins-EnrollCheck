# Core changes for onboarding-ma (M4 portability log)

SPEC section 13, M4: `git diff --stat m4-baseline..HEAD -- enrollcheck-core enrollcheck-web frontend` is empty, or
every change is listed here with its reason. A core change is a finding about the abstraction, not something to
hide.

Baseline: tag `m4-baseline` (commit d8f5f7b, the end of the reopened M3).

| Path | Change | Reason | Abstraction finding |
|---|---|---|---|
| `enrollcheck-web/pom.xml` | `plugin-onboarding-ma` added as a runtime dependency | The web app finds plugins with ServiceLoader on its classpath; a new plugin JAR must be on it. No code depends on the plugin (runtime scope; `WebBoundaryTest` forbids plugin imports) | Adding a domain still means editing a pom, not code. PX-05 (a `plugins/` folder the app scans) would remove this step; it is a Could and not built |
| `enrollcheck-web/src/test/java/.../SecondPluginTest.java` | New test | Evidence for M4's criterion that the second domain's form and findings come through the unchanged API. It reads every domain word from the API and names only the plugin id | None: a test, no production change |

`enrollcheck-core`: no change. `frontend`: not in this repository's history yet (owned by another session).

Changes outside the measured paths, for the record:
- `enrollcheck-plugin-testkit`: `FoundIssue` gained `summary` (FR-10's finding summary, missing from the testkit's view).
- `enrollcheck-cli`: the test-set generator renders `{{value}}` templates in applicant attributes (onboarding's deadlines count from the applicant's start date). Daycare's committed packets are byte-identical (`GeneratorDeterminismTest`).
- `enrollcheck-cli` and `enrollcheck-bom` poms: the new plugin as a runtime dependency / managed version.

After M4 (M5, not part of the M4 check, which is measured at the M4 commit): enrollcheck-web gained the document
viewer and citation passage endpoints, the frontend routes and the Maven frontend build, and shows the plugin API
1.4.0 fields (DECISIONS "Document viewer API", "Citation passages API", "Serving the frontend", "Plugin API 1.4.0").
`enrollcheck-core` production code: still no change.
