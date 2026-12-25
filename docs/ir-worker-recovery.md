# Isolated IR worker recovery

## Authentication and lifetime

Each connection serializes its requests. A worker generation owns its own pipes
and daemon I/O executor; blocked reads from an old generation cannot consume a
new worker's response. The 30-second RPC timeout includes writing and flushing
the request as well as waiting for a complete response line.

After a successful explicit login, the proxy keeps a private copy of the account
in memory only. A replacement worker must successfully log in before subsequent
API calls are dispatched. Credentials are not written to diagnostic logs or new
files. Explicit failed login clears the saved account and discards that worker;
failed automatic reauthentication prevents the original call from being sent.
close() clears the account and permanently closes the proxy.

On timeout, EOF, broken protocol or I/O failure, the generation is invalidated.
The worker (and observable descendants) is forcibly terminated BEFORE pipe close.
Request cancellation alone cannot interrupt every blocking Java pipe operation.
Pipe close runs on a daemon cleanup thread, with bounded process/thread waits
(up to three additional seconds). Exceptional OS cleanup delays are warned about;
callers do not wait forever on a BufferedReader monitor. Concurrent close does
not acquire the request lock. Process startup and JSON parsing are outside the
RPC wait; reauthentication and the original call have separate timeout budgets.

IRConnection, IRResponse and the worker's existing request/response wire format
are unchanged. Existing JARs do not need to implement a new method or subtype.
This restores worker-local sessions; it does not automatically resolve server
session expiration while the same worker remains alive.

## Submission safety

No original RPC is automatically replayed after failure. After an attempted chart
or course submission, any failure is conservatively returned as the additive
IRSubmissionResponse subtype. A negative legacy IRResponse can itself hide an
HTTP timeout after the server committed the score, so it is not treated as proof
of rejection. Both result queues remove these ambiguous submissions from automatic
retry, log a warning, and refuse to call send() again on that same status.

Failure before the submission is dispatched (e.g. rejected reauthentication) is
not marked ambiguous; ordinary retry handling is retained. Successful submission
semantics are unchanged. Do not blindly retry an ambiguous score manually:
check the IR first. Strict exactly-once delivery needs server-side idempotency;
the legacy API cannot provide that guarantee.

## Optional tables

The table request of every logged-in IR runs once on its own daemon thread, not inside
BarManager's synchronous startup, so a slow IR does not delay the others. Tables are
listed in the order of the IRs, not of their answers; tables of the same name show the
name of their IR. Only metadata is produced in the worker thread.
MusicSelector.render drains completion on the selection/render thread, builds
TableBars there and appends them after local tables. At the root it refreshes bars
using existing cursor preservation; inside a folder it does not navigate or rebuild
that folder. Failure retains local tables. Disposal cancels the load and suppresses
late results without closing the shared IR connection.

Initial IR login is still synchronous, as before. This change removes optional
table/network waits from selection initialization, not every startup network call.

## Verification

```sh
./gradlew regressionIsolatedIRConnectionTest regressionIRTableLoaderTest regressionIRSubmissionRetryTest
./gradlew build packagedZipSmokeTest
```

These tests run child JVMs with a legacy-method-only fixture and the real worker
protocol: successful login, crash/idle death/read/write timeout, successful/rejected
reauthentication, concurrent requests/close, broken responses and ambiguous sends.
They verify process/I/O-thread termination, both result queues, optional API defaults,
nonblocking table fetch, late disposal and render-thread table publication while
retaining local tables/folder/cursor. No real accounts or IR servers are used.

Actual Mocha/BMS-IR/MinIR server availability, credentials, session behavior,
HTTP/proxy timing and Windows/Linux process behavior still require target-system
acceptance. Do not infer live-service compatibility solely from a fixture pass.
