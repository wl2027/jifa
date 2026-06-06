/********************************************************************************
 * Copyright (c) 2026 Contributors to the Eclipse Foundation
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

import com.sun.management.HotSpotDiagnosticMXBean;
import org.apache.commons.io.FileUtils;
import org.eclipse.jifa.analysis.ApiService;
import org.eclipse.jifa.analysis.listener.ProgressListener;
import org.eclipse.jifa.hda.api.HeapDumpAnalyzer;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

public class HeapDumpRuntimeLifecycleProbe {

    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("heap-dump-runtime-probe");
        try {
            Path heapFile = directory.resolve("probe.hprof");
            dumpHeap(heapFile);

            HeapDumpAnalysisApiExecutor executor = new HeapDumpAnalysisApiExecutor();
            HeapDumpAnalyzer analyzer = buildAnalyzer(executor, heapFile);
            analyzer.dispose();

            if (!hasEquinoxThread()) {
                throw new IllegalStateException("Expected Equinox runtime thread after heap dump runtime initialization");
            }

            ApiService.getInstance().close();
            waitForEquinoxShutdown();

            if (HeapDumpAnalysisApiExecutor.runtimeInitialized()) {
                throw new IllegalStateException("Heap dump runtime should be cleared after close()");
            }
        } finally {
            ApiService.getInstance().close();
            FileUtils.deleteQuietly(directory.toFile());
        }
    }

    private static HeapDumpAnalyzer buildAnalyzer(HeapDumpAnalysisApiExecutor executor, Path heapFile) throws Exception {
        Method buildAnalyzer = HeapDumpAnalysisApiExecutor.class.getDeclaredMethod("buildAnalyzer", Path.class, Map.class, ProgressListener.class);
        buildAnalyzer.setAccessible(true);
        return (HeapDumpAnalyzer) buildAnalyzer.invoke(executor,
                                                       heapFile,
                                                       Collections.emptyMap(),
                                                       ProgressListener.NoOpProgressListener);
    }

    private static void dumpHeap(Path heapFile) throws Exception {
        HotSpotDiagnosticMXBean mxBean = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
        mxBean.dumpHeap(heapFile.toString(), false);
    }

    private static void waitForEquinoxShutdown() throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (System.nanoTime() < deadline) {
            if (!hasEquinoxThread()) {
                return;
            }
            Thread.sleep(100);
        }
        throw new IllegalStateException("Equinox runtime thread is still alive after close()");
    }

    private static boolean hasEquinoxThread() {
        return Thread.getAllStackTraces()
                     .keySet()
                     .stream()
                     .anyMatch(thread -> !thread.isDaemon() && thread.getName().startsWith("Active Thread: Equinox Container:"));
    }
}
