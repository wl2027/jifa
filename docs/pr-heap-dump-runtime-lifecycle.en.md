# Title

fix: close heap-dump OSGi runtime on shutdown and make runtime lazy

# Summary

This PR fixes the heap dump runtime lifecycle issue in Jifa.

Previously, `HeapDumpAnalysisApiExecutor` started the Equinox runtime during initialization and left a non-daemon thread alive. Since there was no matching shutdown path, worker and test JVMs could remain alive even after application logic had finished.

This change makes the heap dump runtime lazy and wires explicit shutdown into `ApiService` and the Spring lifecycle.

# Main changes

1. `HeapDumpAnalysisApiExecutor`

- remove eager static runtime startup
- introduce lazy runtime initialization
- add explicit `close()` to stop Equinox and clean temporary OSGi directories

2. `ApiExecutor` / `ApiService`

- add unified `close()` lifecycle hooks
- make `ApiServiceImpl.close()` close all loaded executors
- make `AbstractApiExecutor.close()` invalidate cached analyzers and release existing analysis instances

3. Server lifecycle

- add `@PreDestroy` to `AnalysisApiServiceImpl`
- call `apiService.close()` when the Spring container is shutting down

4. Regression tests

- add a subprocess probe to verify that `supportedApis()` does not start the heap dump runtime
- add a subprocess probe to verify that `close()` stops the Equinox non-daemon thread after runtime initialization
- add a server lifecycle test to verify that `destroy()` calls `apiService.close()`
- harden the probe test harness so the child JVM temp directory is created before use and cleaned up afterwards

# Verification

The following regression checks were compiled and executed locally through manual automated verification:

- `TestHeapDumpAnalysisApiExecutor.test`
- `TestHeapDumpAnalysisApiExecutor.testSupportedApisDoesNotStartHeapDumpRuntime`
- `TestHeapDumpAnalysisApiExecutor.testCloseStopsHeapDumpRuntime`
- `TestAnalysisApiServiceLifecycle.testDestroyClosesApiService`
- `TestAnalysisApiServiceLifecycle.testDestroyAllowsMissingApiService`

Verified outcomes:

- `supportedApis()` no longer starts the Equinox runtime eagerly
- the heap dump runtime remains uninitialized until first real analysis usage
- after `close()`, the `Active Thread: Equinox Container: ...` non-daemon thread terminates
- Spring destruction now triggers `apiService.close()`

# Risk notes

This change introduces explicit shutdown semantics without changing the external analysis API behavior.

The main behavioral differences are:

- runtime initialization moves from eager startup to first-use lazy startup
- analyzer caches are invalidated when `close()` is invoked

These changes are covered by the added regression tests.
