# Bundled LuaJ Build

## Provenance

Updated on 2027-01-02 from the local `exch-bms2/luaj-beatoraja` checkout.

- Source commit: `f7ead82e7c9b323f26157e82b80212f8878d11c3`
  (branch `fix/close-loaded-files`).
- Tracked source changes at build time: none. The JAR was built and tested in a clean checkout
  of exactly this source tree.
- Maven coordinates: `org.luaj:luaj-beatoraja:0.1.0-SNAPSHOT`.
- Compiler/runtime: Liberica JDK 17.0.21.1; Maven 3.9.16.
- Build output: `target/luaj-beatoraja-0.1.0-SNAPSHOT.jar`, copied unchanged to `lib/luaj-jse.jar`.
- SHA-256: `50105f26e12e4907143987b4bf630b9ad3165ba0feaf9414d79a6b3615d6e727`.
- Previous JAR SHA-256: `4a08bf796ea7059856c28cea64b55f29120ee92a2ad3b4d441a0a1ba9f58d105`
  (source commit `f6c1004`).

The Lua-visible `_VERSION` remains `Luaj-jse 3.0.2` for skin compatibility. The
Maven artifact version identifies the fork separately. The POM fixes ZIP entry
timestamps to `2026-11-24T00:00:00Z`; entry timestamps are not the actual build date.

## Changes Since the Previous JAR

`Globals.loadfile` closes the file it reads. `require` loads files through it, so
each loaded module used to stay open until garbage collection, and Windows
refuses to delete or replace open files. `SkinLuaAccessor.execFile` no longer
needs its own workaround for the main file of a skin.

## Prototype Cache (Since `f6c1004`)

The VM keeps the compiled code of Lua source files and reuses it when a file
with the same name and exactly the same bytes is loaded again. Skins are loaded
on every screen change, so this avoids compiling them each time.

- Files are still read on every load. An edited skin always takes effect, even
  with an unchanged size and time stamp.
- Variables, closures and globals remain separate for every load.
- Cached sources are limited to 4 MB in total. `-Dluaj.prototypeCacheBytes=0`
  in the game process options disables the cache.

Game recordings with ModernChic (M4, JDK 17), repeated loads only, median Lua
time: song select 21 -> 14 ms, play 18 -> 11 ms. Result and decide screens showed
no clear difference with two loads each, and no clear difference was visible in
the stalls at screen changes as a whole.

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

- A build of the previous source commit `f6c1004` made alongside was byte-identical
  to the previous bundled JAR.
- Maven: 1013 test executions, 20 failures and 5 errors, the same failing tests as
  that build of `f6c1004` (1009 executions). Packaging succeeded with failure ignoring
  explicitly enabled; this was not an all-green test run.
- Fixed audit inventory: 649 cases, 25 known failures. The reviewed regression
  gate reported **0 changes requiring review**.
- The standalone audit JVM retained three yielded coroutine threads after its
  main method completed, as with the previous JAR. That audit JVM was terminated
  after its results were written. This does not establish graceful coroutine
  teardown; the separate packaged-runtime smoke tests did verify process exit.
- Loading a skin with a required module three times left 6 files open with the
  previous JAR and the previous `SkinLuaAccessor` workaround removed, and none with
  the new JAR (`lsof` on macOS).
- beatoraja: all 257 standalone regression tasks passed, including skin loading,
  restricted Lua I/O, symlinks, the luajava facade, preview sandbox, callbacks and
  Lua evaluation behavior.
- `LuaRuntimeCompatibilityTest`: Lua/Java reentrant calls, varargs with nils,
  captured values, metatable fallback, protected errors, completed coroutines,
  denied Java classes, sandbox module restrictions, and reloaded or edited files.
- `fatJar`, `distributionSmokeTest`, `packagedZipSmokeTest` and
  `fatJarSmokeTest` passed.
- `luaFatJarSmokeTest` ran the new runtime compatibility test using only the
  Fat JAR and test output, without dependency JARs on the classpath.

Checked with earlier JARs only and not repeated, as the compiler did not change:

- Standard Lua skin headers: all 6 loaded with the same header data as before.
- Local skin source comparison: 717 of 718 Lua/luaskin files compiled with both
  old and new VMs, with identical outcomes. The shared failure was
  `skin/Luxe_Flat/result/resultmain_course_2.lua`. This was compilation only, not
  execution or visual validation of every installed skin.

From beatoraja:

```sh
./gradlew --offline --continue -PincludeTrustedIr=true build fatJar fatJarSmokeTest packagedZipSmokeTest
```

The existing host facade and sandbox policies were not changed. No new native
or Maven runtime dependency was added. Full visual/interactive testing of
third-party skins and Windows/Linux hardware testing remain manual.
