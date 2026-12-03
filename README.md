# Reins-EnrollCheck
CSYE7374 Final Project

## Report page

Every `review` writes a static, read-only report page next to its report.json:
`<output-dir>/report-html/<sessionId>.html`. It shows the issues with their citations, the document requests and the audit log, and it opens offline (fonts, icons and script are embedded). It is a developer and CLI artifact (D6): staff use the web app.

To write pages for existing reports, such as an eval run's:

```sh
java -jar enrollcheck-app/target/enrollcheck.jar report eval/results/<run>/predictions/reports --out /tmp/pages
```

The page follows DESIGN.md pattern j. Evidence quotes and raw payloads are hidden until shown, one item at a time.
Bundled third-party files: Inter and JetBrains Mono (SIL OFL 1.1, Latin subsets from @fontsource 5.3.0) and Lucide icons (ISC, lucide-static 1.70.0); their licenses are in `enrollcheck-app/src/main/resources/report/`.
