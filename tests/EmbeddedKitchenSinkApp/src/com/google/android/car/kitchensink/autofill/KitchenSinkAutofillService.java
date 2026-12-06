/*
 * Copyright (C) 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.google.android.car.kitchensink.autofill;

import android.app.assist.AssistStructure;
import android.app.assist.AssistStructure.ViewNode;
import android.os.CancellationSignal;
import android.os.Process;
import android.service.autofill.AutofillService;
import android.service.autofill.Dataset;
import android.service.autofill.FillCallback;
import android.service.autofill.FillContext;
import android.service.autofill.FillRequest;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveCallback;
import android.service.autofill.SaveRequest;
import android.util.Log;
import android.view.View;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.widget.RemoteViews;

import com.google.android.car.kitchensink.R;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

public final class KitchenSinkAutofillService extends AutofillService {

    private static final String TAG = KitchenSinkAutofillService.class.getSimpleName();

    private final AtomicInteger mNumberFillRequests = new AtomicInteger();
    private final AtomicInteger mNumberSaveRequests = new AtomicInteger();
    private final int mUserId = Process.myUserHandle().getIdentifier();

    @Override
    public void onConnected() {
        Log.d(TAG, "onConnected() for user " + mUserId);
        super.onConnected();
    }

    @Override
    public void onDisconnected() {
        Log.d(TAG, "onDisconnected() for user " + mUserId);
        super.onDisconnected();
    }

    @Override
    public void onFillRequest(FillRequest request, CancellationSignal cancellationSignal,
            FillCallback callback) {
        int callNumber = mNumberFillRequests.incrementAndGet();
        Log.d(TAG, "onFillRequest#" + callNumber + " for user " + mUserId);

        List<FillContext> contexts = request.getFillContexts();
        AssistStructure structure = contexts.get(contexts.size() - 1).getStructure();

        List<ViewNode> fields = new ArrayList<>();
        identifyFillableFields(structure, fields);

        if (fields.isEmpty()) {
            Log.d(TAG, "No fillable fields found");
            callback.onSuccess(null);
            return;
        }

        FillResponse.Builder responseBuilder = new FillResponse.Builder();

        // Dataset 1: Sample Data
        Dataset.Builder dataset1 = new Dataset.Builder();
        boolean hasData1 = false;
        for (ViewNode node : fields) {
            AutofillId id = node.getAutofillId();
            String hint = getHint(node);
            String value = getSampleValue1(hint);
            if (value != null) {
                RemoteViews presentation = createPresentation(value);
                dataset1.setValue(id, AutofillValue.forText(value), presentation);
                hasData1 = true;
            }
        }
        if (hasData1) {
            responseBuilder.addDataset(dataset1.build());
        }

        // Dataset 2: Alternative Data
        Dataset.Builder dataset2 = new Dataset.Builder();
        boolean hasData2 = false;
        for (ViewNode node : fields) {
            AutofillId id = node.getAutofillId();
            String hint = getHint(node);
            String value = getSampleValue2(hint);
            if (value != null) {
                RemoteViews presentation = createPresentation(value);
                dataset2.setValue(id, AutofillValue.forText(value), presentation);
                hasData2 = true;
            }
        }
        if (hasData2) {
            responseBuilder.addDataset(dataset2.build());
        }

        callback.onSuccess(responseBuilder.build());
    }

    private void identifyFillableFields(AssistStructure structure, List<ViewNode> fields) {
        int nodes = structure.getWindowNodeCount();
        for (int i = 0; i < nodes; i++) {
            AssistStructure.WindowNode windowNode = structure.getWindowNodeAt(i);
            ViewNode rootNode = windowNode.getRootViewNode();
            identifyFillableFields(rootNode, fields);
        }
    }

    private void identifyFillableFields(ViewNode node, List<ViewNode> fields) {
        if (node.getAutofillType() != View.AUTOFILL_TYPE_NONE) {
            fields.add(node);
        }
        int children = node.getChildCount();
        for (int i = 0; i < children; i++) {
            identifyFillableFields(node.getChildAt(i), fields);
        }
    }

    private String getHint(ViewNode node) {
        String[] hints = node.getAutofillHints();
        if (hints != null && hints.length > 0) {
            return hints[0].toLowerCase(Locale.ROOT);
        }
        String idEntry = node.getIdEntry();
        if (idEntry != null) {
            return idEntry.toLowerCase(Locale.ROOT);
        }
        CharSequence hint = node.getHint();
        if (hint != null) {
            return hint.toString().toLowerCase(Locale.ROOT);
        }
        return "";
    }

    private String getSampleValue1(String hint) {
        if (hint.contains("email")) return "test@example.com";
        if (hint.contains("password")) return "password123";
        if (hint.contains("phone")) return "555-1234";
        if (hint.contains("name") || hint.contains("person")) return "John Doe";
        if (hint.contains("address") || hint.contains("postal")) return "1600 Amphitheatre Pkwy";
        if (hint.contains("plain_text")) return "Sample Text";
        return "Value 1";
    }

    private String getSampleValue2(String hint) {
        if (hint.contains("email")) return "another@example.com";
        if (hint.contains("password")) return "secret456";
        if (hint.contains("phone")) return "555-5678";
        if (hint.contains("name") || hint.contains("person")) return "Jane Smith";
        if (hint.contains("address") || hint.contains("postal")) return "1 Infinite Loop";
        if (hint.contains("plain_text")) return "Another Text";
        return "Value 2";
    }

    private RemoteViews createPresentation(String text) {
        RemoteViews presentation = new RemoteViews(getPackageName(), R.layout.list_item);
        presentation.setTextViewText(android.R.id.text1, text);
        return presentation;
    }

    @Override
    public void onSaveRequest(SaveRequest request, SaveCallback callback) {
        int callNumber = mNumberSaveRequests.incrementAndGet();
        Log.d(TAG, "onSaveRequest#" + callNumber + " for user " + mUserId);
        callback.onSuccess();
    }

    @Override
    protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        boolean quiet = false;
        if (args != null && args.length > 0) {
            switch (args[0]) {
                case "-q":
                    quiet = true;
                    break;
            }
        }

        pw.printf("user id: %d\n", mUserId);
        pw.printf("# fill requests: %d\n", mNumberFillRequests.get());
        pw.printf("# save requests: %d\n", mNumberSaveRequests.get());

        if (quiet) {
            Log.d(TAG, "dump() calling with -q, skipping super's");
            return;
        }

        pw.println();
        super.dump(fd, pw, args);
    }
}
