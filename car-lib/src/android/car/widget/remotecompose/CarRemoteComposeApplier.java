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

package android.car.widget.remotecompose;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.appwidget.flags.Flags;
import android.car.builtin.remotecompose.CarRemoteComposeDocumentLifecycleListener;
import android.car.builtin.remotecompose.CarRemoteComposePlayerFactory;
import android.car.builtin.view.LayoutInflaterAccessor;
import android.car.widget.remotecompose.support.CarPropertySupport;
import android.car.widget.remotecompose.support.OemTokenSupport;
import android.content.Context;
import android.content.ContextWrapper;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Helper class to prepare {@link Context} for Car-specific RemoteCompose players.
 */
@FlaggedApi(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
public final class CarRemoteComposeApplier {
    private static final String REMOTE_COMPOSE_PLAYER_CLASS =
            "com.android.internal.widget.remotecompose.player.RemoteComposePlayer";

    private CarRemoteComposeApplier() {
    }

    /**
     * Wraps the base context with a wrapper that overrides the LayoutInflater to use
     * the Car-specific RemoteCompose player.
     *
     * @param baseContext the base context.
     * @param providerPackage the package name of the widget provider.
     * @return the wrapped context, or the base context if the feature flag is disabled.
     */
    @NonNull
    @FlaggedApi(Flags.FLAG_REPLACEABLE_REMOTE_COMPOSE_PLAYER)
    public static Context createContext(@NonNull Context baseContext,
            @NonNull String providerPackage) {
        Objects.requireNonNull(baseContext, "baseContext must not be null");
        Objects.requireNonNull(providerPackage, "providerPackage must not be null");
        if (!Flags.replaceableRemoteComposePlayer()) {
            return baseContext;
        }
        return new CarRemoteComposeContextWrapper(baseContext, providerPackage);
    }

    private static final class CarRemoteComposeContextWrapper extends ContextWrapper {
        private final String mProviderPackage;
        private LayoutInflater mInflater;

        CarRemoteComposeContextWrapper(Context base, String providerPackage) {
            super(base);
            mProviderPackage = providerPackage;
        }

        @Override
        public Object getSystemService(String name) {
            if (!LAYOUT_INFLATER_SERVICE.equals(name)) {
                return super.getSystemService(name);
            }
            if (mInflater != null) {
                return mInflater;
            }
            LayoutInflater baseInflater = getBaseContext().getSystemService(LayoutInflater.class);
            if (baseInflater == null) {
                return null;
            }
            mInflater = baseInflater.cloneInContext(this);
            LayoutInflaterAccessor.setPrivateFactory(mInflater,
                    new LayoutInflater.Factory2() {
                        @Override
                        public View onCreateView(View parent, String name,
                                Context context, AttributeSet attrs) {
                            if (REMOTE_COMPOSE_PLAYER_CLASS.equals(name)) {
                                List<CarRemoteComposeDocumentLifecycleListener>
                                        listeners = new ArrayList<>();
                                listeners.add(new OemTokenSupport());
                                listeners.add(new CarPropertySupport(
                                        mProviderPackage));
                                return CarRemoteComposePlayerFactory.createPlayer(
                                        context, attrs, listeners);
                            }
                            return null;
                        }

                        @Override
                        public View onCreateView(String name, Context context,
                                AttributeSet attrs) {
                            return onCreateView(null, name, context, attrs);
                        }
                    });
            return mInflater;
        }
    }
}
