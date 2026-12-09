# IR worker isolation

## Class loading

- Install unchanged legacy IR JARs and their helper JARs in `ir/`. Only the worker JVM receives these files on its classpath.
- `-Dbeatoraja.ir.classpath=<paths>` optionally supplies additional JARs or class directories. Separate paths using the platform classpath separator. Directory discovery includes subpackages.
- The parent reads `NAME` and optional `HOME` through a short-lived metadata worker, without loading the implementation or constructing an IR connection. Discovery has a 30-second timeout and a 1 MiB output limit. Failure leaves the IR list empty and logs a warning.
- Legacy launches with IR JARs explicitly on `-cp` restart through a cleaned application classpath before application startup. The supported entry point is `bms.player.beatoraja.DesktopLauncher`; generated Gradle scripts already use it. Do not add IR JARs to application dependencies or module paths.
- A manifest `Class-Path` that references an IR JAR (including indirect references) is refused, because filtering `-cp` cannot remove implicit manifest entries. Remove the offending manifest entry. Merging IR implementations into the application JAR is not supported.

## Compatibility and protocol

- The `IRConnection` interface and its data classes remain unchanged. Existing login, score submission, worker reauthentication and ambiguous-submission handling continue to use the same RPC methods. Requests are not automatically resubmitted.
- `IRConnectionManager.getIRConnectionClass()` remains available to legacy code running inside a worker. In the parent it throws `IllegalStateException`; use `hasIRConnection()` to test availability without receiving a plugin class.
- Both endpoints disable libGDX JSON dynamic type names. A JSON `class` member is ignored, including nested DTOs. Objects are instantiated only according to the explicitly declared protocol types. Unknown fields remain ignored for compatibility.
- The discovery limit does not apply to normal rival-score responses.

## Security boundary

This is process and class-loading isolation, **not an OS sandbox**. Workers run with the current user's file and network permissions. A malicious IR JAR can still access credentials sent to that worker, modify writable application files (including `beatoraja.jar`), or spawn processes. Install only trusted IR JARs. Preventing those actions requires additional OS-level sandboxing and/or read-only application permissions.

Classpath cleanup runs when the application entry point executes. It cannot undo code already executed by JVM agents, injected native code, an externally supplied classloader, or startup hooks before `main`.

## Verification

- `./gradlew regressionIRWorkerSecurityTest regressionIRConnectionManagerTest regressionIsolatedIRConnectionTest`
- `./gradlew build distZip`

Tests use temporary marker JARs and local subprocesses, not real accounts or servers. They cover parent class invisibility, worker-only static initialization, metadata without constructor invocation, ordinary DTO exclusion, directory and legacy classpath discovery, ignored dynamic JSON types at the wire boundary, discovery timeout cleanup, and the existing recovery/no-duplicate-submission scenarios. The distribution smoke test repeats the parent/worker flow using libraries extracted from the actual ZIP.

Windows launcher execution, external OpenJFX installations and real third-party IR servers require separate machine testing; synthetic legacy plugins do not prove all vendor-specific behavior.
