/*
 * Copyright (C) 2026 The Android Open Source Project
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

package android.car.builtin.remotecompose;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.util.AttributeSet;
import android.widget.RemoteViews.RemoteView;

import com.android.internal.widget.remotecompose.core.operations.NamedVariable;
import com.android.internal.widget.remotecompose.player.RemoteComposePlayer;
import com.android.internal.widget.remotecompose.player.RemoteDocument;

import java.util.ArrayList;
import java.util.List;

/**
 * Car-specific version of {@link RemoteComposePlayer} that supports document lifecycle listeners.
 * <p>
 * This class extends {@link RemoteComposePlayer} to provide support for Car-specific document
 * lifecycle events via {@link CarRemoteComposeDocumentLifecycleListener}. Listeners can be added
 * using {@link #addDocumentLifecycleListener(CarRemoteComposeDocumentLifecycleListener)}.
 * <p>
 * It also implements {@link CarRemoteComposeDocumentBridge} to expose functionality
 * needed by listeners to interact with the remote compose document, such as setting
 * local variables and invalidating the view.
 */
@Hide
@RemoteView
public class CarRemoteComposePlayer extends RemoteComposePlayer
        implements CarRemoteComposeDocumentBridge {
    private final List<CarRemoteComposeDocumentLifecycleListener> mDocumentLifecycleListeners =
            new ArrayList<>();
    private RemoteDocument mCurrentDocument;

    public CarRemoteComposePlayer(@NonNull Context context) {
        super(context);
    }

    public CarRemoteComposePlayer(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public CarRemoteComposePlayer(@NonNull Context context, @Nullable AttributeSet attrs,
            int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    /**
     * Adds a document lifecycle listener to this player.
     */
    @Hide
    public void addDocumentLifecycleListener(
            @NonNull CarRemoteComposeDocumentLifecycleListener listener) {
        mDocumentLifecycleListeners.add(listener);
    }

    @Hide
    @Override
    public void setDocument(@Nullable RemoteDocument value) {
        if (value == mCurrentDocument) {
            return;
        }
        super.setDocument(value);
        mCurrentDocument = value;
        if (value == null) {
            for (CarRemoteComposeDocumentLifecycleListener listener : mDocumentLifecycleListeners) {
                listener.onDocumentCleared();
            }
        } else {
            for (CarRemoteComposeDocumentLifecycleListener listener : mDocumentLifecycleListeners) {
                listener.onDocumentSet(getContext(), /* bridge= */ this);
            }
        }
    }

    /**
     * Returns the names of the named colors defined in the document.
     */
    @Hide
    @Override
    @NonNull
    public String[] getNamedColors() {
        return super.getNamedColors();
    }

    /**
     * Returns the names of the named floats defined in the document.
     */
    @Hide
    @Override
    @NonNull
    public String[] getNamedFloats() {
        return super.getNamedFloats();
    }

    /**
     * Returns the names of the named integers defined in the document.
     */
    @Hide
    @Override
    @NonNull
    public String[] getNamedInts() {
        return mInner.getNamedVariables(NamedVariable.INT_TYPE);
    }

    /**
     * Returns the names of the named longs defined in the document.
     */
    @Hide
    @Override
    @NonNull
    public String[] getNamedLongs() {
        return mInner.getNamedVariables(NamedVariable.LONG_TYPE);
    }

    /**
     * Returns the names of the named strings defined in the document.
     */
    @Hide
    @Override
    @NonNull
    public String[] getNamedStrings() {
        return super.getNamedStrings();
    }

    /**
     * Sets a local color variable.
     */
    @Hide
    @Override
    public void setLocalColor(@NonNull String name, int color) {
        mInner.setLocalColor(name, color);
    }

    /**
     * Sets a local float variable.
     */
    @Hide
    @Override
    public void setLocalFloat(@NonNull String name, float value) {
        mInner.setLocalFloat(name, value);
    }

    /**
     * Sets a local integer variable.
     */
    @Hide
    @Override
    public void setLocalInt(@NonNull String name, int value) {
        mInner.setLocalInt(name, value);
    }

    /**
     * Sets a local long variable.
     */
    @Hide
    @Override
    public void setLong(@NonNull String name, long value) {
        mInner.setLong(name, value);
    }

    /**
     * Sets a local string variable.
     */
    @Hide
    @Override
    public void setLocalString(@NonNull String name, @NonNull String value) {
        mInner.setLocalString(name, value);
    }

    /**
     * Invalidate the whole view.
     */
    @Hide
    @Override
    public void invalidate() {
        super.invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (mCurrentDocument != null) {
            for (CarRemoteComposeDocumentLifecycleListener listener : mDocumentLifecycleListeners) {
                listener.onAttachedToWindow(getContext());
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        for (CarRemoteComposeDocumentLifecycleListener listener : mDocumentLifecycleListeners) {
            listener.onDetachedFromWindow();
        }
    }
}
