/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.automotive;

import static android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
import static android.view.WindowManager.LayoutParams.FLAG_SPLIT_TOUCH;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.util.Log;
import android.util.SparseArray;
import android.view.SurfaceControl;
import android.view.SurfaceControlViewHost;
import android.view.WindowManager;
import android.window.SurfaceSyncGroup;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.utils.Slogf;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A class for managing a set of atomic changes to multiple {@link AutoDecor} instances.
 * This class uses a {@link SurfaceSyncGroup} to ensure that all changes are applied
 * synchronously.
 */
public class AutoSurfaceTransaction {
    private static final String TAG = "AutoSurfaceTransaction";
    private static final boolean DBG = Log.isLoggable(TAG, Log.DEBUG);
    private final AutoTaskRepository mAutoTaskRepository;

    private SurfaceSyncGroup mSurfaceSyncGroup;

    private final String mTransactionName;

    private final HashMap<AutoDecor, AutoDecorPendingChanges> mPendingAutoDecors = new HashMap<>();
    private final SparseArray<TaskStackPendingChanges> mPendingTaskStackChanges =
            new SparseArray<>();

    // Same AutoSurfaceTransaction can be reused after apply. The counter is to update the
    // TransactionName for debugging and tracking.
    private int mCounter = 1;
    private SurfaceControl.Transaction mTransaction;

    /**
     * Constructs a new AutoSurfaceTransaction with the given name.
     * @param transactionName The name of the transaction.
     */
    AutoSurfaceTransaction(String transactionName, AutoTaskRepository autoTaskRepository) {
        this(transactionName, new SurfaceSyncGroup(transactionName),
                new SurfaceControl.Transaction(), autoTaskRepository);
    }

    @VisibleForTesting
    AutoSurfaceTransaction(String transactionName, SurfaceSyncGroup surfaceSyncGroup,
            SurfaceControl.Transaction transaction, AutoTaskRepository autoTaskRepository) {
        mTransactionName = transactionName;
        mSurfaceSyncGroup = surfaceSyncGroup;
        mTransaction = transaction;
        mAutoTaskRepository = autoTaskRepository;
    }

    private String getTransactionName() {
        return mTransactionName + "-" + mCounter++;
    }

    /**
     * Applies all pending changes in this transaction. This method synchronizes all the changes
     * using a {@link SurfaceSyncGroup} and updates the state of all affected {@link AutoDecor}s.
     */
    public void apply() {
        if (mSurfaceSyncGroup != null && mTransaction != null) {
            mSurfaceSyncGroup.addTransaction(mTransaction);
            mSurfaceSyncGroup.markSyncReady();
        } else {
            Slogf.w(TAG, "Skipping SurfaceSyncGroup synchronization in apply: "
                    + "mSurfaceSyncGroup=%s, mTransaction=%s", mSurfaceSyncGroup, mTransaction);
        }
        // Update all the Decors state
        for (Map.Entry<AutoDecor, AutoDecorPendingChanges> entry : mPendingAutoDecors.entrySet()) {
            AutoDecor decor = entry.getKey();
            AutoDecorPendingChanges decorPendingChanges = entry.getValue();
            decorPendingChanges.applyChanges(decor);
        }

        // Apply pending task changes to repository
        for (int i = 0; i < mPendingTaskStackChanges.size(); i++) {
            int taskId = mPendingTaskStackChanges.keyAt(i);
            TaskStackPendingChanges changes = mPendingTaskStackChanges.valueAt(i);
            changes.applyChanges(taskId, mAutoTaskRepository);
        }

        mPendingAutoDecors.clear();
        mPendingTaskStackChanges.clear();
        if (mSurfaceSyncGroup != null) {
            mSurfaceSyncGroup = new SurfaceSyncGroup(getTransactionName());
        }
        if (mTransaction != null) {
            mTransaction = new SurfaceControl.Transaction();
        }
    }

    /**
     * Sets the task surface visibility.
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param isVisible The task visibility
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfaceVisibility(int taskId, boolean isVisible) {
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setVisibility(surfaceControl, isVisible);
        return this;
    }

    /**
     * Sets the task surface alpha.
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param alpha The task surface alpha
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfaceAlpha(int taskId, float alpha) {
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setAlpha(surfaceControl, alpha);
        return this;
    }

    /**
     * Sets the task surface layer.
     *
     * This API should only be used for animation during transition. The task surface final layer
     * is determined based on {@link AutoTaskStackTransaction}
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param layer The task surface layer
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfaceTransientLayer(int taskId, int layer) {
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setLayer(surfaceControl, layer);
        return this;
    }

    /**
     * Sets the task surface position.
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param x the X position
     * @param y the Y position
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfacePosition(int taskId, float x, float y) {
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setPosition(surfaceControl, x, y);
        return this;
    }

    /**
     * Sets the task surface corner radius.
     *
     * <p>The API should not be used on default launch root task as there is no way to update apps
     * that task has corner radius.
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param cornerRadius the corner radius
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfaceCornerRadius(int taskId, float cornerRadius) {
        // TODO(b/388083112): Add a check that only task not launched in default launch root task
        //  are using it as feature is not properly supported at this point.
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setCornerRadius(surfaceControl, cornerRadius);
        getOrCreatePendingTaskStackChanges(taskId).setPendingCornerRadii(
                new float[]{cornerRadius, cornerRadius, cornerRadius, cornerRadius});
        return this;
    }

    /**
     * Sets the task surface per-corner radius.
     *
     * <p>See {@link #setTaskSurfaceCornerRadius(int, float)} for important usage restrictions.
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param topLeft The radius for the top-left corner.
     * @param topRight The radius for the top-right corner.
     * @param bottomLeft The radius for the bottom-left corner.
     * @param bottomRight The radius for the bottom-right corner.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfaceCornerRadius(int taskId, float topLeft,
            float topRight, float bottomLeft, float bottomRight) {
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setCornerRadius(surfaceControl, topLeft, topRight, bottomLeft, bottomRight);
        getOrCreatePendingTaskStackChanges(taskId).setPendingCornerRadii(
                new float[]{topLeft, topRight, bottomLeft, bottomRight});
        return this;
    }

    /**
     * Sets the task surface crop
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param cropBounds Updated bounds.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfaceCrop(int taskId, @NonNull Rect cropBounds) {
        Objects.requireNonNull(cropBounds);
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setCrop(surfaceControl, cropBounds);
        return this;
    }

    /**
     * Sets the task surface scale.
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param scaleX The scale in X direction.
     * @param scaleY The scale in Y direction.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfaceScale(int taskId, float scaleX, float scaleY) {
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setScale(surfaceControl, scaleX, scaleY);
        return this;
    }

    /**
     * Sets the task surface matrix.
     *
     * @param taskId The taskId whose surface needs to be updated.
     * @param dsdx The X scale.
     * @param dtdx The X skew.
     * @param dtdy The Y skew.
     * @param dsdy The Y scale.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setTaskSurfaceMatrix(int taskId, float dsdx, float dtdx,
            float dtdy, float dsdy) {
        SurfaceControl surfaceControl = mAutoTaskRepository.getSurfaceControl(taskId);
        mTransaction.setMatrix(surfaceControl, dsdx, dtdx, dtdy, dsdy);
        return this;
    }

    /**
     * Sets the alpha of an {@link AutoDecor}.
     * @param autoDecor The {@link AutoDecor} to update.
     * @param alpha The decor surface alpha.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setAlpha(@NonNull AutoDecor autoDecor,
            float alpha) {
        SurfaceControl surfaceControl = getSurfaceControl(autoDecor);
        if (surfaceControl == null) {
            Slogf.e(TAG, "surfaceControl is null. Not setting alpha.");
            return this;
        }
        mTransaction.setAlpha(surfaceControl, alpha);
        return this;
    }

    @Nullable
    private SurfaceControl getSurfaceControl(@NonNull AutoDecor autoDecor) {
        Objects.requireNonNull(autoDecor);
        SurfaceControlViewHost viewHost = autoDecor.getViewHost();
        if (viewHost == null) {
            return null;
        }
        return viewHost.getSurfacePackage().getSurfaceControl();
    }

    /**
     * Sets the z-order of an {@link AutoDecor}.
     * @param autoDecor The {@link AutoDecor} to update.
     * @param cornerRadius The corner radius.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setCornerRadius(@NonNull AutoDecor autoDecor,
            float cornerRadius) {
        SurfaceControl surfaceControl = getSurfaceControl(autoDecor);
        if (surfaceControl == null) {
            Slogf.e(TAG, "surfaceControl is null. Not setting cornerRadius.");
            return this;
        }
        // Crop is required for setCornerRadius API to work.
        mTransaction.setCrop(surfaceControl,
                new Rect(0, 0, autoDecor.getBounds().width(), autoDecor.getBounds().height()));
        mTransaction.setCornerRadius(surfaceControl, cornerRadius);
        return this;
    }

    /**
     * Sets per-corner radius of an {@link AutoDecor}
     *
     * @param autoDecor The {@link AutoDecor} to update.
     * @param topLeft The radius for the top-left corner.
     * @param topRight The radius for the top-right corner.
     * @param bottomLeft The radius for the bottom-left corner.
     * @param bottomRight The radius for the bottom-right corner.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setCornerRadius(@NonNull AutoDecor autoDecor, float topLeft,
            float topRight, float bottomLeft, float bottomRight) {
        SurfaceControl surfaceControl = getSurfaceControl(autoDecor);
        if (surfaceControl == null) {
            Slogf.e(TAG, "surfaceControl is null. Not setting cornerRadius.");
            return this;
        }
        // Crop is required for setCornerRadius API to work.
        mTransaction.setCrop(surfaceControl,
                new Rect(0, 0, autoDecor.getBounds().width(), autoDecor.getBounds().height()));
        mTransaction.setCornerRadius(surfaceControl, topLeft, topRight, bottomLeft,
                bottomRight);
        return this;
    }

    /**
     * Sets the Auto Decor crop
     *
     * @param autoDecor The {@link AutoDecor} to update.
     * @param cropBounds Updated bounds.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setCrop(@NonNull AutoDecor autoDecor, @NonNull Rect cropBounds) {
        Objects.requireNonNull(cropBounds);
        SurfaceControl surfaceControl = getSurfaceControl(autoDecor);
        if (surfaceControl == null) {
            Slogf.e(TAG, "surfaceControl is null. Not setting crop.");
            return this;
        }
        mTransaction.setCrop(surfaceControl, cropBounds);
        return this;
    }

    /**
     * Sets the Auto Decor scale.
     *
     * @param autoDecor The {@link AutoDecor} to update.
     * @param scaleX The scale in X direction.
     * @param scaleY The scale in Y direction.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setScale(@NonNull AutoDecor autoDecor, float scaleX,
            float scaleY) {
        Objects.requireNonNull(autoDecor);
        SurfaceControl surfaceControl = getSurfaceControl(autoDecor);
        if (surfaceControl == null) {
            Slogf.e(TAG, "surfaceControl is null. Not setting scale.");
            return this;
        }
        mTransaction.setScale(surfaceControl, scaleX, scaleY);
        return this;
    }

    /**
     * Sets the Auto Decor matrix.
     *
     * @param autoDecor The {@link AutoDecor} to update.
     * @param dsdx The X scale.
     * @param dtdx The X skew.
     * @param dtdy The Y skew.
     * @param dsdy The Y scale.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setMatrix(@NonNull AutoDecor autoDecor, float dsdx, float dtdx,
            float dtdy, float dsdy) {
        Objects.requireNonNull(autoDecor);
        SurfaceControl surfaceControl = getSurfaceControl(autoDecor);
        if (surfaceControl == null) {
            Slogf.e(TAG, "surfaceControl is null. Not setting matrix.");
            return this;
        }
        mTransaction.setMatrix(surfaceControl, dsdx, dtdx, dtdy, dsdy);
        return this;
    }

    /**
     * Sets the bounds of an {@link AutoDecor}. This method updates the layout parameters of the
     * decor's view and sets the pending bounds for the {@link AutoDecor}.
     * @param autoDecor The {@link AutoDecor} to update.
     * @param bounds The new bounds.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setBounds(@NonNull AutoDecor autoDecor, @NonNull Rect bounds) {
        Objects.requireNonNull(autoDecor);
        Objects.requireNonNull(bounds);
        if (DBG) {
            Slogf.d(TAG, "Updating bounds for decor %s to the new bounds %s", autoDecor, bounds);
        }

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(bounds.width(),
                bounds.height(), TYPE_APPLICATION, FLAG_NOT_FOCUSABLE | FLAG_SPLIT_TOUCH,
                PixelFormat.TRANSPARENT);
        lp.setTitle(autoDecor.getName());
        lp.setTrustedOverlay();

        SurfaceControlViewHost viewHost = autoDecor.getViewHost();
        if (viewHost == null) {
            Slogf.e(TAG, "ViewHost is null. Not setting bounds.");
            return this;
        }
        SurfaceControlViewHost.SurfacePackage surfacePackage = viewHost.getSurfacePackage();
        SurfaceControl surfaceControl = viewHost.getSurfacePackage().getSurfaceControl();
        mTransaction.setPosition(surfaceControl, bounds.left, bounds.top);
        mSurfaceSyncGroup.add(surfacePackage, () -> {
            viewHost.relayout(lp);
        });
        if (!mPendingAutoDecors.containsKey(autoDecor)) {
            mPendingAutoDecors.put(autoDecor, new AutoDecorPendingChanges(autoDecor));
        }
        mPendingAutoDecors.get(autoDecor).setPendingBounds(bounds);
        return this;
    }

    /**
     * Sets the z-order of an {@link AutoDecor}.
     * @param autoDecor The {@link AutoDecor} to update.
     * @param zOrder The new z-order.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setZOrder(@NonNull AutoDecor autoDecor, int zOrder) {
        if (DBG) {
            Slogf.d(TAG, "Updating zOrder for decor %s to the new z order %d", autoDecor, zOrder);
        }
        SurfaceControl surfaceControl = getSurfaceControl(autoDecor);
        if (surfaceControl == null) {
            Slogf.e(TAG, "SurfaceControl is null. Not setting zOrder.");
            return this;
        }
        mTransaction.setLayer(surfaceControl, zOrder);
        if (!mPendingAutoDecors.containsKey(autoDecor)) {
            mPendingAutoDecors.put(autoDecor, new AutoDecorPendingChanges(autoDecor));
        }
        mPendingAutoDecors.get(autoDecor).setPendingZOrder(zOrder);

        return this;
    }

    /**
     * Sets the visibility of an {@link AutoDecor}.
     * @param autoDecor The {@link AutoDecor} to update.
     * @param isVisible The new visibility.
     * @return This {@link AutoSurfaceTransaction} instance for chaining.
     */
    public AutoSurfaceTransaction setVisibility(@NonNull AutoDecor autoDecor, boolean isVisible) {
        if (DBG) {
            Slogf.d(TAG, "Updating Decor Visibility for decor %s to %s", this, isVisible);
        }
        SurfaceControl surfaceControl = getSurfaceControl(autoDecor);
        if (surfaceControl == null) {
            Slogf.e(TAG, "SurfaceControl is null. Not setting visibility.");
            return this;
        }
        mTransaction.setVisibility(surfaceControl, isVisible);
        if (!mPendingAutoDecors.containsKey(autoDecor)) {
            mPendingAutoDecors.put(autoDecor, new AutoDecorPendingChanges(autoDecor));
        }
        mPendingAutoDecors.get(autoDecor).setPendingIsVisible(isVisible);
        return this;
    }

    private static class AutoDecorPendingChanges {
        private int mPendingZOrder;
        private Rect mPendingBounds;
        private boolean mPendingIsVisible;

        public void setPendingZOrder(int pendingZOrder) {
            mPendingZOrder = pendingZOrder;
        }

        public void setPendingBounds(Rect pendingBounds) {
            mPendingBounds = pendingBounds;
        }

        public void setPendingIsVisible(boolean pendingIsVisible) {
            mPendingIsVisible = pendingIsVisible;
        }

        AutoDecorPendingChanges(AutoDecor decor) {
            mPendingZOrder = decor.getZOrder();
            mPendingBounds = decor.getBounds();
            mPendingIsVisible = decor.isVisible();
        }

        public void applyChanges(AutoDecor decor) {
            decor.updateVisibility(mPendingIsVisible);
            decor.updateBounds(mPendingBounds);
            decor.updateZOrder(mPendingZOrder);
        }
    }

    private TaskStackPendingChanges getOrCreatePendingTaskStackChanges(int taskId) {
        TaskStackPendingChanges changes = mPendingTaskStackChanges.get(taskId);
        if (changes == null) {
            changes = new TaskStackPendingChanges();
            mPendingTaskStackChanges.put(taskId, changes);
        }
        return changes;
    }

    /**
     * Holds pending visual property changes (like corner radii, and potentially
     * scale, crop, or position in the future) for a task stack's surface leash.
     *
     * This class is named generically to allow future extensibility when other
     * surface properties need to be deferred and committed atomically on transaction apply.
     */
    private static class TaskStackPendingChanges {
        private float[] mPendingCornerRadii;

        public void setPendingCornerRadii(float[] radii) {
            mPendingCornerRadii = radii;
        }

        public void applyChanges(int taskId, AutoTaskRepository repository) {
            if (mPendingCornerRadii != null) {
                repository.setTaskCornerRadii(taskId, mPendingCornerRadii);
            }
        }
    }
}
