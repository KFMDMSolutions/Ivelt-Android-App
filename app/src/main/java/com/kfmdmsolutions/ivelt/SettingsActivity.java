package com.kfmdmsolutions.ivelt;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import android.content.ActivityNotFoundException;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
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

        findViewById(R.id.settingsDone).setOnClickListener((v) -> finish());
        getSupportFragmentManager().beginTransaction().replace(R.id.fragmentView, new SettingsFragment()).commit();
    }

    void pickFont() {
        try {
            fontPicker.launch(new String[]{
                    "font/ttf", "font/otf", "font/woff", "font/woff2", "font/sfnt",
                    "application/x-font-ttf", "application/x-font-truetype",
                    "application/font-sfnt", "application/vnd.ms-opentype",
                    "application/font-woff", "application/font-woff2"
            });
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.font_no_picker, Toast.LENGTH_LONG).show();
        }
    }

    private void importFont(Uri uri) {
        if (uri == null) return;
        Utils.executeAsync(() -> {
            int errorRes = 0;
            try {
                new ForumFont(this).importCustom(uri);
            } catch (ForumFont.UnsupportedHebrewFontException e) {
                android.util.Log.d("ForumFont", "Font has no Unicode Hebrew", e);
                errorRes = R.string.font_no_hebrew;
            } catch (IOException | RuntimeException e) {
                android.util.Log.d("ForumFont", "Can't use the picked file", e);
                errorRes = R.string.font_error;
            }
            int error = errorRes;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (error != 0) {
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                    return;
                }
                Fragment settings = getSupportFragmentManager().findFragmentById(R.id.fragmentView);
                if (settings instanceof SettingsFragment) ((SettingsFragment) settings).showFont();
            });
        });
    }
}
