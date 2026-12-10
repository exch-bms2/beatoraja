# Bundled LuaJ Build

## Provenance

Updated on 2026-12-11 from the local `exch-bms2/luaj-beatoraja` checkout.

- Source commit: `fd90e7f855a50b50d8b78b5c600ce4072ebed642`.
- Tracked source changes at build time: none. Untracked IDE/documentation files were not build inputs.
- Maven coordinates: `org.luaj:luaj-beatoraja:0.1.0-SNAPSHOT`.
- Compiler/runtime: Liberica JDK 17.0.21.1; Maven 3.9.11.
- Build output: `target/luaj-beatoraja-0.1.0-SNAPSHOT.jar`, copied unchanged to `lib/luaj-jse.jar`.
- SHA-256: `d7cb349191a09a2c310f2bcf5a36fbe0e2af51d177d0b58a2ffcbaeba178a0aa`.
- Previous JAR SHA-256: `15bcbdd85ddf6f1e189093b28850c086e5bf13085cbc29595f3523444fb5fd8a`.

The Lua-visible `_VERSION` remains `Luaj-jse 3.0.2` for skin compatibility. The
Maven artifact version identifies the fork separately. The POM fixes ZIP entry
timestamps to `2026-11-24T00:00:00Z`; entry timestamps are not the actual build date.

## Rebuilding

From the LuaJ checkout with JDK 17 and Maven available:

```sh
mvn clean package -Dmaven.test.failure.ignore=true
bash tools/run-test-audit.sh target/luaj-beatoraja-0.1.0-SNAPSHOT.jar /tmp/luaj-audit
python3 tools/check-audit-regressions.py documentation/audit-matrix.json /tmp/luaj-audit \
  --reviewed-changes documentation/debug-vararg-fixes.json --stage 13-debug-stack-level
```

`maven.test.failure.ignore` allows packaging despite existing upstream fixture
failures; it is not an acceptance criterion. Check the reports and the exact
audit gate before replacing the bundled JAR.

## Verification Record

- Maven: 999 test executions, 20 failures and 5 errors. Packaging succeeded with
  failure ignoring explicitly enabled; this was not an all-green test run.
- Fixed audit inventory: 649 cases, 25 known failures. The reviewed regression
  gate reported **0 changes requiring review**.
- The standalone audit JVM retained three yielded coroutine threads after its
  main method completed. Its thread dump and completed results were captured,
  then that audit JVM was terminated. This does not establish graceful coroutine
  teardown; the separate packaged-runtime smoke tests did verify process exit.
- beatoraja: all 198 standalone regression tasks passed, including skin loading,
  restricted Lua I/O, symlinks, the luajava facade, preview sandbox, callbacks and
  Lua evaluation behavior.
- New `LuaRuntimeCompatibilityTest`: Lua/Java reentrant calls, varargs with nils,
  captured values, metatable fallback, protected errors, completed coroutines,
  denied Java classes and sandbox module restrictions.
- Standard Lua skin headers: all 6 loaded with the same header data as before.
- Local skin source comparison: 717 of 718 Lua/luaskin files compiled with both
  old and new VMs, with identical outcomes. The shared failure was
  `skin/Luxe_Flat/result/resultmain_course_2.lua`. This was compilation only, not
  execution or visual validation of every installed skin.
- `build`, `fatJar`, `distributionSmokeTest`, `packagedZipSmokeTest` and
  `fatJarSmokeTest` passed with `-PincludeTrustedIr=true`.
- `luaFatJarSmokeTest` ran the new runtime compatibility test using only the
  Fat JAR and test output, without dependency JARs on the classpath.

From beatoraja:

```sh
./gradlew --offline --continue -PincludeTrustedIr=true build fatJar fatJarSmokeTest packagedZipSmokeTest
```

The existing host facade and sandbox policies were not changed. No new native
or Maven runtime dependency was added. Full visual/interactive testing of
third-party skins and Windows/Linux hardware testing remain manual.
