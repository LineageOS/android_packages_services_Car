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

package com.google.android.car.kitchensink.widgets.widgetcatalog;

import android.content.Context;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.car.kitchensink.R;

public class WidgetCatalogFragment extends Fragment {

    @Override
    public View onCreateView(LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_widget_catalog, container, false);

        LinearLayout containerView = view.findViewById(R.id.widget_container);

        Context context = getContext();

        addPreview(context, containerView, "Widget 1: Basic Info",
                R.layout.widget_1, 120, 60);
        addPreview(context, containerView, "Widget 2: Resizable Info",
                R.layout.widget_2, 100, 100);
        addPreview(context, containerView, "Widget 3: Collection (ListView)",
                R.layout.widget_3, 150, 150);
        addPreview(context, containerView, "Widget 4: Collection (GridView)",
                R.layout.widget_4, 150, 150);
        addPreview(context, containerView, "Widget 5: Control (Buttons)",
                R.layout.widget_5, 120, 150);
        addPreview(context, containerView, "Widget 6: Hybrid",
                R.layout.widget_6, 180, 60);
        addPreview(context, containerView, "Widget 7: Configurable",
                R.layout.widget_7, 120, 60);
        addPreview(context, containerView, "Widget 8: Responsive",
                R.layout.widget_8_medium, 150, 100);
        addPreview(context, containerView, "Widget 9: Exact Size",
                R.layout.widget_9_portrait, 120, 120);
        addPreview(context, containerView, "Widget 10: Jetpack Glance",
                R.layout.widget_10_preview, 150, 60);
        addPreview(context, containerView, "Widget 11: Compound Buttons",
                R.layout.widget_11, 150, 150);

        return view;
    }

    private void addPreview(Context context, LinearLayout container, String title,
            int layoutResId, int widthDp, int heightDp) {
        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextSize(18f);
        titleView.setPadding(0, 32, 0, 8);
        container.addView(titleView);

        View preview = LayoutInflater.from(context).inflate(layoutResId, container, false);

        // Fix for Collection Widgets in Preview
        setupCollectionPreview(context, preview, layoutResId);

        int widthPx = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, widthDp,
                context.getResources().getDisplayMetrics());
        int heightPx = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, heightDp,
                context.getResources().getDisplayMetrics());

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(widthPx, heightPx);
        preview.setLayoutParams(lp);

        container.addView(preview);
    }

    private void setupCollectionPreview(Context context, View preview, int layoutResId) {
        if (layoutResId == R.layout.widget_3) {
            ListView lv = preview.findViewById(R.id.widget_list);
            if (lv != null) {
                lv.setAdapter(new PreviewAdapter(context, R.layout.widget_3_item, 3));
            }
        } else if (layoutResId == R.layout.widget_4) {
            GridView gv = preview.findViewById(R.id.widget_grid);
            if (gv != null) {
                gv.setAdapter(new PreviewAdapter(context, R.layout.widget_4_item, 4));
            }
        } else if (layoutResId == R.layout.widget_11) {
            ListView lv = preview.findViewById(R.id.widget_list_compound);
            if (lv != null) {
                lv.setAdapter(new PreviewAdapter(context, R.layout.widget_11_item, 3));
            }
        }
    }

    private static class PreviewAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mItemLayout;
        private final int mCount;

        PreviewAdapter(Context context, int itemLayout, int count) {
            mContext = context;
            mItemLayout = itemLayout;
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Object getItem(int i) {
            return null;
        }

        @Override
        public long getItemId(int i) {
            return i;
        }

        @Override
        public View getView(int i, View view, ViewGroup viewGroup) {
            if (view == null) {
                view = LayoutInflater.from(mContext).inflate(mItemLayout, viewGroup, false);
            }
            TextView tv = view.findViewById(R.id.item_text);
            if (tv == null) {
                tv = view.findViewById(R.id.item_checkbox);
            }

            if (tv != null) {
                tv.setText("Item " + (i + 1));
                if (tv instanceof CheckBox) {
                    ((CheckBox) tv).setChecked(i % 2 == 0);
                }
            }
            return view;
        }
    }
}
