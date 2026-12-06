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

package com.google.android.car.kitchensink.media;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.car.Car;
import android.car.media.CarMediaManager;
import android.content.ComponentName;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.fragment.app.Fragment;

import com.google.android.car.kitchensink.KitchenSinkActivity;
import com.google.android.car.kitchensink.R;

import java.util.List;

/**
 * Fragment for testing background audio support and concurrent playback controls.
 *
 * <p>This fragment displays the primary media sources emitted by {@link CarMediaService}
 * and binds to the active {@link MediaController} of the playing package to display
 * media session metadata and execute basic transport controls.
 */
public class BackgroundAudioTestFragment extends Fragment {

    private static final String TAG = "BackgroundAudioTest";

    private CarMediaManager mCarMediaManager;
    private MediaSessionManager mMediaSessionManager;
    private ComponentName mActivePlaybackSource;

    private TextView mPlaybackSourceText;
    private TextView mBrowseSourceText;
    private TextView mSessionPkgText;
    private TextView mSessionTitleText;
    private TextView mSessionStateText;

    private Button mBtnPlay;
    private Button mBtnPause;
    private Button mBtnStop;
    private Button mBtnNext;
    private Button mBtnPrev;

    private MediaController mActiveController;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private final CarMediaManager.MediaSourceChangedListener mPlaybackSourceListener =
            new CarMediaManager.MediaSourceChangedListener() {
                @Override
                public void onMediaSourceChanged(@NonNull ComponentName componentName) {
                    mHandler.post(() -> {
                        mActivePlaybackSource = componentName;
                        String sourceStr = componentName != null
                                ? componentName.flattenToString() : "None";
                        mPlaybackSourceText.setText("Playback Source: " + sourceStr);
                        updateActiveController();
                    });
                }
            };

    private final CarMediaManager.MediaSourceChangedListener mBrowseSourceListener =
            new CarMediaManager.MediaSourceChangedListener() {
                @Override
                public void onMediaSourceChanged(@NonNull ComponentName componentName) {
                    mHandler.post(() -> {
                        String sourceStr = componentName != null
                                ? componentName.flattenToString() : "None";
                        mBrowseSourceText.setText("Browse Source: " + sourceStr);
                    });
                }
            };

    private final MediaSessionManager.OnActiveSessionsChangedListener mActiveSessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(@Nullable List<MediaController> controllers) {
                    mHandler.post(() -> updateActiveController());
                }
            };

    private final MediaController.Callback mControllerCallback = new MediaController.Callback() {
                @Override
                public void onPlaybackStateChanged(@Nullable PlaybackState state) {
                    updatePlaybackStateUI(state);
                }

                @Override
                public void onMetadataChanged(@Nullable MediaMetadata metadata) {
                    updateMetadataUI(metadata);
                }
            };

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        KitchenSinkActivity activity = (KitchenSinkActivity) getActivity();
        Car car = activity.getCar();
        if (car != null) {
            mCarMediaManager = (CarMediaManager) car.getCarManager(Car.CAR_MEDIA_SERVICE);
        }
        mMediaSessionManager = activity.getSystemService(MediaSessionManager.class);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View v = inflater.inflate(R.layout.background_audio_test, container, false);

        mPlaybackSourceText = v.findViewById(R.id.playback_source_text);
        mBrowseSourceText = v.findViewById(R.id.browse_source_text);
        mSessionPkgText = v.findViewById(R.id.session_pkg_text);
        mSessionTitleText = v.findViewById(R.id.session_title_text);
        mSessionStateText = v.findViewById(R.id.session_state_text);

        mBtnPlay = v.findViewById(R.id.btn_play);
        mBtnPause = v.findViewById(R.id.btn_pause);
        mBtnStop = v.findViewById(R.id.btn_stop);
        mBtnNext = v.findViewById(R.id.btn_next);
        mBtnPrev = v.findViewById(R.id.btn_prev);

        setupButtonListeners();

        return v;
    }

    /**
     * Sets up button click listeners to send media transport controls to the active session.
     */
    private void setupButtonListeners() {
        mBtnPlay.setOnClickListener(view -> {
            if (mActiveController != null && mActiveController.getTransportControls() != null) {
                mActiveController.getTransportControls().play();
            }
        });
        mBtnPause.setOnClickListener(view -> {
            if (mActiveController != null && mActiveController.getTransportControls() != null) {
                mActiveController.getTransportControls().pause();
            }
        });
        mBtnStop.setOnClickListener(view -> {
            if (mActiveController != null && mActiveController.getTransportControls() != null) {
                mActiveController.getTransportControls().stop();
            }
        });
        mBtnNext.setOnClickListener(view -> {
            if (mActiveController != null && mActiveController.getTransportControls() != null) {
                mActiveController.getTransportControls().skipToNext();
            }
        });
        mBtnPrev.setOnClickListener(view -> {
            if (mActiveController != null && mActiveController.getTransportControls() != null) {
                mActiveController.getTransportControls().skipToPrevious();
            }
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        if (mCarMediaManager != null) {
            try {
                mActivePlaybackSource = mCarMediaManager.getMediaSource(
                        CarMediaManager.MEDIA_SOURCE_MODE_PLAYBACK);
                String sourceStr = mActivePlaybackSource != null
                        ? mActivePlaybackSource.flattenToString() : "None";
                mPlaybackSourceText.setText("Playback Source: " + sourceStr);

                ComponentName browseSource = mCarMediaManager.getMediaSource(
                        CarMediaManager.MEDIA_SOURCE_MODE_BROWSE);
                sourceStr = browseSource != null
                        ? browseSource.flattenToString() : "None";
                mBrowseSourceText.setText("Browse Source: " + sourceStr);

                mCarMediaManager.addMediaSourceListener(mPlaybackSourceListener,
                        CarMediaManager.MEDIA_SOURCE_MODE_PLAYBACK);
                mCarMediaManager.addMediaSourceListener(mBrowseSourceListener,
                        CarMediaManager.MEDIA_SOURCE_MODE_BROWSE);
            } catch (Exception e) {
                Log.e(TAG, "Error adding media source listeners", e);
            }
        }
        if (mMediaSessionManager != null) {
            mMediaSessionManager.addOnActiveSessionsChangedListener(mActiveSessionsListener, null);
        }
        updateActiveController();
    }

    @Override
    public void onStop() {
        super.onStop();
        if (mCarMediaManager != null) {
            try {
                mCarMediaManager.removeMediaSourceListener(mPlaybackSourceListener,
                        CarMediaManager.MEDIA_SOURCE_MODE_PLAYBACK);
                mCarMediaManager.removeMediaSourceListener(mBrowseSourceListener,
                        CarMediaManager.MEDIA_SOURCE_MODE_BROWSE);
            } catch (Exception e) {
                Log.e(TAG, "Error removing media source listeners", e);
            }
        }
        if (mMediaSessionManager != null) {
            mMediaSessionManager.removeOnActiveSessionsChangedListener(mActiveSessionsListener);
        }
        releaseActiveController();
    }

    /**
     * Finds and binds to the active {@link MediaController} matching the currently active
     * playback media source package name.
     */
    private void updateActiveController() {
        if (mActivePlaybackSource == null || mMediaSessionManager == null) {
            releaseActiveController();
            mSessionPkgText.setText("Package: None (No Emitted Source)");
            mSessionTitleText.setText("Title: None");
            mSessionStateText.setText("State: Unknown");
            return;
        }

        String activePkg = mActivePlaybackSource.getPackageName();
        List<MediaController> controllers = mMediaSessionManager.getActiveSessions(null);
        MediaController matchingController = null;

        for (MediaController controller : controllers) {
            if (controller.getPackageName().equals(activePkg)) {
                matchingController = controller;
                break;
            }
        }

        if (matchingController != mActiveController) {
            releaseActiveController();
            mActiveController = matchingController;
            if (mActiveController != null) {
                mActiveController.registerCallback(mControllerCallback, mHandler);
                mSessionPkgText.setText("Package: " + mActiveController.getPackageName());
                updateMetadataUI(mActiveController.getMetadata());
                updatePlaybackStateUI(mActiveController.getPlaybackState());
            } else {
                mSessionPkgText.setText("Package: None (No Active Session)");
                mSessionTitleText.setText("Title: None");
                mSessionStateText.setText("State: Unknown");
            }
        }
    }

    /**
     * Unregisters callbacks and releases the active media controller reference.
     */
    private void releaseActiveController() {
        if (mActiveController != null) {
            mActiveController.unregisterCallback(mControllerCallback);
            mActiveController = null;
        }
    }

    /**
     * Updates the UI elements with the media metadata title.
     */
    private void updateMetadataUI(@Nullable MediaMetadata metadata) {
        if (metadata != null) {
            CharSequence title = metadata.getText(MediaMetadata.METADATA_KEY_TITLE);
            mSessionTitleText.setText("Title: " + (title != null ? title.toString() : "None"));
        } else {
            mSessionTitleText.setText("Title: None");
        }
    }

    /**
     * Updates the UI elements with the formatted playback state.
     */
    private void updatePlaybackStateUI(@Nullable PlaybackState state) {
        if (state != null) {
            mSessionStateText.setText("State: " + stateToString(state.getState()));
        } else {
            mSessionStateText.setText("State: Unknown");
        }
    }

    private static String stateToString(int state) {
        switch (state) {
            case PlaybackState.STATE_NONE: return "NONE";
            case PlaybackState.STATE_STOPPED: return "STOPPED";
            case PlaybackState.STATE_PAUSED: return "PAUSED";
            case PlaybackState.STATE_PLAYING: return "PLAYING";
            case PlaybackState.STATE_FAST_FORWARDING: return "FAST_FORWARDING";
            case PlaybackState.STATE_REWINDING: return "REWINDING";
            case PlaybackState.STATE_BUFFERING: return "BUFFERING";
            case PlaybackState.STATE_ERROR: return "ERROR";
            case PlaybackState.STATE_CONNECTING: return "CONNECTING";
            case PlaybackState.STATE_SKIPPING_TO_PREVIOUS: return "SKIPPING_PREV";
            case PlaybackState.STATE_SKIPPING_TO_NEXT: return "SKIPPING_NEXT";
            default: return "UNKNOWN (" + state + ")";
        }
    }
}
