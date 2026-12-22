package at.mamen.littlefoot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The home screen: a 3x3 checkerboard of single-color icons with their names.
 * Keys 1-9 open the app at that place on screen; * or # searches.
 * Holding OK or long-pressing an app opens a menu to move or hide it.
 */
public final class Home extends Activity {

    private static final int COLUMNS = 3;
    private static final int ROWS = 3;
    private static final int ICON_DP = 60;
    private static final int LABEL_DP = 22;
    private static final int[] SQUARES = {Color.BLACK, 0xFF222222};

    /** The highlighted square is inverted: black on white, or on amber while it is being moved. */
    private static final int[][] STATES = {
            {android.R.attr.state_activated}, {android.R.attr.state_selected},
            {android.R.attr.state_pressed}, {}};
    private static final ColorStateList INK = new ColorStateList(
            STATES, new int[] {Color.BLACK, Color.BLACK, Color.BLACK, Color.WHITE});
    private static final int MOVING = 0xFFFFC107;

    private static final String PREF_ORDER = "order";
    private static final String PREF_HIDDEN = "hidden";

    private static final class App {
        final String label;
        final ComponentName component;
        final UserHandle user;
        final Bitmap icon;
        /** Identifies the app in the saved order and hidden set. */
        final String key;

        App(String label, ComponentName component, UserHandle user, long userSerial, Bitmap icon) {
            this.label = label;
            this.component = component;
            this.user = user;
            this.icon = icon;
            this.key = component.flattenToShortString() + "#" + userSerial;
        }
    }

    private LauncherApps launcherApps;
    private SharedPreferences prefs;
    private EditText search;
    private GridView grid;
    /** Every app in the user's order, including hidden ones. */
    private List<App> all = Collections.emptyList();
    private List<App> shown = all;
    private Set<String> hidden;
    private AlertDialog dialog;
    /** The app being moved, or null. */
    private App moving;
    private List<App> orderBeforeMove;
    private boolean reloadAfterMove;
    /** Identifies the newest reload, so an older one finishing late is ignored. UI thread only. */
    private int generation;

    private final BaseAdapter adapter = new BaseAdapter() {
        @Override public int getCount() { return shown.size(); }
        @Override public App getItem(int position) { return shown.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            TextView square = (TextView) recycled;
            if (square == null) {
                square = new TextView(Home.this);
                square.setTextColor(INK);
                square.setTextSize(14);
                square.setSingleLine();
                square.setEllipsize(TextUtils.TruncateAt.END);
                square.setGravity(Gravity.CENTER_HORIZONTAL);
            }
            // Exactly ROWS rows fill the grid, unless a tall keyboard leaves too little room.
            int height = Math.max(parent.getHeight() / ROWS, dp(ICON_DP + LABEL_DP));
            ViewGroup.LayoutParams params = square.getLayoutParams();
            if (params == null || params.height != height) {
                square.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, height));
                square.setPadding(dp(4), (height - dp(ICON_DP + LABEL_DP)) / 2, dp(4), 0);
            }
            App app = shown.get(position);
            square.setBackground(squareBackground(SQUARES[(position / COLUMNS + position % COLUMNS) % 2]));
            BitmapDrawable icon = new BitmapDrawable(getResources(), app.icon);
            icon.setTintList(INK);
            square.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null);
            square.setText(app.label);
            square.setActivated(app == moving);
            return square;
        }
    };

    /** Keeps the list current when apps are installed, removed or updated. */
    private final LauncherApps.Callback packageChanges = new LauncherApps.Callback() {
        @Override public void onPackageAdded(String name, UserHandle user) { reload(); }
        @Override public void onPackageRemoved(String name, UserHandle user) { reload(); }
        @Override public void onPackageChanged(String name, UserHandle user) { reload(); }
        @Override public void onPackagesAvailable(String[] names, UserHandle user, boolean replacing) { reload(); }
        @Override public void onPackagesUnavailable(String[] names, UserHandle user, boolean replacing) { reload(); }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        launcherApps = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
        prefs = getPreferences(MODE_PRIVATE);
        hidden = new HashSet<>(prefs.getStringSet(PREF_HIDDEN, Collections.emptySet()));

        search = new EditText(this);
        search.setVisibility(View.GONE);
        search.setHint("Search");
        search.setSingleLine();
        search.setTextSize(20);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(Color.GRAY);
        search.setBackground(null);
        search.setPadding(dp(24), dp(8), dp(24), dp(8));
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                filter();
                grid.setSelection(0);
            }
        });
        search.setOnEditorActionListener((view, action, event) -> {
            if (!shown.isEmpty()) launch(shown.get(0));
            return true;
        });

        grid = new GridView(this);
        grid.setNumColumns(COLUMNS);
        grid.setSelector(new ColorDrawable(Color.TRANSPARENT)); // squares highlight themselves
        grid.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b - t != oldB - oldT) grid.post(adapter::notifyDataSetChanged); // resize the squares
        });
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (moving == null) {
                launch(shown.get(position));
            } else {
                moveTo(position);
                endMove(true);
            }
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            if (moving == null) showMenu(shown.get(position));
            return true;
        });

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setFitsSystemWindows(true);
        root.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        getWindow().setBackgroundDrawable(null); // root already paints the background
        setContentView(root);
        grid.requestFocus();

        launcherApps.registerCallback(packageChanges);
        reload();
    }

    @Override
    protected void onDestroy() {
        launcherApps.unregisterCallback(packageChanges);
        generation++; // drop any reload still running
        super.onDestroy();
    }

    /** Home was pressed while the launcher was already open. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        endMove(true);
        reset();
    }

    @Override
    protected void onStop() {
        super.onStop();
        endMove(true);
        reset();
    }

    /** A launcher has nothing to go back to, so Back only cancels a move or closes the search. */
    @Override
    public void onBackPressed() {
        if (moving != null) endMove(false);
        else reset();
    }

    /** Sees only keys the focused view did not use, so typing in the search box is unaffected. */
    @Override
    public boolean onKeyDown(int key, KeyEvent event) {
        // A held key repeats: ignore that, or the last PIN digit held at unlock would open an app.
        if (event.getRepeatCount() == 0) {
            if (key == KeyEvent.KEYCODE_MENU && moving == null) {
                int position = grid.getSelectedItemPosition();
                if (position >= 0 && position < shown.size()) showMenu(shown.get(position));
                return true;
            }
            if (key == KeyEvent.KEYCODE_STAR || key == KeyEvent.KEYCODE_POUND) {
                event.startTracking(); // opens on release, see onKeyUp
                return true;
            }
            if (key >= KeyEvent.KEYCODE_1 && key <= KeyEvent.KEYCODE_9) {
                int position = firstFullyVisible() + key - KeyEvent.KEYCODE_1;
                if (position < shown.size()) {
                    if (moving == null) {
                        launch(shown.get(position));
                    } else {
                        moveTo(position);
                        endMove(true);
                    }
                }
                return true;
            }
        }
        return super.onKeyDown(key, event);
    }

    /**
     * Search opens when * or # is released. Opening it on press would send the release to the
     * keyboard app, and T9 keyboards switch their typing mode on those keys.
     */
    @Override
    public boolean onKeyUp(int key, KeyEvent event) {
        if ((key == KeyEvent.KEYCODE_STAR || key == KeyEvent.KEYCODE_POUND)
                && event.isTracking() && !event.isCanceled()) {
            if (moving == null) openSearch();
            return true;
        }
        return super.onKeyUp(key, event);
    }

    /** First app of the topmost row that is at least half on screen. */
    private int firstFullyVisible() {
        int first = grid.getFirstVisiblePosition();
        View square = grid.getChildAt(0);
        boolean mostlyHidden = square != null && square.getTop() < -square.getHeight() / 2;
        return mostlyHidden ? first + COLUMNS : first;
    }

    private void openSearch() {
        search.setVisibility(View.VISIBLE);
        search.requestFocus();
        keyboard().showSoftInput(search, 0);
    }

    private InputMethodManager keyboard() {
        return (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    private void showMenu(App app) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add("Move");
        actions.add(() -> startMove(app));
        if (!hidden.contains(app.key) && visible().size() > 1) {
            labels.add("Hide");
            actions.add(() -> setHidden(app, true));
        }
        labels.add("App info");
        actions.add(() -> showInfo(app));
        labels.add("Search");
        actions.add(this::openSearch);
        List<App> hiddenApps = new ArrayList<>();
        for (App other : all) if (hidden.contains(other.key)) hiddenApps.add(other);
        if (!hiddenApps.isEmpty()) {
            labels.add("Hidden apps (" + hiddenApps.size() + ")");
            actions.add(() -> showHidden(hiddenApps));
        }
        showDialog(app.label, labels, which -> actions.get(which).run());
    }

    private void showHidden(List<App> apps) {
        List<String> labels = new ArrayList<>();
        for (App app : apps) labels.add(app.label);
        showDialog("Choose an app to show again", labels, which -> setHidden(apps.get(which), false));
    }

    private interface Choice {
        void pick(int which);
    }

    private void showDialog(String heading, List<String> items, Choice choice) {
        dialog = new AlertDialog.Builder(this)
                .setTitle(heading)
                .setItems(items.toArray(new String[0]), (d, which) -> choice.pick(which))
                .show();
    }

    private void setHidden(App app, boolean hide) {
        if (hide) hidden.add(app.key);
        else hidden.remove(app.key);
        // A copy, because SharedPreferences must not be handed a set that changes later.
        prefs.edit().putStringSet(PREF_HIDDEN, new HashSet<>(hidden)).apply();
        filter();
    }

    /** Arrows carry the app along; OK, a tap or 1-9 places it; Back cancels. */
    private void startMove(App app) {
        reset(); // positions only make sense in the full list, not in search results
        int position = shown.indexOf(app);
        if (position < 0) return;
        moving = app;
        orderBeforeMove = all;
        grid.setSelection(position);
        adapter.notifyDataSetChanged();
        say("Arrows move, OK places");
    }

    private void moveTo(int position) {
        List<App> visible = visible();
        if (visible.indexOf(moving) == position) return;
        visible.remove(moving);
        visible.add(position, moving);
        // Hidden apps keep their places; the visible ones fill the rest in their new order.
        Set<App> slots = new HashSet<>(visible);
        Iterator<App> next = visible.iterator();
        List<App> reordered = new ArrayList<>(all.size());
        for (App app : all) reordered.add(slots.contains(app) ? next.next() : app);
        all = reordered;
        filter();
    }

    private void endMove(boolean keep) {
        if (moving == null) return;
        moving = null;
        if (!keep) {
            all = orderBeforeMove;
        } else if (all != orderBeforeMove) {
            StringBuilder order = new StringBuilder();
            for (App app : all) order.append(app.key).append('\n');
            prefs.edit().putString(PREF_ORDER, order.toString()).apply();
        }
        orderBeforeMove = null;
        filter();
        if (reloadAfterMove) reload();
    }

    /** While moving, the grid handles the arrows as usual and the app follows the selection. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        boolean handled = super.dispatchKeyEvent(event);
        if (moving != null) {
            int position = grid.getSelectedItemPosition();
            if (position >= 0 && position < shown.size()) moveTo(position);
        }
        return handled;
    }

    private void reset() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        if (search.getVisibility() == View.VISIBLE) {
            keyboard().hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.setText("");
            search.setVisibility(View.GONE);
        }
        grid.requestFocus();
        grid.setSelection(0);
    }

    private void reload() {
        reloadAfterMove = false;
        final int mine = ++generation;
        new Thread(() -> {
            List<App> apps = loadApps();
            runOnUiThread(() -> {
                if (mine != generation) return;
                if (moving != null) { // replacing the list now would lose the app being moved
                    reloadAfterMove = true;
                    return;
                }
                applySavedOrder(apps);
                all = apps;
                filter();
            });
        }, "load-apps").start();
    }

    /** Apps without a saved place, such as new ones, stay alphabetical at the end. */
    private void applySavedOrder(List<App> apps) {
        String saved = prefs.getString(PREF_ORDER, "");
        if (saved.isEmpty()) return;
        Map<String, Integer> places = new HashMap<>();
        for (String key : saved.split("\n")) places.put(key, places.size());
        Collections.sort(apps, (a, b) -> Integer.compare(place(places, a), place(places, b)));
    }

    private static int place(Map<String, Integer> places, App app) {
        Integer place = places.get(app.key);
        return place == null ? Integer.MAX_VALUE : place;
    }

    private List<App> loadApps() {
        UserManager users = (UserManager) getSystemService(Context.USER_SERVICE);
        ArrayList<App> apps = new ArrayList<>();
        Icons icons = new Icons(dp(ICON_DP));
        for (UserHandle user : users.getUserProfiles()) {
            long serial = users.getSerialNumberForUser(user);
            boolean own = user.equals(Process.myUserHandle());
            for (LauncherActivityInfo info : launcherApps.getActivityList(null, user)) {
                CharSequence label = info.getLabel();
                if (!own) label = getPackageManager().getUserBadgedLabel(label, user);
                apps.add(new App(label.toString(), info.getComponentName(), user, serial,
                        icons.toMask(info.getIcon(0))));
            }
        }
        icons.recycle();
        Collator collator = Collator.getInstance();
        Collections.sort(apps, (a, b) -> collator.compare(a.label, b.label));
        apps.trimToSize();
        return apps;
    }

    private void filter() {
        String query = search.getText().toString().trim().toLowerCase(Locale.getDefault());
        if (query.isEmpty()) {
            shown = visible();
        } else {
            shown = new ArrayList<>();
            for (App app : visible()) {
                if (app.label.toLowerCase(Locale.getDefault()).contains(query)) shown.add(app);
            }
        }
        adapter.notifyDataSetChanged();
    }

    /** The apps that are not hidden, or all of them if nothing else would be left. */
    private List<App> visible() {
        List<App> visible = new ArrayList<>(all.size());
        for (App app : all) if (!hidden.contains(app.key)) visible.add(app);
        return visible.isEmpty() ? new ArrayList<>(all) : visible;
    }

    private static StateListDrawable squareBackground(int color) {
        StateListDrawable background = new StateListDrawable();
        background.addState(STATES[0], new ColorDrawable(MOVING));
        background.addState(STATES[1], new ColorDrawable(Color.WHITE));
        background.addState(STATES[2], new ColorDrawable(Color.WHITE));
        background.addState(STATES[3], new ColorDrawable(color));
        return background;
    }

    private void launch(App app) {
        try {
            launcherApps.startMainActivity(app.component, app.user, null, null);
        } catch (RuntimeException e) { // removed, disabled, or its work profile is paused
            say("Can't open " + app.label);
        }
    }

    /** System app-info screen: uninstall, permissions, notifications. */
    private void showInfo(App app) {
        try {
            launcherApps.startAppDetailsActivity(app.component, app.user, null, null);
        } catch (RuntimeException e) {
            say("Can't open app info");
        }
    }

    /** A toast with its own view, because Android adds the app icon to standard ones. */
    private void say(String message) {
        TextView text = new TextView(this);
        text.setText(message);
        text.setTextSize(16);
        text.setTextColor(Color.WHITE);
        text.setBackgroundColor(0xFF444444);
        text.setPadding(dp(16), dp(10), dp(16), dp(10));
        Toast toast = new Toast(this);
        toast.setView(text);
        toast.setDuration(Toast.LENGTH_SHORT);
        toast.show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
