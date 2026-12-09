# Optional Bundled IR JARs

Place reviewed IR implementations and private dependency JARs directly in
`trusted_ir/`, then explicitly enable packaging:

```sh
./gradlew fatJar distZip -PincludeTrustedIr=true
```

The option is off by default. It replaces the Mocha-only `includeMocha` option;
move/copy the input from `lib/beatoraja-mocha.jar` to `trusted_ir/`.
Enabling the option with no JARs is an error. Neither `trusted_ir/`, `ir/` nor
arbitrary `lib/` contents are implicitly added to the application's dependencies.
Only direct `.jar` and `.JAR` files are included, in filename order. Symlinks,
case-insensitive duplicate filenames and nonportable names are rejected.

## Packaging

- `fatJar` preserves each original JAR, including manifests, resources, service
  declarations, signatures and multi-release entries, byte-for-byte under
  `META-INF/beatoraja/bundled-ir/jars/`. Nothing inside an IR JAR is flattened
  into the application or its service registry.
- A deterministic `index.bin` records a BIR1 version header, count and
  `(filename, byte length, SHA-256)` records using Java data-stream encoding.
  SHA-256 values are also listed in `META-INF/beatoraja/dependencies.txt`.
- `distZip`, `distTar`, `installDist` remain thin distributions. Enabled inputs
  are copied unchanged to `ir/`, never `lib/`.
- `jar` remains the ordinary thin application JAR. `run -PincludeTrustedIr=true`
  passes the inputs via the existing external worker classpath, not the parent
  classpath. Ant is unchanged.

The index is limited to 64 KiB, 128 archives, 512 MiB per archive and 1 GiB total.
Filenames may contain ASCII letters/digits, spaces, dots, underscores, hyphens
and parentheses, must start with a letter/digit and end in `.jar` (any case).
The build never loads an IR class. Ordinary dependency JARs containing IR
classes remain prohibited as Fat JAR merge inputs. Inputs cannot supply their
own reserved bundled-IR resources. Helper JARs need not implement IRConnection.

## Runtime Boundary

Only the application's own code source is consulted for the index and nested
JARs; resources in external JARs cannot spoof bundled discovery. The parent
parses a bounded index but never defines or initializes an IR implementation.
There is no Mocha-specific runtime class name, namespace or IR-name allowlist.

Before each metadata/API worker starts, original archives are streamed to a
fresh private temporary directory and their sizes and hashes are verified.
The directory has owner-only POSIX permissions where supported; on Windows
it inherits the user's temporary-directory ACL. No shared extraction cache is
reused. These paths are added only to that child's plugin/application command
line, never to the parent classpath or parent plugin property.

Normal legacy worker discovery handles IR implementations, subpackages and
helper JARs. The parent still uses `IsolatedIRConnection`; metadata and static
NAME/HOME access happen in the worker, and the parent Class-returning API
remains unavailable. Core application classes precede plugins. Bundled archives
precede ordinary external IR JARs, so an external copy of the same fully
qualified implementation does not override or register the bundled class twice.

Temporary archives are removed after worker exit, forced termination or failed
startup/extraction. JVM shutdown also stops bundled workers and attempts cleanup.
An OS/JVM crash or forced kill of the parent can leave temporary files behind;
they are never reused. Private helper dependencies should be included in the
same input directory; relative manifest Class-Path references between included
JARs preserve their filenames. This does not fetch missing dependencies.

The checksum detects corruption, not authorship. Review the input before
release. Process/classpath isolation is not an OS sandbox: IR code still has
the user's filesystem/network permissions inside its worker.

## Verification

```sh
./gradlew build distZip fatJarSmokeTest packagedZipSmokeTest
./gradlew build distZip fatJarSmokeTest packagedZipSmokeTest -PincludeTrustedIr=true
```

`regressionBundledIRTest` covers bounded/malformed indexes, traversal, duplicate
names, missing/corrupt archives, checksums, private extraction and cleanup.
`regressionBundledIRIntegrationTest` uses multiple synthetic IR/helper JARs and
real child JVMs to check private resources/services, worker-only metadata/login,
exactly one score send, external-IR coexistence, legacy parent-classpath cleanup,
spoofed external indexes, normal/forced worker exit and startup-failure cleanup.

When enabled, `fatJarSmokeTest` compares original nested and ZIP archive bytes,
checks that private IR/helper classes cannot be loaded in the parent, requests
metadata through a real worker, and tests Mocha's pure URL generation when that
implementation is present. It never authenticates or submits a real score.
Native probes run on the current OS only. Real-server operations and other OS
devices remain separate manual checks.
