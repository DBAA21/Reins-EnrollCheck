# Sample packets

Synthetic packets for the `library-card` stub plugin. No real people or records.

- `stub/complete/`: every required document is present, so no findings are expected.
- `stub/missing-address/`: no proof of address, so the presence rule reports one MISSING finding (LC-01).

```
mvn -q -DskipTests package
java -jar enrollcheck-cli/target/enrollcheck.jar review samples/stub/missing-address --llm fake
```
