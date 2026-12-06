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

package com.google.android.car.kitchensink;

import static com.google.android.car.kitchensink.KitchenSinkActivity.TAG;

import android.content.Context;
import android.util.Log;

import androidx.fragment.app.Fragment;

import com.android.car.ui.recyclerview.CarUiContentListItem;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class FragmentListItem<T extends Fragment> extends CarUiContentListItem {

    private static final class FragmentClassOrInstance<T extends Fragment> {
        private final Class<T> mClazz;
        private T mFragment = null;

        FragmentClassOrInstance(Class<T> clazz) {
            mClazz = clazz;
        }

        T getFragment() {
            if (mFragment == null) {
                try {
                    mFragment = mClazz.getDeclaredConstructor().newInstance();
                } catch (Exception e) {
                    Log.e(TAG, "FragmentListItem: unable to create fragment", e);
                }
            }
            return mFragment;
        }
    }

    private static final Map<String, String> KEYWORD_TO_CATEGORY = new LinkedHashMap<>();
    static {
        KEYWORD_TO_CATEGORY.put("audio", KitchenSink2Activity.CATEGORY_AUDIO_MEDIA);
        KEYWORD_TO_CATEGORY.put("radio", KitchenSink2Activity.CATEGORY_AUDIO_MEDIA);
        KEYWORD_TO_CATEGORY.put("assistant", KitchenSink2Activity.CATEGORY_AUDIO_MEDIA);
        KEYWORD_TO_CATEGORY.put("media", KitchenSink2Activity.CATEGORY_AUDIO_MEDIA);

        KEYWORD_TO_CATEGORY.put("bluetooth", KitchenSink2Activity.CATEGORY_CONNECTIVITY);
        KEYWORD_TO_CATEGORY.put("connectivity", KitchenSink2Activity.CATEGORY_CONNECTIVITY);
        KEYWORD_TO_CATEGORY.put("projection", KitchenSink2Activity.CATEGORY_CONNECTIVITY);
        KEYWORD_TO_CATEGORY.put("remote", KitchenSink2Activity.CATEGORY_CONNECTIVITY);
        KEYWORD_TO_CATEGORY.put("web", KitchenSink2Activity.CATEGORY_CONNECTIVITY);
        KEYWORD_TO_CATEGORY.put("data sub", KitchenSink2Activity.CATEGORY_CONNECTIVITY);

        KEYWORD_TO_CATEGORY.put("display", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("ui", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("alert", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("carboard", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("insets", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("system bars", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("overlay", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("widget", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("notification", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("qc", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("trampoline", KitchenSink2Activity.CATEGORY_DISPLAY_UI);
        KEYWORD_TO_CATEGORY.put("orientation", KitchenSink2Activity.CATEGORY_DISPLAY_UI);

        KEYWORD_TO_CATEGORY.put("sensor", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("camera", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("hvac", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("power", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("property", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("rotary", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("touch", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("inject", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("vehicle", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("cluster", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);
        KEYWORD_TO_CATEGORY.put("volume", KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS);

        KEYWORD_TO_CATEGORY.put("activity", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("system", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("os", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("policy", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("diagnostic", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("feature", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("mainline", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("package", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("performance", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("perfetto", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("privacy", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("storage", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("telemetry", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("user", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("watchdog", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("carapi", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("b&r", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
        KEYWORD_TO_CATEGORY.put("app sharing", KitchenSink2Activity.CATEGORY_SYSTEM_OS);
    }

    private final FragmentClassOrInstance<T> mFragment;
    private boolean mIsFavourite;
    private final String mCategory;

    public FragmentListItem(Context context, String text,
            boolean isFavourite, Class<T> clazz, OnClickListener listener) {
        super(Action.NONE);
        mIsFavourite = isFavourite;
        mFragment = new FragmentClassOrInstance<>(clazz);
        setTitle(text.toUpperCase(Locale.ROOT));
        setOnItemClickedListener(listener);

        mCategory = getCategory(text);
        setIcon(context.getDrawable(getCategoryIcon(mCategory)));
    }

    private String getCategory(String title) {
        String t = title.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : KEYWORD_TO_CATEGORY.entrySet()) {
            if (t.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return KitchenSink2Activity.CATEGORY_OTHER;
    }

    private int getCategoryIcon(String category) {
        return switch (category) {
            case KitchenSink2Activity.CATEGORY_AUDIO_MEDIA -> R.drawable.ic_category_audio;
            case KitchenSink2Activity.CATEGORY_CONNECTIVITY -> R.drawable.ic_category_connectivity;
            case KitchenSink2Activity.CATEGORY_DISPLAY_UI -> R.drawable.ic_category_display;
            case KitchenSink2Activity.CATEGORY_HARDWARE_SENSORS -> R.drawable.ic_category_hardware;
            case KitchenSink2Activity.CATEGORY_SYSTEM_OS -> R.drawable.ic_category_system;
            default -> R.drawable.ic_category_other;
        };
    }

    public Fragment getFragment() {
        return mFragment.getFragment();
    }

    public String getAssignedCategory() {
        return mCategory;
    }

    public boolean isFavourite() {
        return mIsFavourite;
    }

    public void toggleFavourite() {
        mIsFavourite = !mIsFavourite;
    }

    public void dump(String prefix, FileDescriptor fd, PrintWriter writer, String[] args) {
        Fragment fragment = mFragment.getFragment();
        if (fragment != null) {
            fragment.dump(prefix, fd, writer, args);
        } else {
            writer.printf("Cannot dump %s\n", getTitle());
        }
    }

}
