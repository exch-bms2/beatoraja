# Local JAR / Maven Central Inventory

Inspected: 2026-10-21. This describes the **current working-tree files** in `lib/`,
not necessarily the older binaries recorded in Git. The subsequent Twitter
integration removal and subsequent Gradle upgrades are described separately below.

**Subsequent graphics upgrade:** Gradle now uses libGDX core, FreeType, LWJGL3
backend and matching native artifacts at 1.14.2. The original LWJGL 3.3.3
dependency has been explicitly upgraded to **3.4.3** for all six modules and
four desktop native variants. Gradle also uses gdx-controllers core/desktop 2.2.4
with a direct JInput manager instead of the default SDL gamepad backend. JInput
is now **2.0.10**, with its single natives-all classifier and embedded JUtils/plugin
classes; the old jutils/jinput-platform runtime JARs are excluded. Jamepad is
explicitly upgraded to **2.30.0.0** with the existing JNI loader 2.5.2. LWJGL2 2.9.3 is retained only as a
test oracle for input parity and is never shipped in the Gradle distribution.
The three legacy gdx-controllers JARs stay local and unchanged for Ant, but are
excluded from Gradle. The old graphics JARs remain on disk for the untouched Ant definition,
but are excluded from Gradle. The nightly-vs-Central comparisons below describe
the original files, not the newly selected runtime. See `docs/gradle-build.md` for
the current graphics dependency and test setup. Ant is not synchronized with the
new API usage and is not the build path for this source revision.

The original JavaCPP/JavaCV/FFmpeg coordinates below are historical: Gradle now
uses JavaCPP/JavaCV **1.5.14** and `org.bytedeco:ffmpeg:8.1.2-1.5.14`, with
explicit JavaCPP and FFmpeg natives for Linux/Windows x86_64 and macOS x86_64/arm64.
Their transitive dependencies remain disabled. SQLite JDBC was subsequently
upgraded to **3.54.1.0**, SLF4J API to **2.0.20** and Junrar to **8.1.2**. Junrar's
SLF4J dependency resolves to the selected 2.0.20; no logging provider is added.
Commons Compress was subsequently upgraded to **1.28.0**, with its
required Commons IO **2.20.0**, Codec **1.19.0** and Lang3 **3.18.0** dependencies;
Commons DbUtils was upgraded to **1.8.1** (no production dependencies).
JLayer was subsequently upgraded from **1.0.1-gdx** to **1.0.2-gdx**, without
transitive dependencies. Ant's original embedded/local JLayer remains unchanged;
Gradle tests pin the Central JAR hash and old decoder PCM output, including real
MP3 previews from local folders, ZIP and RAR4. See `gradle-build.md` for the
optional muted OpenAL and Fat JAR decoding checks.
The matching-artifact table below records the original local JARs, not
their subsequently upgraded Gradle versions. All fifteen original local copies remain for Ant;
they are excluded from Gradle's local file dependencies. Distribution tests pin
the selected Central SHA-256 hashes and verify installed and ZIP copies, the exact
native classifier set and absence of duplicate runtime classes.

## Summary

- 32 local JARs were inspected; 31 remain after removing Twitter4J.
- 15 match Maven Central artifacts and are now resolved from Central by Gradle.
- Keep the remaining 16 locally for now: nine belong to the nightly/repacked libGDX
  set; seven lack a verified equivalent of the
  current binary/version in Central.
- Central availability is not the same as safe drop-in replacement. Packaging,
  transitive dependencies, native classifiers and embedded libraries matter too.
- SHA-1 is used here for historical artifact identification, not as a modern
  supply-chain security policy. Use SHA-256 dependency verification on migration.

## Matching Central Artifacts

The original fourteen checksums were obtained from the corresponding `.jar.sha1`
URL under `https://repo.maven.apache.org/maven2/` and matched the local file.
Junrar was checked against the downloaded JAR and its published Gradle metadata.

| Local JAR | Maven coordinates | Matching SHA-1 |
| --- | --- | --- |
| `commons-compress-1.16.1.jar` | `org.apache.commons:commons-compress:1.16.1` | `7b5cdabadb4cf12f5ee0f801399e70635583193f` |
| `commons-dbutils.jar` | `commons-dbutils:commons-dbutils:1.6` | `2912b80af5a30a615d549451de1cf0e00275e49a` |
| `sqlite-jdbc.jar` | `org.xerial:sqlite-jdbc:3.46.1.0` | `97ca06712e2afa8c0e551245da72280fca5474cf` |
| `slf4j-api-1.7.36.jar` | `org.slf4j:slf4j-api:1.7.36` | `6c62681a2f655b49963a5983b8b0950a6120ae14` |
| `javacpp.jar` | `org.bytedeco:javacpp:1.3.3` | `bdea626b334e6a31cfa7b2a9ab3881e6da7015ce` |
| `javacv.jar` | `org.bytedeco:javacv:1.3.3` | `df8e6257480f3f58fca5f6867fe6bf6ac000d7ea` |
| `javacv-platform.jar` | `org.bytedeco:javacv-platform:1.3.3` | `1e7844133d92cbe4c09326290a72ceed2e9bc21f` |
| `ffmpeg.jar` | `org.bytedeco.javacpp-presets:ffmpeg:3.2.1-1.3` | `2b506fefac100e50800bb1b5908d7588ab21fb45` |
| `ffmpeg-platform.jar` | `org.bytedeco.javacpp-presets:ffmpeg-platform:3.2.1-1.3` | `22be9a72bc1928b33af58d508edda98c81d27dd0` |
| `ffmpeg-linux-x86.jar` | `org.bytedeco.javacpp-presets:ffmpeg:3.2.1-1.3:linux-x86` | `ead334203e242ac263cbf576cd2aa8b003227958` |
| `ffmpeg-linux-x86_64.jar` | `org.bytedeco.javacpp-presets:ffmpeg:3.2.1-1.3:linux-x86_64` | `14254e03cdfdb5d1c9b4bbc778240582be998024` |
| `ffmpeg-macosx-x86_64.jar` | `org.bytedeco.javacpp-presets:ffmpeg:3.2.1-1.3:macosx-x86_64` | `5eb6e02cec97b449d640e6e933e43498ae1603ee` |
| `ffmpeg-windows-x86.jar` | `org.bytedeco.javacpp-presets:ffmpeg:3.2.1-1.3:windows-x86` | `8f92ca55f5b735fe58bd866c907da43ee3f0479a` |
| `ffmpeg-windows-x86_64.jar` | `org.bytedeco.javacpp-presets:ffmpeg:3.2.1-1.3:windows-x86_64` | `caa5c6675ad573ce4ee4ade2501556fa467d489a` |
| `junrar.jar` | `com.github.junrar:junrar:7.6.0` | `95fe6eb87643e41b21f21f2a4c7caa0b3ce8e0fd` |

### Junrar identification (2026-10-21)

This section records the original 7.6.0 migration and its tests. The current Gradle
runtime uses **8.1.2**, accepts RAR5, caps its dictionary at 256 MiB and rejects
RAR5 link/redirection entries. Current versions and tests are in `gradle-build.md`.

The local `lib/junrar.jar` is **byte-for-byte identical** to Central's
`com.github.junrar:junrar:7.6.0`. This is not merely an API or class-name match.
The local manifest only contains `Manifest-Version: 1.0`, with no version or
embedded Maven metadata. Git records its introduction in `d9ab59be`.

- Both JARs: 165,003 bytes; all 103 class files match, with no missing/extra classes.
- SHA-256: `2fe2f89104f7fa7f4d525159718b9a52927e208c45ffdaaf55355264e207ed8b`.
- All 33 versions listed in Central metadata (0.7 through 8.1.2 at audit time)
  were compared; 7.6.0 is the sole whole-JAR match.
- The 7.6.0 Gradle module metadata independently publishes the same size, SHA-1
  and SHA-256, and declares Java 8 bytecode (usable with the project's Java 17).

Gradle now uses the same version from Central. The local JAR remains for Ant,
but `junrar.jar` is excluded from Gradle's `bundledJars`:

```kotlin
implementation("com.github.junrar:junrar:7.6.0") { isTransitive = false }
```

Both its POM and Gradle runtime variant request `org.slf4j:slf4j-api:2.0.17`.
Do not enable that transitive dependency during this no-version-update migration:
the current project explicitly uses `1.7.36`. Disabling transitivity preserves
the exact existing Junrar/SLF4J binary combination; it is not a claim that upstream
declares SLF4J 1.7 support. A spot check of logging calls in Archive, Junrar,
LocalFolderExtractor, ComprDataIO, Unpack and FileHeader found traditional SLF4J
methods, not a full behavioral compatibility test.

Distribution hash/duplicate checks cover `junrar-7.6.0.jar`. The regression suite
and installed-runtime probe exercise listing, size lookup, byte/stream reads,
virtual paths, extraction and missing-entry handling with a generated two-file
stored RAR4. Additional upstream fixtures cover compressed/non-solid RAR4 and
nine-file solid RAR4, including reverse reads through fresh archives for each
entry. A real RAR5 fixture confirms Junrar 7.6.0 rejects all five operations
(listing, size lookup, byte read, stream open, extraction) with
`UnsupportedRarV5Exception` wrapped in IOException. This is unsupported-format
handling, not RAR5 decoding support. Encryption and multi-volume archives are not
tested. Local JARs, dependency versions and Ant configuration are unchanged.

Sources:
- [Junrar 7.6.0 JAR](https://repo.maven.apache.org/maven2/com/github/junrar/junrar/7.6.0/junrar-7.6.0.jar)
- [Junrar 7.6.0 Gradle metadata](https://repo.maven.apache.org/maven2/com/github/junrar/junrar/7.6.0/junrar-7.6.0.module)
- [Junrar 7.6.0 POM](https://repo.maven.apache.org/maven2/com/github/junrar/junrar/7.6.0/junrar-7.6.0.pom)
- [Pinned upstream solid RAR4 and RAR5 rejection tests](https://github.com/junrar/junrar/blob/cb4b7fdb84269e95741fa22120e08ceb15a06152/src/test/java/com/github/junrar/ArchiveTest.java)
- [Pinned upstream RAR version tests](https://github.com/junrar/junrar/blob/cb4b7fdb84269e95741fa22120e08ceb15a06152/src/test/java/com/github/junrar/RarVersionTest.java)

### Bytedeco dependency handling

This section records the initial same-version migration. The later upgrade to
1.5.14/8.1.2 uses the current `org.bytedeco` group, separate JavaCPP JNI JARs and
four 64-bit desktop targets, not the original five classifiers. Old local JARs
remain for Ant only. Current dependency and validation details are in `gradle-build.md`.

These are the historical coordinates, not the current `org.bytedeco:ffmpeg`
coordinates. Preserve both version numbers: JavaCPP/JavaCV `1.3.3` and FFmpeg
`3.2.1-1.3` are the versions actually present, despite their different suffixes.

The published `javacv` and platform POMs declare additional dependencies such as
OpenCV, FlyCapture and other native platforms not currently shipped. Do not
blindly enable their entire transitive graphs. Preserve the existing explicit
runtime set first (for example with transitivity disabled on the selected roots).
Do not drop x86 or other existing classifiers as part of a download-source change.

Sources:
- [JavaCV 1.3.3 POM](https://repo.maven.apache.org/maven2/org/bytedeco/javacv/1.3.3/javacv-1.3.3.pom)
- [JavaCV platform 1.3.3 POM](https://repo.maven.apache.org/maven2/org/bytedeco/javacv-platform/1.3.3/javacv-platform-1.3.3.pom)
- [FFmpeg 3.2.1-1.3 repository directory](https://repo.maven.apache.org/maven2/org/bytedeco/javacpp-presets/ffmpeg/3.2.1-1.3/)
- [SQLite JDBC 3.46.1.0](https://central.sonatype.com/artifact/org.xerial/sqlite-jdbc/3.46.1.0)

## Central Versions Exist, but Keep Current Binaries Pending Investigation

### libGDX / LWJGL2: nine JARs

`com.badlogic.gdx.Version.VERSION` reports `1.9.9`, but Git commit `15778167`
introduced the set as `nightly-20171213`; the LWJGL3 upgrade was later reverted.
Comparison against the Central 1.9.9 release confirms differences.

| Local JAR | Central comparison | Finding |
| --- | --- | --- |
| `gdx.jar` | `com.badlogicgames.gdx:gdx:1.9.9` | 331 release class files differ; five are missing locally |
| `gdx-backend-lwjgl.jar` | `com.badlogicgames.gdx:gdx-backend-lwjgl:1.9.9` | 18 release class files differ; local JAR also contains `org.lwjgl` classes |
| `gdx-backend-lwjgl-natives.jar` | `org.lwjgl.lwjgl:lwjgl-platform:2.9.2` native classifiers | Aggregates three platform JARs; nine native files match exactly, but macOS `openal.dylib` differs; retain the bundle |
| `gdx-controllers.jar` | `com.badlogicgames.gdx:gdx-controllers:1.9.9` | Three release class files differ |
| `gdx-controllers-desktop.jar` | `com.badlogicgames.gdx:gdx-controllers-desktop:1.9.9` | All 14 classes and all other payload match; only Manifest/build metadata differ; next migration candidate |
| `gdx-controllers-desktop-natives.jar` | `com.badlogicgames.gdx:gdx-controllers-platform:1.9.9:natives-desktop` | All six native files differ |
| `gdx-freetype.jar` | `com.badlogicgames.gdx:gdx-freetype:1.9.9` | 16 release class files differ |
| `gdx-freetype-natives.jar` | `com.badlogicgames.gdx:gdx-freetype-platform:1.9.9:natives-desktop` | All six native files differ |
| `gdx-natives.jar` | `com.badlogicgames.gdx:gdx-platform:1.9.9:natives-desktop` | All six native files differ |

Class counts compare Central `.class` entries with the corresponding local entry;
they are not a semantic/API compatibility analysis. Native binaries have not been
proven equivalent merely because their Java wrappers match. Retain the differing
Java/native binaries until the exact nightly source/build or a separately tested backend migration is
available. Replacing it with release 1.9.9 would not be a download-only change.

### Follow-up: controller desktop is a limited migration candidate

An entry-by-entry recheck on 2026-10-21 found one additional candidate:
`com.badlogicgames.gdx:gdx-controllers-desktop:1.9.9`. It is **not a byte-identical
JAR**, unlike the fifteen already migrated, but all fourteen `.class` entries are
identical, with no additional or missing runtime classes/resources. The only
changes are build provenance in `META-INF/MANIFEST.MF` and two added Maven
metadata files (`pom.xml` and `pom.properties`). Neither Manifest specifies
sealing, a main class or other runtime behavior; they contain build-tool/JDK data.

- Current local SHA-1: `f8b0fa39ad62e5506c3509e76b44a64e20cb92ac`.
- Central 1.9.9 SHA-256: `636c3d5a4b6941916ec1e7cfcb129210e02f89b477c0bed379b69a98d76dc7d5`.
- Release 1.9.8 also has the same runtime payload, so payload identity does not
  establish an original release version uniquely. Use 1.9.9 as the candidate
  matching the existing set's reported version, not as proof of nightly provenance.

A separately tested, metadata-only replacement can therefore be considered:
disable transitive dependencies, replace only `gdx-controllers-desktop.jar`, and
retain `gdx-controllers.jar` and `gdx-controllers-desktop-natives.jar` unchanged.
Test class loading, packaging and actual controller detection/input on target OSes.
This follow-up does not perform the replacement.

The three libGDX native bundles above were compared at 1.9.9 and 1.9.8. None
matches all native files at either version; replacing them is not a content-
preserving repository migration. In particular, partial Linux matches at 1.9.8
do not justify downgrading/replacing the complete cross-platform bundle.

`org.lwjgl.Sys.getVersion()` in the current backend returns `2.9.2`. Comparison
with the Central `lwjgl-platform:2.9.2` classifiers `natives-linux`,
`natives-windows`, and `natives-osx` covers all ten files in the local native JAR:
all match except `openal.dylib`. A future split/repackaging could preserve that
one local macOS binary, but directly adding the three Central bundles would
introduce a competing, different `openal.dylib` resource. Keep the current bundle
until native resource selection is explicitly designed and tested.

The remaining availability checks still show JFLAC only through 1.5.2 and LuaJ
only through 3.0.1 at the coordinates listed below; Discord RPC's expected
Central metadata path returns 404. No additional byte-identical Central candidate
was established for the remaining libraries. No dependencies or versions changed.

Sources:
- [Controller desktop 1.9.9](https://repo.maven.apache.org/maven2/com/badlogicgames/gdx/gdx-controllers-desktop/1.9.9/)
- [LWJGL platform 2.9.2](https://repo.maven.apache.org/maven2/org/lwjgl/lwjgl/lwjgl-platform/2.9.2/)

## Removed Dependency: Twitter4J

`org.twitter4j:twitter4j-core:4.0.4` exists in Central, but the former local
`twitter4j-core-4.0.4.jar` does not match it:

- Local SHA-1: `f4ac5989c7be37249dfe310bf78ba69773ebce2d`
- Central SHA-1: `1f3c896c7b2f20c51103078ccf0bc2ea97ac012a`
- All 191 corresponding release class files differ.

Different compilation/debug settings could account for differences; this audit
does not establish whether the source was modified. The integration, launcher
OAuth/PIN UI, F7 posting command, stored credential fields and bundled JAR have
now been removed together. Ant and Gradle no longer depend on Twitter4J.
Existing player settings ignore the obsolete fields and omit them on the next
save. Screenshot file export remains available through F6.

The removed integration used legacy `uploadMedia()` / `updateStatus()` calls. X
documentation directs Post creation toward API v2. No authenticated posting test
was performed, so do not claim that all credentials/access arrangements are
universally nonfunctional solely from this audit.

Sources:
- [Twitter4J 4.0.4 repository](https://repo.maven.apache.org/maven2/org/twitter4j/twitter4j-core/4.0.4/)
- [X Post endpoint migration](https://docs.x.com/x-api/posts/manage-tweets/migrate/overview)

## Keep Local: Equivalent Current Artifact Not Verified in Central

| Local JAR | Observed version/provenance | Reason |
| --- | --- | --- |
| `jbms-parser.jar` | Project-specific build; bundles Jackson databind/core `2.22.1`, annotations `2.22` | Publish the actual parser build separately; do not substitute an unrelated artifact |
| `jbmstable-parser.jar` | Project-specific build; bundles Jackson `2.9.6` | Same publication issue; also overlaps Jackson packages in jbms-parser |
| `luaj-jse.jar` | Local `luaj-beatoraja` build, commit `fd90e7f855a50b50d8b78b5c600ce4072ebed642`, Maven `0.1.0-SNAPSHOT`, Java 17; see [build record](bundled-luaj.md) | Project-specific VM fixes and optimizations; retain the restricted host facade and sandbox |
| `jportaudio.jar` | No version metadata | Exact upstream revision/build not established; preserve JNI compatibility with shipped native libraries |
| `jflac-codec-1.5.3.jar` | Embedded Maven metadata says `org.jflac:jflac-codec:1.5.3-SNAPSHOT` | Central metadata lists only 1.5.0, 1.5.1 and 1.5.2; 1.5.3 is not available at the expected coordinates |
| `tarsosdsp-latest.jar` | Manifest `2.4-20161208` | Exact artifact not verified in Central; upstream documents its own repository, while third-party forks are not automatically equivalent |
| `java-discord-rpc-2.0.1-all.jar` | Manifest `2.0.1`; includes JNA and platform native binaries | Expected `club.minnced:java-discord-rpc:2.0.1` is absent from Central; upstream used JCenter/JitPack |

This is a retention decision for the current no-version-change migration, not a
claim that these libraries can never be published or replaced. In particular,
the parsers/LuaJ/JPortAudio need reproducible source revisions and
publication/build policies. Junrar is now identified separately above.

Sources:
- [JFLAC Central metadata](https://repo.maven.apache.org/maven2/org/jflac/jflac-codec/maven-metadata.xml)
- [Junrar Central metadata](https://repo.maven.apache.org/maven2/com/github/junrar/junrar/maven-metadata.xml)
- [LuaJ Central metadata](https://repo.maven.apache.org/maven2/org/luaj/luaj-jse/maven-metadata.xml)
- [TarsosDSP upstream setup](https://github.com/JorenSix/TarsosDSP#quickly-getting-started-with-tarsosdsp)
- [TarsosDSP 2.4 upstream release files](https://0110.be/releases/TarsosDSP/TarsosDSP-2.4/)
- [Discord RPC upstream setup](https://github.com/MinnDevelopment/java-discord-rpc#setup)

## Migration Order

1. Completed: Commons Compress, DbUtils, SQLite JDBC and the existing SLF4J API
   moved to Central at the same runtime versions. Subsequently, Compress moved
   to 1.28.0 with its three required Commons dependencies and DbUtils to 1.8.1;
   SQLite later moved to 3.54.1.0 and SLF4J to 2.0.20, with native/database/API
   checks and no logging provider added.
2. Completed: JavaCPP/JavaCV/FFmpeg use Central with transitive dependencies
   disabled, then upgraded to 1.5.14 / 8.1.2 with four matching JavaCPP/FFmpeg
   desktop native classifiers. RAW/BGR conversion, file/stream seek/loop and GL
   playback/lifetime checks cover the migration.
   Packaged-runtime tests cover hashes and contents; real BGA/audio playback on
   target OSes remains a manual check.
3. Completed: Junrar initially used byte-identical Central 7.6.0,
   then moved to 8.1.2 with its SLF4J dependency resolved to 2.0.20. RAR4/RAR5,
   damaged archive handling and RAR5 dictionary/link/split guards are tested.
   Twitter integration has been retired separately.
4. Subsequent version upgrade: libGDX uses 1.14.2 and LWJGL2 2.9.3 from Central;
   legacy controllers, parser builds, custom LuaJ, JPortAudio/JNI, JFLAC snapshot,
   TarsosDSP and Discord RPC remain local. The old nightly files are retained on
   disk only, not on Gradle's classpath.

Do not add Jackson as an external dependency without addressing the two embedded
copies; otherwise dependency resolution may select versions that do not actually
control the loaded classes. The same warning applies to JNA embedded in Discord
RPC and LWJGL classes embedded in the backend JAR.

The native files in `natives/` remain a separate local distribution concern.
JavaFX currently comes from the selected Full JDK 17, not from `lib/`; this audit
does not change that requirement or add OpenJFX dependencies.
