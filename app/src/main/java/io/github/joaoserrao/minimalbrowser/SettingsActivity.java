package io.github.joaoserrao.minimalbrowser;

import android.os.Bundle;
import android.webkit.CookieManager;
import android.widget.Button;
import android.widget.Toast;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

public class SettingsActivity extends AppCompatActivity {

    static final String PREFS_NAME = "browser_preferences";
    static final String KEY_SEARCH_ENGINE = "default_search_engine";
    static final String KEY_DESKTOP_MODE = "desktop_mode";

    private static final String[] ENGINE_NAMES = {
            "DuckDuckGo", "Google", "Bing", "Brave Search", "Startpage"
    };
    private static final String[] ENGINE_KEYS = {
            "duckduckgo", "google", "bing", "brave", "startpage"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int horizontal = dp(24);
        root.setPadding(horizontal, dp(28), horizontal, dp(24));
        root.setBackgroundColor(getResources().getColor(R.color.background, getTheme()));

        TextView title = new TextView(this);
        title.setText(R.string.settings);
        title.setTextSize(26);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(getResources().getColor(R.color.on_top_bar, getTheme()));
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView label = new TextView(this);
        label.setText(R.string.default_search_engine);
        label.setTextSize(14);
        label.setTextColor(getResources().getColor(R.color.on_top_bar, getTheme()));
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(32);
        root.addView(label, labelParams);

        Spinner engineSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, ENGINE_NAMES);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        engineSpinner.setAdapter(adapter);

        String saved = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString(KEY_SEARCH_ENGINE, "duckduckgo");
        int selected = 0;
        for (int i = 0; i < ENGINE_KEYS.length; i++) {
            if (ENGINE_KEYS[i].equals(saved)) {
                selected = i;
                break;
            }
        }
        engineSpinner.setSelection(selected, false);
        engineSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent,
                                       android.view.View view, int position, long id) {
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putString(KEY_SEARCH_ENGINE, ENGINE_KEYS[position]).apply();
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });

        LinearLayout.LayoutParams spinnerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spinnerParams.topMargin = dp(8);
        root.addView(engineSpinner, spinnerParams);

        TextView browsingLabel = new TextView(this);
        browsingLabel.setText("Browsing");
        browsingLabel.setTextSize(14);
        browsingLabel.setTextColor(getResources().getColor(R.color.on_top_bar, getTheme()));
        LinearLayout.LayoutParams browsingLabelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        browsingLabelParams.topMargin = dp(28);
        root.addView(browsingLabel, browsingLabelParams);

        android.widget.Switch desktopSwitch = new android.widget.Switch(this);
        desktopSwitch.setText("Desktop site by default");
        desktopSwitch.setTextColor(getResources().getColor(R.color.on_top_bar, getTheme()));
        desktopSwitch.setTextSize(16);
        desktopSwitch.setChecked(getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getBoolean(KEY_DESKTOP_MODE, false));
        desktopSwitch.setOnCheckedChangeListener((buttonView, isChecked) ->
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putBoolean(KEY_DESKTOP_MODE, isChecked).apply());
        LinearLayout.LayoutParams desktopSwitchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        desktopSwitchParams.topMargin = dp(8);
        root.addView(desktopSwitch, desktopSwitchParams);

        TextView cookiesLabel = new TextView(this);
        cookiesLabel.setText("Privacy");
        cookiesLabel.setTextSize(14);
        cookiesLabel.setTextColor(getResources().getColor(R.color.on_top_bar, getTheme()));
        LinearLayout.LayoutParams cookiesLabelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cookiesLabelParams.topMargin = dp(32);
        root.addView(cookiesLabel, cookiesLabelParams);

        Button clearCookiesButton = new Button(this);
        clearCookiesButton.setText("Clear cookies");
        clearCookiesButton.setOnClickListener(v -> {
            androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Clear cookies?")
                    .setMessage("This removes saved website cookies, including sign-in sessions. You may be signed out of websites.")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton("Clear", (d, which) -> {
                        CookieManager cookieManager = CookieManager.getInstance();
                        cookieManager.removeAllCookies(removed -> {
                            cookieManager.flush();
                            runOnUiThread(() -> Toast.makeText(this,
                                    removed ? "Cookies cleared" : "No cookies were found",
                                    Toast.LENGTH_SHORT).show());
                        });
                    }).create();
            dialog.setOnShowListener(ignored -> styleDialogButtons(dialog));
            dialog.show();
        });
        LinearLayout.LayoutParams clearCookiesParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clearCookiesParams.topMargin = dp(8);
        root.addView(clearCookiesButton, clearCookiesParams);

        Button clearHistoryButton = new Button(this);
        clearHistoryButton.setText("Clear browsing history");
        clearHistoryButton.setOnClickListener(v -> {
            androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Clear browsing history?")
                    .setMessage("This clears the current session's back/forward history in all open pages. Minimal Browser does not save a permanent browsing-history list.")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton("Clear", (d, which) -> {
                        boolean cleared = SearchActivity.clearBrowsingHistory();
                        Toast.makeText(this, cleared ? "Browsing history cleared" : "No browsing history to clear",
                                Toast.LENGTH_SHORT).show();
                    }).create();
            dialog.setOnShowListener(ignored -> styleDialogButtons(dialog));
            dialog.show();
        });
        LinearLayout.LayoutParams clearHistoryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clearHistoryParams.topMargin = dp(4);
        root.addView(clearHistoryButton, clearHistoryParams);

        setContentView(root);
        getWindow().setStatusBarColor(getResources().getColor(R.color.background, getTheme()));
        getWindow().setNavigationBarColor(getResources().getColor(R.color.background, getTheme()));
    }

    private void styleDialogButtons(androidx.appcompat.app.AlertDialog dialog) {
        int buttonColor = getResources().getColor(R.color.on_top_bar, getTheme());
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setTextColor(buttonColor);
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setTextColor(buttonColor);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
