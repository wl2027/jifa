# 标题

fix: close heap-dump OSGi runtime on shutdown and make runtime lazy

# 变更摘要

这个 PR 修复了 Jifa heap-dump 分析链路中的 runtime 生命周期问题。

旧实现会在 `HeapDumpAnalysisApiExecutor` 初始化时立即启动 Equinox runtime，并留下非守护线程；应用关闭时没有对称关闭逻辑，导致 Worker / 测试 JVM 无法自然退出。

本次修复将 heap-dump runtime 改为懒加载，并把关闭动作接入 `ApiService` 与 Spring 生命周期。

# 主要改动

1. `HeapDumpAnalysisApiExecutor`

- 移除静态初始化即启动 runtime 的逻辑
- 引入 lazy runtime 初始化
- 增加显式 `close()`，在关闭时停止 Equinox runtime 并清理临时 OSGi 目录

2. `ApiExecutor` / `ApiService`

- 为分析执行器和服务增加统一的 `close()` 生命周期接口
- `ApiServiceImpl.close()` 会遍历所有 executor 并释放其资源
- `AbstractApiExecutor.close()` 会失效缓存 analyzer，释放已有分析实例

3. Server 生命周期

- 在 `AnalysisApiServiceImpl` 中增加 `@PreDestroy`
- Spring 容器销毁时自动调用 `apiService.close()`

4. 回归测试

- 新增子 JVM probe，验证 `supportedApis()` 不会提前启动 heap-dump runtime
- 新增子 JVM probe，验证触发 heap-dump runtime 后，`close()` 会让 Equinox 非守护线程退出
- 新增 server 生命周期测试，验证 `destroy()` 会调用 `apiService.close()`
- 修复 probe 测试基座，确保子 JVM 使用的 `java.io.tmpdir` 目录会预先创建并在结束后清理

# 验证结果

本地通过手工编译与自动化验证执行了以下回归检查：

- `TestHeapDumpAnalysisApiExecutor.test`
- `TestHeapDumpAnalysisApiExecutor.testSupportedApisDoesNotStartHeapDumpRuntime`
- `TestHeapDumpAnalysisApiExecutor.testCloseStopsHeapDumpRuntime`
- `TestAnalysisApiServiceLifecycle.testDestroyClosesApiService`
- `TestAnalysisApiServiceLifecycle.testDestroyAllowsMissingApiService`

验证结论：

- `supportedApis()` 不再提前启动 Equinox runtime
- heap-dump runtime 在首次真实分析前保持未初始化
- 调用 `close()` 后，`Active Thread: Equinox Container: ...` 非守护线程会退出
- Spring 销毁回调会触发 `apiService.close()`

# 风险说明

本次修改引入了明确的关闭语义，但没有改变正常分析 API 的对外行为。

风险主要集中在：

- runtime 从“启动即初始化”变为“首次使用时初始化”
- analyzer 缓存会在 `close()` 时统一失效

这些变化都已被回归测试覆盖。

