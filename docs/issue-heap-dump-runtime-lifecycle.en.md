# Title

Heap dump OSGi runtime is never closed, preventing Jifa worker/test JVMs from exiting cleanly

# Background

Jifa's heap dump analysis starts an Equinox OSGi runtime inside `HeapDumpAnalysisApiExecutor` and retrieves `HeapDumpAnalyzer.Provider` from that runtime.

The current implementation starts the Equinox runtime during executor class initialization, but there is no matching `stop()` / `waitForStop()` lifecycle handling.

# Problem

When the application loads `ApiService.getInstance().supportedApis()`, `ServiceLoader` eagerly instantiates `HeapDumpAnalysisApiExecutor`.

With the old implementation, this immediately starts the Equinox runtime and creates a non-daemon thread named `Active Thread: Equinox Container: ...`, even if no heap dump analysis is actually executed.

When the Spring context shuts down, nothing explicitly stops that runtime. As a result:

- worker processes may fail to exit naturally after work is done
- local debugging, unit tests, and integration tests can leave lingering JVMs behind
- IDE and script-based workflows may observe "application finished, process still alive"

# Impact

This is primarily a lifecycle management bug rather than an unbounded per-request thread leak.

In practice, the symptom is:

- one long-lived non-daemon Equinox thread remains alive
- JVM shutdown is blocked
- local development and test workflows are affected

If the runtime is only initialized once per process, thread count may not keep growing, but the thread still remains stuck until the process is forcibly terminated.

# Reproduction

1. Start a Jifa worker, or call `ApiService.getInstance().supportedApis()` in a test
2. Inspect the thread list and observe `Active Thread: Equinox Container: ...`
3. Shut down the Spring context or finish the main application flow
4. The JVM does not exit naturally

# Expected behavior

- `supportedApis()` should not eagerly start the heap dump runtime
- the heap dump runtime should be initialized lazily on first real analysis usage
- application shutdown should explicitly stop the Equinox runtime and wait for its non-daemon thread to terminate

# Proposed fix

- make the heap dump runtime lazy in `HeapDumpAnalysisApiExecutor`
- add explicit `close()` hooks to `ApiExecutor` and `ApiService`
- bridge shutdown through Spring `@PreDestroy` in the server layer
- add regression tests to verify:
  - `supportedApis()` does not start the heap dump runtime
  - `close()` stops the Equinox non-daemon thread

