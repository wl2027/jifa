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
package org.eclipse.jifa.server.service.impl;

import org.eclipse.jifa.analysis.ApiService;
import org.eclipse.jifa.server.service.FileService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

public class TestAnalysisApiServiceLifecycle {

    @Test
    public void testDestroyClosesApiService() throws Exception {
        AnalysisApiServiceImpl service = new AnalysisApiServiceImpl(Mockito.mock(FileService.class), null, null, null);
        ApiService apiService = Mockito.mock(ApiService.class);

        Field apiServiceField = AnalysisApiServiceImpl.class.getDeclaredField("apiService");
        apiServiceField.setAccessible(true);
        apiServiceField.set(service, apiService);

        Method destroy = AnalysisApiServiceImpl.class.getDeclaredMethod("destroy");
        destroy.setAccessible(true);
        destroy.invoke(service);

        Mockito.verify(apiService).close();
    }

    @Test
    public void testDestroyAllowsMissingApiService() throws Exception {
        AnalysisApiServiceImpl service = new AnalysisApiServiceImpl(Mockito.mock(FileService.class), null, null, null);

        Method destroy = AnalysisApiServiceImpl.class.getDeclaredMethod("destroy");
        destroy.setAccessible(true);
        destroy.invoke(service);
    }
}
