/********************************************************************************
 * Copyright (c) 2023 Contributors to the Eclipse Foundation
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information regarding copyright ownership.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 ********************************************************************************/
package org.eclipse.jifa.hdp.provider;

import org.eclipse.jifa.analysis.ApiService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.apache.commons.io.FileUtils;

public class TestHeapDumpAnalysisApiExecutor {

    @Test
    public void test() {
        HeapDumpAnalysisApiExecutor executor = new HeapDumpAnalysisApiExecutor();
        Assertions.assertEquals("heap-dump", executor.namespace());
        Assertions.assertFalse(HeapDumpAnalysisApiExecutor.runtimeInitialized());
        executor.close();
    }

    @Test
    public void testSupportedApisDoesNotStartHeapDumpRuntime(TestInfo testInfo) throws Exception {
        ProbeResult result = runProbe(SupportedApisLifecycleProbe.class.getName(), testInfo);
        Assertions.assertEquals(0, result.exitCode, result.output);
    }

    @Test
    public void testCloseStopsHeapDumpRuntime(TestInfo testInfo) throws Exception {
        ProbeResult result = runProbe(HeapDumpRuntimeLifecycleProbe.class.getName(), testInfo);
        Assertions.assertEquals(0, result.exitCode, result.output);
    }

    private ProbeResult runProbe(String probeClassName, TestInfo testInfo) throws Exception {
        Path tempDirectory = Files.createTempDirectory("heap-dump-provider-probe-");
        Path jvmTempDirectory = Files.createDirectories(tempDirectory.resolve("jvm-tmp"));
        try {
            Process process = new ProcessBuilder(javaBinary(),
                                                "-Djava.io.tmpdir=" + jvmTempDirectory,
                                                "-cp",
                                                System.getProperty("java.class.path"),
                                                probeClassName,
                                                testInfo.getDisplayName())
                    .redirectErrorStream(true)
                    .start();
            boolean exited = process.waitFor(60, TimeUnit.SECONDS);
            if (!exited) {
                process.destroyForcibly();
                throw new AssertionError("Probe timed out: " + probeClassName);
            }
            String output = readOutput(process);
            return new ProbeResult(process.exitValue(), output);
        } finally {
            FileUtils.deleteQuietly(tempDirectory.toFile());
        }
    }

    private String readOutput(Process process) throws IOException {
        return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private String javaBinary() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    private record ProbeResult(int exitCode, String output) {
    }

    @org.junit.jupiter.api.AfterEach
    public void cleanup() {
        ApiService.getInstance().close();
    }
}
