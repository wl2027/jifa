/********************************************************************************
 * Copyright (c) 2023, 2024 Contributors to the Eclipse Foundation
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

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.eclipse.jifa.analysis.AbstractApiExecutor;
import org.eclipse.jifa.analysis.listener.ProgressListener;
import org.eclipse.jifa.analysis.support.MethodNameConverter;
import org.eclipse.jifa.hda.api.HeapDumpAnalyzer;
import org.eclipse.osgi.internal.location.EquinoxLocations;
import org.eclipse.osgi.service.datalocation.Location;
import org.osgi.framework.Bundle;
import org.osgi.framework.Constants;
import org.osgi.framework.FrameworkEvent;
import org.osgi.framework.launch.Framework;
import org.osgi.framework.launch.FrameworkFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

@Slf4j
public class HeapDumpAnalysisApiExecutor extends AbstractApiExecutor<HeapDumpAnalyzer> {

    private static final Object RUNTIME_LOCK = new Object();

    private static volatile FrameworkRuntime runtime;

    @Override
    public String namespace() {
        return "heap-dump";
    }

    @Override
    public Predicate<byte[]> matcher() {
        return new Predicate<>() {
            static final String HEADER = "JAVA PROFILE 1.0.2";

            @Override
            public boolean test(byte[] bytes) {
                return bytes.length > HEADER.length() && new String(bytes, 0, HEADER.length()).equals(HEADER);
            }
        };
    }

    @Override
    public boolean needOptionsForAnalysis(Path target) {
        checkExists(target);
        return !indexFile(target).exists() && !errorLogFile(target).exists() && !isActive(target);
    }

    @Override
    public void clean(Path target) {
        super.clean(target);
        File index = indexFile(target);
        if (index.exists()) {
            if (!index.delete()) {
                log.warn("Failed to delete index file: {}", index.getAbsolutePath());
            }
        }
    }

    @Override
    protected MethodNameConverter methodNameConverter() {
        return MethodNameConverter.GETTER_METHOD;
    }

    @Override
    protected HeapDumpAnalyzer buildAnalyzer(Path target, Map<String, String> options, ProgressListener listener) {
        return runtime().provider.provide(target, options, listener);
    }

    @Override
    protected void cachedAnalyzerRemoved(HeapDumpAnalyzer heapDumpAnalyzer) {
        if (heapDumpAnalyzer != null) {
            heapDumpAnalyzer.dispose();
        }
    }

    @Override
    public void close() {
        super.close();
        closeRuntime();
    }

    private File indexFile(Path target) {
        String indexFileNamePrefix;
        String dumpFileName = target.toFile().getName();
        int i = dumpFileName.lastIndexOf('.');
        if (i >= 0) {
            indexFileNamePrefix = dumpFileName.substring(0, i + 1);
        } else {
            indexFileNamePrefix = dumpFileName + '.';
        }
        return target.resolveSibling(indexFileNamePrefix + "index").toFile();
    }

    static boolean runtimeInitialized() {
        return runtime != null;
    }

    private static FrameworkRuntime runtime() {
        FrameworkRuntime current = runtime;
        if (current != null) {
            return current;
        }
        synchronized (RUNTIME_LOCK) {
            current = runtime;
            if (current == null) {
                current = createRuntime();
                runtime = current;
            }
            return current;
        }
    }

    private static void closeRuntime() {
        synchronized (RUNTIME_LOCK) {
            FrameworkRuntime current = runtime;
            runtime = null;
            if (current != null) {
                current.close();
            }
        }
    }

    private static FrameworkRuntime createRuntime() {
        Path tempPath = Path.of(System.getProperty("java.io.tmpdir"));
        Path osgiWorkspace = tempPath.resolve("osgi_workspace");
        Path osgiConfiguration = tempPath.resolve("osgi_configuration");
        Framework framework = null;
        try {
            if (!Files.exists(tempPath)) {
                Files.createDirectories(tempPath);
            }

            deleteQuietly(osgiWorkspace);
            deleteQuietly(osgiConfiguration);

            Map<String, String> config = frameworkConfig(osgiWorkspace, osgiConfiguration);
            framework = ServiceLoader.load(FrameworkFactory.class).iterator().next().newFramework(config);
            framework.start();

            List<Bundle> bundles = installBundles(framework);
            startBundles(bundles);

            HeapDumpAnalyzer.Provider provider = framework.getBundleContext()
                                                          .getService(framework.getBundleContext()
                                                                               .getServiceReference(HeapDumpAnalyzer.Provider.class));
            if (provider == null) {
                throw new IllegalStateException("Failed to load heap dump analyzer provider from OSGi runtime");
            }
            return new FrameworkRuntime(framework, provider, osgiWorkspace, osgiConfiguration);
        } catch (Throwable t) {
            stopFramework(framework);
            deleteQuietly(osgiWorkspace);
            deleteQuietly(osgiConfiguration);
            if (t instanceof RuntimeException rt) {
                throw rt;
            }
            throw new RuntimeException(t);
        }
    }

    private static Map<String, String> frameworkConfig(Path osgiWorkspace, Path osgiConfiguration) {
        Map<String, String> config = new HashMap<>();
        config.put(Constants.FRAMEWORK_STORAGE_CLEAN, Constants.FRAMEWORK_STORAGE_CLEAN_ONFIRSTINIT);
        config.put(Constants.FRAMEWORK_SYSTEMPACKAGES_EXTRA, String.join(",", frameworkSystemPackages()));
        config.put(EquinoxLocations.PROP_INSTANCE_AREA_DEFAULT, osgiWorkspace.toString());
        config.put(Location.CONFIGURATION_AREA_TYPE, osgiConfiguration.toString());
        return config;
    }

    private static String[] frameworkSystemPackages() {
        String apiBase = "org.eclipse.jifa.hda.api";
        String commonBase = "org.eclipse.jifa.common";
        String analysisBase = "org.eclipse.jifa.analysis";
        return new String[]{
                apiBase,
                commonBase,
                commonBase + ".annotation",
                commonBase + ".domain.exception",
                commonBase + ".domain.request",
                commonBase + ".domain.vo",
                commonBase + ".enums",
                commonBase + ".util",
                analysisBase,
                analysisBase + ".annotation",
                analysisBase + ".cache",
                analysisBase + ".listener",
                analysisBase + ".support",
                analysisBase + ".util",
                "net.sf.cglib.beans",
                "net.sf.cglib.core",
                "net.sf.cglib.core.internal",
                "net.sf.cglib.proxy",
                "net.sf.cglib.reflect",
                "net.sf.cglib.transform",
                "net.sf.cglib.transform.impl",
                "net.sf.cglib.util",
                "org.apache.commons.lang3"
        };
    }

    private static List<Bundle> installBundles(Framework framework) throws Throwable {
        List<String> dependencies;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(Objects.requireNonNull(HeapDumpAnalysisApiExecutor.class.getClassLoader().getResourceAsStream("mat-deps/list"))))) {
            dependencies = Arrays.asList(br.readLine().split(","));
        }

        List<Bundle> bundles = new ArrayList<>();
        for (String dependency : dependencies) {
            if (!dependency.startsWith("org.eclipse.osgi-")) {
                URL resource = HeapDumpAnalysisApiExecutor.class.getClassLoader().getResource("mat-deps/" + dependency);
                try {
                    assert resource != null;
                    bundles.add(framework.getBundleContext().installBundle(resource.toString()));
                } catch (Throwable t) {
                    log.error("Failed to install bundle: {}", dependency);
                    throw t;
                }
            }
        }
        return bundles;
    }

    private static void startBundles(List<Bundle> bundles) throws Exception {
        List<String> validNames = new ArrayList<>();
        validNames.add("org.apache.felix.scr");
        validNames.add("org.eclipse.equinox.event");
        validNames.add("org.eclipse.jifa.hda.implementation");

        for (Bundle bundle : bundles) {
            if (validNames.contains(bundle.getSymbolicName())) {
                log.debug("starting bundle: {}", bundle);
                bundle.start();
            }
        }
    }

    private static void stopFramework(Framework framework) {
        if (framework == null) {
            return;
        }
        try {
            framework.stop();
            FrameworkEvent event = framework.waitForStop(TimeUnit.SECONDS.toMillis(10));
            if (event != null && event.getType() == FrameworkEvent.WAIT_TIMEDOUT) {
                log.warn("Timed out while stopping heap dump OSGi runtime");
            }
        } catch (Throwable t) {
            log.warn("Failed to stop heap dump OSGi runtime cleanly", t);
        }
    }

    private static void deleteQuietly(Path path) {
        if (path != null && Files.exists(path)) {
            FileUtils.deleteQuietly(path.toFile());
        }
    }

    private static final class FrameworkRuntime {

        private final Framework framework;

        private final HeapDumpAnalyzer.Provider provider;

        private final Path osgiWorkspace;

        private final Path osgiConfiguration;

        private FrameworkRuntime(Framework framework,
                                 HeapDumpAnalyzer.Provider provider,
                                 Path osgiWorkspace,
                                 Path osgiConfiguration) {
            this.framework = framework;
            this.provider = provider;
            this.osgiWorkspace = osgiWorkspace;
            this.osgiConfiguration = osgiConfiguration;
        }

        private void close() {
            stopFramework(framework);
            deleteQuietly(osgiWorkspace);
            deleteQuietly(osgiConfiguration);
        }
    }
}
