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

import org.eclipse.jifa.analysis.ApiService;

public class SupportedApisLifecycleProbe {

    public static void main(String[] args) {
        ApiService service = ApiService.getInstance();
        service.supportedApis();
        if (HeapDumpAnalysisApiExecutor.runtimeInitialized()) {
            throw new IllegalStateException("Heap dump runtime should stay lazy during supportedApis()");
        }
        service.close();
    }
}
