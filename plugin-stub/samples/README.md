# Sample packets

Synthetic packets for the `library-card` stub plugin. No real people or records. They live in the plugin module (PX-02).

- `complete/`: every required document is present, so no findings are expected.
- `missing-address/`: no proof of address, so the presence rule reports one MISSING finding (LC-01).

From this plugin's folder, with the EnrollCheck CLI jar (`enrollcheck.jar`, built by `mvn package` in the
EnrollCheck repo):

```
java -jar "$ENROLLCHECK_JAR" review samples/missing-address --llm fake
```
