# Samples

Synthetic material for local demos. Nothing here is a real organization's policy or a real person's data.

- `org-knowledge/<organization>/<checklist id>/`: sample organization policy documents. The local profile adds every
  file in them to the seeded demo organization through the normal upload path, for that checklist
  (`enrollcheck.seed.organizations[].policies` in `enrollcheck-web/src/main/resources/application-local.yml` names
  the organization's folder). The root is `ENROLLCHECK_SAMPLES_DIR`, default `samples`, relative to where the app
  runs. The test profile seeds none.
