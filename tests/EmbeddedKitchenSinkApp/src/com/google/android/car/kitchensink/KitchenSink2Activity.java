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

import static com.google.android.car.kitchensink.KitchenSinkActivity.MENU_ENTRIES;

import android.annotation.Nullable;
import android.car.Car;
import android.car.CarOccupantZoneManager;
import android.car.CarProjectionManager;
import android.car.drivingstate.CarUxRestrictions;
import android.car.hardware.CarSensorManager;
import android.car.hardware.hvac.CarHvacManager;
import android.car.hardware.power.CarPowerManager;
import android.car.hardware.property.CarPropertyManager;
import android.car.os.CarPerformanceManager;
import android.car.telemetry.CarTelemetryManager;
import android.car.watchdog.CarWatchdogManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.util.Pair;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

import com.android.car.ui.core.CarUi;
import com.android.car.ui.recyclerview.CarUiContentListItem;
import com.android.car.ui.recyclerview.CarUiRecyclerView;
import com.android.car.ui.toolbar.MenuItem;
import com.android.car.ui.toolbar.NavButtonMode;
import com.android.car.ui.toolbar.ToolbarController;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public class KitchenSink2Activity extends FragmentActivity implements KitchenSinkHelper {
    static final String TAG = KitchenSink2Activity.class.getName();
    private static final String LAST_FRAGMENT_TAG = "lastFragmentTag";
    private static final String PREFERENCES_NAME = "fragment_item_prefs";
    private static final String KEY_PINNED_ITEMS_LIST = "key_pinned_items_list";
    private static final String DELIMITER = "::"; // A unique delimiter

    public static final String CATEGORY_ALL = "All";
    public static final String CATEGORY_AUDIO_MEDIA = "Audio & Media";
    public static final String CATEGORY_CONNECTIVITY = "Connectivity";
    public static final String CATEGORY_DISPLAY_UI = "Display & UI";
    public static final String CATEGORY_HARDWARE_SENSORS = "Hardware & Sensors";
    public static final String CATEGORY_SYSTEM_OS = "System & OS";
    public static final String CATEGORY_OTHER = "Other";

    public static final List<String> CATEGORIES = List.of(
            CATEGORY_ALL, CATEGORY_AUDIO_MEDIA, CATEGORY_CONNECTIVITY,
            CATEGORY_DISPLAY_UI, CATEGORY_HARDWARE_SENSORS, CATEGORY_SYSTEM_OS, CATEGORY_OTHER);

    @Nullable
    private Fragment mLastFragment;
    private int mNotificationId = 1000;
    private static final int NO_INDEX = -1;
    private static final String EMPTY_STRING = "";
    private HighlightableAdapter mAdapter;
    private final FragmentItemClickHandler mItemClickHandler = new FragmentItemClickHandler();

    /**
     * List of all the original menu items.
     */
    private List<FragmentListItem> mData;

    /**
     * Dynamic list of menu items that needs to be given to the adapter. Useful while searching.
     */
    private List<FragmentListItem> mFilteredData;
    private boolean mIsSinglePane = false;
    private ToolbarController mMiniToolbar;
    private CarUiRecyclerView mRV;
    private CharSequence mLastFragmentTitle;
    private MenuItem mFavButton;
    private String mCurrentCategory = CATEGORY_ALL;

    private SharedPreferences mSharedPreferences;
    public static final String DUMP_ARG_CMD = "cmd";
    public static final String DUMP_ARG_FRAGMENT = "fragment";
    public static final String DUMP_ARG_QUIET = "quiet";

    private final KitchenSinkHelperImpl mKsHelperImpl = new KitchenSinkHelperImpl();

    @Override
    public Car getCar() {
        return mKsHelperImpl.getCar();
    }

    @Override
    public void requestRefreshManager(Runnable r, Handler h) {
        mKsHelperImpl.requestRefreshManager(r, h);
    }

    @Override
    public CarPropertyManager getPropertyManager() {
        return mKsHelperImpl.getPropertyManager();
    }

    @Override
    public CarHvacManager getHvacManager() {
        return mKsHelperImpl.getHvacManager();
    }

    @Override
    public CarOccupantZoneManager getOccupantZoneManager() {
        return mKsHelperImpl.getOccupantZoneManager();
    }

    @Override
    public CarPowerManager getPowerManager() {
        return mKsHelperImpl.getPowerManager();
    }

    @Override
    public CarSensorManager getSensorManager() {
        return mKsHelperImpl.getSensorManager();
    }

    @Override
    public CarProjectionManager getProjectionManager() {
        return mKsHelperImpl.getProjectionManager();
    }

    @Override
    public CarTelemetryManager getCarTelemetryManager() {
        return mKsHelperImpl.getCarTelemetryManager();
    }

    @Override
    public CarWatchdogManager getCarWatchdogManager() {
        return mKsHelperImpl.getCarWatchdogManager();
    }

    @Override
    public CarPerformanceManager getPerformanceManager() {
        return mKsHelperImpl.getPerformanceManager();
    }

    @Override
    public void onPointerCaptureChanged(boolean hasCapture) {
        super.onPointerCaptureChanged(hasCapture);
    }

    private void showDefaultFragment() {
        onFragmentItemClick(0);
    }

    /**
     * Searches in dynamic list (Not the whole list)
     *
     * @param title - Searches the list whose fragment title matches
     * @return index of the item
     */
    private int getFragmentIndexFromTitle(String title) {
        for (int i = 0; i < mFilteredData.size(); i++) {
            FragmentListItem item = mFilteredData.get(i);
            String targetText = item.getTitle().getPreferredText().toString();
            if (targetText.equalsIgnoreCase(title)) {
                return i;
            }
        }
        return NO_INDEX;
    }

    public void onFragmentItemClick(int fragIndex) {
        if (fragIndex < 0 || fragIndex >= mFilteredData.size()) return;
        FragmentListItem fragmentListItem = mFilteredData.get(fragIndex);
        Fragment fragment = fragmentListItem.getFragment();
        if (mLastFragment != fragment) {
            Log.v(TAG, "onFragmentItemClick(): from " + mLastFragment + " to " + fragment);
        } else {
            Log.v(TAG, "onFragmentItemClick(): showing " + fragment + " again");
        }
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commit();
        mLastFragment = fragment;
        mLastFragmentTitle = fragmentListItem.getTitle().getPreferredText();
        mMiniToolbar.setTitle(mLastFragmentTitle);
        mAdapter.requestHighlight(mLastFragmentTitle.toString(), fragIndex);
        mFavButton.setIcon(
                fragmentListItem.isFavourite()
                        ? getDrawable(R.drawable.ic_item_unpin)
                        : getDrawable(R.drawable.ic_item_pin));

        // Single-pane transitions
        findViewById(R.id.top_level_menu_container).setVisibility(View.GONE);
        findViewById(R.id.fragment_container_wrapper).setVisibility(View.VISIBLE);
    }

    private void showDashboard() {
        findViewById(R.id.top_level_menu_container).setVisibility(View.VISIBLE);
        findViewById(R.id.fragment_container_wrapper).setVisibility(View.GONE);
        mLastFragmentTitle = EMPTY_STRING;
        mAdapter.requestHighlight(EMPTY_STRING, NO_INDEX);
        // Clear search if any when going back to dashboard
        EditText mSearchText = findViewById(R.id.search_bar);
        if (mSearchText != null) {
            mSearchText.getText().clear();
        }
        onQueryChanged(EMPTY_STRING);
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mSharedPreferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE);

        setContentView(R.layout.activity_2pane);

        mKsHelperImpl.initCarApiIfAutomotive(this);

        mRV = findViewById(R.id.list_pane);

        setUpToolbars();

        mData = getProcessedData();
        mFilteredData = new ArrayList<>(mData);
        mAdapter = new HighlightableAdapter(this, mFilteredData, mRV);
        mRV.setAdapter(mAdapter);

        setupDashboard();

        // showing intent or default
        onNewIntent(getIntent());
    }

    private void setUpToolbars() {
        mMiniToolbar = CarUi.installBaseLayoutAround(
                findViewById(R.id.fragment_container),
                insets -> findViewById(R.id.fragment_container).setPadding(
                        0, insets.getTop(), 0, insets.getBottom()), /* hasToolbar= */ true);
        mMiniToolbar.setTitle(mLastFragmentTitle);
        MenuItem searchButton = new MenuItem.Builder(this)
                .setToSearch()
                .setOnClickListener(menuItem -> onSearchButtonClicked())
                .setUxRestrictions(CarUxRestrictions.UX_RESTRICTIONS_NO_KEYBOARD)
                .setId(R.id.toolbar_menu_item_search)
                .build();

        mFavButton = new MenuItem.Builder(this)
                .setOnClickListener(i -> onFavClicked())
                .setUxRestrictions(CarUxRestrictions.UX_RESTRICTIONS_NO_KEYBOARD)
                .build();

        mMiniToolbar.setMenuItems(List.of(mFavButton));
        mMiniToolbar.setNavButtonMode(NavButtonMode.BACK);

        // Handle back button to return to dashboard
        mMiniToolbar.registerBackListener(() -> {
            showDashboard();
            return true;
        });
    }

    private void onSearchButtonClicked() {
    }

    void onQueryChanged(String query) {
        mFilteredData.clear();
        for (FragmentListItem item : mData) {
            String category = item.getAssignedCategory();
            boolean matchesCategory = mCurrentCategory.equals(CATEGORY_ALL)
                    || category.equals(mCurrentCategory);
            boolean matchesQuery = query.isEmpty() || item
                    .getTitle().getPreferredText().toString().toLowerCase(Locale.ROOT)
                    .contains(query.toLowerCase(Locale.ROOT));

            if (matchesCategory && matchesQuery) {
                mFilteredData.add(item);
            }
        }
        mAdapter.afterTextChanged();
    }

    private void setupDashboard() {
        EditText searchBar = findViewById(R.id.search_bar);
        searchBar.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                onQueryChanged(s.toString());
            }
            @Override
            public void afterTextChanged(Editable s) {}
        });

        setupFilterChips();
        refreshPinnedGrid();
    }

    private void setupFilterChips() {
        LinearLayout container = findViewById(R.id.filter_chips_container);
        container.removeAllViews();

        for (String cat : CATEGORIES) {
            Button chip = (Button) getLayoutInflater().inflate(R.layout.filter_chip, container,
                    false);
            chip.setText(cat);

            chip.setSelected(cat.equals(mCurrentCategory));

            chip.setOnClickListener(v -> {
                mCurrentCategory = cat;
                for (int i = 0; i < container.getChildCount(); i++) {
                    container.getChildAt(i).setSelected(false);
                }
                chip.setSelected(true);
                EditText searchBar = findViewById(R.id.search_bar);
                onQueryChanged(searchBar.getText().toString());
            });

            container.addView(chip);
        }
    }

    private void refreshPinnedGrid() {
        GridLayout grid = findViewById(R.id.pinned_grid);
        grid.removeAllViews();

        List<String> pinnedTitles = getPinnedTitlesFromPrefs();
        if (pinnedTitles.isEmpty()) {
            findViewById(R.id.pinned_header).setVisibility(View.GONE);
            findViewById(R.id.pinned_scroll_view).setVisibility(View.GONE);
            grid.setVisibility(View.GONE);
            return;
        }

        findViewById(R.id.pinned_header).setVisibility(View.VISIBLE);
        findViewById(R.id.pinned_scroll_view).setVisibility(View.VISIBLE);
        grid.setVisibility(View.VISIBLE);
        grid.setRowCount(pinnedTitles.size() > 2 ? 2 : 1);

        for (String title : pinnedTitles) {
            int index = -1;
            FragmentListItem fItem = null;
            for (int j = 0; j < mData.size(); j++) {
                FragmentListItem item = mData.get(j);
                String targetText = item.getTitle().getPreferredText().toString();
                if (targetText.equalsIgnoreCase(title)) {
                    index = j;
                    fItem = item;
                    break;
                }
            }

            if (fItem == null) continue;

            LinearLayout card = (LinearLayout) getLayoutInflater().inflate(
                    R.layout.pinned_card, grid, false);
            GridLayout.LayoutParams params = (GridLayout.LayoutParams) card.getLayoutParams();
            params.width = GridLayout.LayoutParams.WRAP_CONTENT;
            params.height = GridLayout.LayoutParams.WRAP_CONTENT;
            card.setLayoutParams(params);

            TextView textView = card.findViewById(R.id.card_text);
            textView.setText(fItem.getTitle().getPreferredText());

            final int finalIndex = index;
            card.setOnClickListener(v -> onFragmentItemClick(finalIndex));

            grid.addView(card);
        }
    }

    private void onFavClicked() {
        int fromIndex = getOriginalIndexFromTitle(mLastFragmentTitle, 0, false);
        String text;

        FragmentListItem fragmentListItem = mData.get(fromIndex);
        if (fragmentListItem.isFavourite()) {
            text = getString(R.string.toast_item_unpinned_message, mLastFragmentTitle);
        } else {
            text = getString(R.string.toast_item_pinned_message, mLastFragmentTitle);
        }

        fragmentListItem.toggleFavourite();
        savePinnedItemsToPreferences();

        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
        mFavButton.setIcon(
                fragmentListItem.isFavourite()
                        ? getDrawable(R.drawable.ic_item_unpin)
                        : getDrawable(R.drawable.ic_item_pin));

        refreshPinnedGrid();
    }

    /**
     * Finds index from the original data (Not from the dynamic list)
     *
     * @param fragmentTitle   - Finds by comparing the title
     * @param startFrom       - the starting index it should search from
     * @param isLexicographic - If set to true, finds lexicographical position by comparing
     *                        strings. If false, finds the
     *                        index with exact string match or -1.
     */
    private int getOriginalIndexFromTitle(CharSequence fragmentTitle, int startFrom,
            boolean isLexicographic) {
        if (fragmentTitle.toString().equalsIgnoreCase(EMPTY_STRING)) return NO_INDEX;
        for (int i = startFrom; i < mData.size(); i++) {
            FragmentListItem item = mData.get(i);
            String targetText = item.getTitle().getPreferredText().toString();
            if (isLexicographic && targetText
                    .compareToIgnoreCase(fragmentTitle.toString()) > 0) {
                return i - 1;
            }
            if (!isLexicographic && targetText.equalsIgnoreCase(fragmentTitle.toString())) {
                return i;
            }
        }
        return isLexicographic ? mData.size() - 1 : NO_INDEX;
    }

    /**
     * Moves the fragmentItem from @param "from" to @param "to"
     * Used for both pinning and unpinning an item.
     *
     * @param from - the current index of the item
     * @param to   - the target index to move the item
     */
    private void moveFragmentItem(int from, int to) {
        if (from < 0 || from >= mData.size() || to < 0 || to >= mData.size()) return;
        mData.add(to, mData.remove(from));
        mFilteredData.add(to, mFilteredData.remove(from));
        mAdapter.afterFavClicked(from, to);
    }

    @Override
    protected void onPause() {
        super.onPause();
        savePinnedItemsToPreferences();
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
    }

    List<FragmentListItem> getProcessedData() {
        List<String> pinnedTitles = getPinnedTitlesFromPrefs();
        List<FragmentListItem> allItems = new ArrayList<>();

        for (int i = 0; i < MENU_ENTRIES.size(); i++) {
            Pair<String, Class> entry = MENU_ENTRIES.get(i);
            int pinnedIdx = pinnedTitles.indexOf(entry.first);
            boolean isFav = (pinnedIdx != NO_INDEX);

            FragmentListItem item = new FragmentListItem(
                    this, entry.first, isFav, entry.second, mItemClickHandler);

            allItems.add(item);
        }

        Collections.sort(allItems, (o1, o2) -> {
            String s1 = o1.getTitle().getPreferredText().toString();
            String s2 = o2.getTitle().getPreferredText().toString();
            return s1.compareTo(s2);
        });

        return allItems;
    }

    @NonNull
    List<String> getPinnedTitlesFromPrefs() {
        if (mSharedPreferences == null) return new ArrayList<>();

        String pinnedTitles = mSharedPreferences.getString(KEY_PINNED_ITEMS_LIST, "");
        if (pinnedTitles.isEmpty()) {
            return new ArrayList<>();
        } else {
            return Arrays.asList(pinnedTitles.split(DELIMITER));
        }
    }



    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putString(LAST_FRAGMENT_TAG, mLastFragmentTitle.toString());
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        // The app is being started for the first time.
        if (savedInstanceState == null) {
            return;
        }

        // The app is being reloaded, restores the last fragment UI.
        mLastFragmentTitle = savedInstanceState.getString(LAST_FRAGMENT_TAG, "");
        if (mLastFragmentTitle.isEmpty()) {
            showDashboard();
        } else {
            int idx = getFragmentIndexFromTitle(mLastFragmentTitle.toString());
            if (idx != NO_INDEX) {
                onFragmentItemClick(idx);
            } else {
                showDashboard();
            }
        }
    }

    private void savePinnedItemsToPreferences() {
        if (mSharedPreferences == null) {
            mSharedPreferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE);
        }
        SharedPreferences.Editor editor = mSharedPreferences.edit();

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < mData.size(); i++) {
            FragmentListItem item = mData.get(i);
            if (item.isFavourite()) {
                sb.append(item.getTitle().getPreferredText()).append(DELIMITER);
            }
        }

        // Remove the last delimiter
        if (sb.length() > 0) {
            sb.setLength(sb.length() - DELIMITER.length());
        }

        editor.putString(KEY_PINNED_ITEMS_LIST, sb.toString().toLowerCase(Locale.US));
        editor.apply();
    }

    /* Open any tab directly:
     * adb shell am force-stop com.google.android.car.kitchensink
     * adb shell am 'start -n com.google.android.car.kitchensink/.KitchenSink2Activity --es select
     *  "connectivity"'
     *-ee
     * Test car watchdog:
     * adb shell am force-stop com.google.android.car.kitchensink
     * adb shell am start -n com.google.android.car.kitchensink/.KitchenSink2Activity \
     *     --es "watchdog" "[timeout] [not_respond_after] [inactive_main_after] [verbose]"
     * - timeout: critical | moderate | normal
     * - not_respond_after: after the given seconds, the client will not respond to car watchdog
     *                      (-1 for making the client respond always)
     * - inactive_main_after: after the given seconds, the main thread will not be responsive
     *                        (-1 for making the main thread responsive always)
     * - verbose: whether to output verbose logs (default: false)
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        Log.d(TAG, "onNewIntent");
        Bundle extras = intent.getExtras();
        if (extras == null) {
            return;
        }
        String watchdog = extras.getString("watchdog");
        if (watchdog != null) {
            CarWatchdogClient.start(getCar(), watchdog);
        }
        String select = extras.getString("select", "");
        Log.d(TAG, "Trying to launch entry: " + select);
        int fragmentItemIndex = getOriginalIndexFromTitle(select, 0, false);
        onFragmentItemClick(fragmentItemIndex);
    }

    @Override
    public void dump(String prefix, FileDescriptor fd, PrintWriter writer, String[] args) {
        boolean skipParentState = false;
        if (args != null && args.length > 0) {
            Log.v(TAG, "dump: args=" + Arrays.toString(args));
            String arg = args[0];
            switch (arg) {
                case DUMP_ARG_CMD:
                    String[] cmdArgs = new String[args.length - 1];
                    System.arraycopy(args, 1, cmdArgs, 0, args.length - 1);
                    new KitchenSinkShellCommand(this, writer, cmdArgs, mNotificationId++).run();
                    return;
                case DUMP_ARG_FRAGMENT:
                    if (args.length < 2) {
                        writer.println("Missing fragment name");
                        return;
                    }
                    String select = args[1];
                    Optional<FragmentListItem> entry = mData.stream()
                            .filter(me -> select.equals(
                                    me.getTitle().getPreferredText()
                                            .toString())).findAny();
                    if (entry.isPresent()) {
                        String[] strippedArgs = new String[args.length - 2];
                        System.arraycopy(args, 2, strippedArgs, 0, strippedArgs.length);
                        entry.get().dump(prefix, fd, writer, strippedArgs);
                    } else {
                        writer.printf("No entry called '%s'\n", select);
                    }
                    return;
                case DUMP_ARG_QUIET:
                    skipParentState = true;
                    break;
                default:
                    Log.v(TAG, "dump(): unknown arg, calling super(): " + Arrays.toString(args));
            }
        }
        String innerPrefix = prefix;
        if (!skipParentState) {
            writer.printf("%sCustom state:\n", prefix);
            innerPrefix = prefix + prefix;
        }
        writer.printf("%smLastFragmentTag: %s\n", innerPrefix, mLastFragmentTitle);
        writer.printf("%smLastFragment: %s\n", innerPrefix, mLastFragment);
        writer.printf("%sNext Notification Id: %d\n", innerPrefix, mNotificationId);

        if (skipParentState) {
            Log.v(TAG, "dump(): skipping parent state");
            return;
        }
        writer.println();

        super.dump(prefix, fd, writer, args);
    }

    private class FragmentItemClickHandler implements CarUiContentListItem.OnClickListener {
        @Override
        public void onClick(@NonNull CarUiContentListItem carUiContentListItem) {
            int fragmentItemIndex = getFragmentIndexFromTitle(
                    carUiContentListItem.getTitle().getPreferredText().toString());
            onFragmentItemClick(fragmentItemIndex);
        }
    }

}
