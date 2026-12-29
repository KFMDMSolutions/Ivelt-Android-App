package com.kfmdmsolutions.ivelt;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import android.content.ActivityNotFoundException;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import com.kfmdmsolutions.ivelt.Utilities.Utils;

import java.io.IOException;
import java.util.Locale;

public class SettingsActivity extends AppCompatActivity {

    // Here and not in the fragment, which is replaced if the phone recreates this screen meanwhile
    private final ActivityResultLauncher<String[]> fontPicker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::importFont);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        String language = PreferenceManager.getDefaultSharedPreferences(this).getString("language", "en");
        Locale locale = new Locale(language);
        Locale.setDefault(locale);
        Resources resources = getResources();
        Configuration configuration = resources.getConfiguration();
        configuration.setLocale(locale);
        android.util.Log.d("LOCOLOC", "YI locale direction " + TextUtils.getLayoutDirectionFromLocale(new Locale("ji")));
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        resources.updateConfiguration(configuration, resources.getDisplayMetrics());

        View settingsRoot = findViewById(R.id.settingsRoot);
        View statusBarSpacer = findViewById(R.id.statusBarSpacer);
        ViewCompat.setOnApplyWindowInsetsListener(settingsRoot, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.LayoutParams lp = statusBarSpacer.getLayoutParams();
            if (lp.height != bars.top) {
                lp.height = bars.top;
                statusBarSpacer.setLayoutParams(lp);
            }
            view.setPadding(bars.left, 0, bars.right, bars.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(settingsRoot);
        WindowInsetsControllerCompat insetsController =
                new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        insetsController.setAppearanceLightStatusBars(false);
        insetsController.setAppearanceLightNavigationBars(true);

        findViewById(R.id.settingsDone).setOnClickListener((v) -> finish());
        getSupportFragmentManager().beginTransaction().replace(R.id.fragmentView, new SettingsFragment()).commit();
    }

    void pickFont() {
        try {
            // Many file apps don't know font types, so let every file be picked and check it after
            fontPicker.launch(new String[]{"*/*"});
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.font_no_picker, Toast.LENGTH_LONG).show();
        }
    }

    private void importFont(Uri uri) {
        if (uri == null) return;
        Utils.executeAsync(() -> {
            boolean imported = false;
            try {
                new ForumFont(this).importCustom(uri);
                imported = true;
            } catch (IOException | RuntimeException e) {
                android.util.Log.d("ForumFont", "Can't use the picked file", e);
            }
            boolean success = imported;
            runOnUiThread(() -> {
                if (!success) {
                    Toast.makeText(this, R.string.font_error, Toast.LENGTH_LONG).show();
                    return;
                }
                Fragment settings = getSupportFragmentManager().findFragmentById(R.id.fragmentView);
                if (settings instanceof SettingsFragment) ((SettingsFragment) settings).showFont();
            });
        });
    }
}
