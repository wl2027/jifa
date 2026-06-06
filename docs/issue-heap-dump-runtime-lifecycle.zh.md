# 标题

heap-dump OSGi runtime 未关闭，导致 Jifa Worker / 测试进程无法自然退出

# 背景

Jifa 的 heap-dump 分析能力通过 `HeapDumpAnalysisApiExecutor` 启动一个 Equinox OSGi runtime，再从其中获取 `HeapDumpAnalyzer.Provider`。

当前实现会在 executor 类初始化阶段直接启动 Equinox runtime，但没有对应的 `stop()` / `waitForStop()` 关闭逻辑。

# 问题描述

当应用启动并加载 `ApiService.getInstance().supportedApis()` 时，`ServiceLoader` 会提前实例化 `HeapDumpAnalysisApiExecutor`。

旧实现中，这一步就会把 Equinox runtime 拉起，并创建名为 `Active Thread: Equinox Container: ...` 的非守护线程。即使应用没有真正执行任何 heap dump 分析，这个线程也会常驻。

Spring 容器关闭时，没有任何地方显式停止该 runtime，因此：

- Worker 进程在任务结束后可能无法自然退出
- 本地调试、单元测试、集成测试后会留下残留 JVM
- IDE 或脚本环境中容易出现“应用逻辑已经结束，但进程仍存活”的现象

# 影响评估

这更像是一个生命周期管理缺陷，而不是每次请求都会无限增长的线程泄露。

当前问题通常表现为：

- 进程持有一个长期存活的非守护 Equinox 线程
- JVM 退出被阻塞
- 本地开发和测试体验受影响

如果 runtime 在应用生命周期内只初始化一次，那么线程数量不一定持续增长；但如果没有显式关闭，它会一直滞留到进程被外部强杀。

# 复现方式

1. 启动 Jifa Worker 或在测试中调用 `ApiService.getInstance().supportedApis()`
2. 观察线程列表，可以看到 `Active Thread: Equinox Container: ...`
3. 关闭 Spring 上下文或结束主流程
4. 进程仍然无法自然退出

# 期望行为

- `supportedApis()` 不应提前启动 heap-dump runtime
- heap-dump runtime 应在真正需要分析时才懒加载
- 应用关闭时应显式停止 Equinox runtime，并等待其非守护线程退出

# 建议修复方向

- 将 `HeapDumpAnalysisApiExecutor` 的 runtime 改为 lazy initialization
- 为 `ApiExecutor` / `ApiService` 增加显式 `close()` 生命周期接口
- 在 server 层通过 Spring `@PreDestroy` 把关闭链路接到应用生命周期
- 增加回归测试，验证：
  - `supportedApis()` 不会启动 heap-dump runtime
  - `close()` 后 Equinox 非守护线程会消失

